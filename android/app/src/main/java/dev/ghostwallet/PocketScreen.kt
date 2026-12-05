package dev.ghostwallet

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun PocketReview(dipBps: Long, busy: Boolean, onDip: (Long) -> Unit, onSign: () -> Unit) {
    var editing by rememberSaveable { mutableStateOf(false) }
    val dip = fixed(dipBps.toString(), 2)
    Head(tr("Buy now or wait?", "지금 살까, 기다릴까?"))
    Body(tr("Compare two decisions with the next minute of SOL prices.",
        "앞으로 약 1분간 SOL 시세를 보며 두 선택의 차이를 비교해요."))
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Art("act_buy", Modifier.size(38.dp))
            Column { Tag(tr("GHOST A", "고스트 A")); Body(tr("Buy 20 USDC of SOL at the open.", "시작할 때 20 USDC만큼 SOL 매수"), true) }
        }
        HorizontalDivider()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Art("act_hold", Modifier.size(38.dp))
            Column { Tag(tr("GHOST B", "고스트 B")); Body(tr("Buy only if the closing price is at least $dip% lower.", "종료 시세가 시작가보다 ${dip}% 이상 낮으면 같은 금액 매수"), true) }
        }
    }
    Body(tr("Your wallet signs the rules for this private simulation. Both ghosts start with 4 SOL and 400 USDC in practice funds. There is no fee or transfer.",
        "지갑으로 이 개인 모의경기의 규칙을 서명해요. 두 고스트 모두 연습 자산 4 SOL과 400 USDC로 시작해요. 수수료와 실제 이체는 없어요."))
    Act(tr("Sign and start match", "서명하고 경기 시작"), "act_sign", true, !busy, onSign)
    TextButton(onClick = { editing = !editing }, enabled = !busy) {
        Text(if (editing) tr("Close rule options", "규칙 선택 닫기") else tr("Change the dip threshold", "하락 기준 바꾸기"))
    }
    if (editing) Panel {
        Tag(tr("GHOST B · ENTRY DROP", "고스트 B · 매수 기준"))
        val options = (listOf(10L, 50L, 100L, 500L) + dipBps).distinct().sorted()
        for (option in options) {
            val percent = fixed(option.toString(), 2)
            FilterChip(selected = dipBps == option, enabled = !busy,
                onClick = { onDip(option) }, label = { Text("−$percent%") })
        }
    }
}

private fun clock(utc: String, korean: Boolean): String = runCatching {
    val locale = if (korean) Locale.KOREAN else Locale.ENGLISH
    DateTimeFormatter.ofPattern("MMM d · HH:mm:ss z", locale)
        .withZone(ZoneId.systemDefault()).format(Instant.parse(utc))
}.getOrDefault(utc)

@Composable
fun PocketResult(
    match: JSONObject,
    onSave: (JSONObject) -> Unit,
    onRematch: (Long) -> Unit,
    onRecorded: () -> Unit,
    onShare: (String, String) -> Unit
) {
    val context = LocalContext.current
    val korean = LocalKorean.current
    val id = match.getString("id")
    val phase = match.getString("phase")
    val ended = phase == "ended"
    val latestMatch by rememberUpdatedState(match)
    val latestSave by rememberUpdatedState(onSave)
    var retry by remember(id) { mutableIntStateOf(0) }
    var working by remember(id) { mutableStateOf(false) }
    var unexpected by remember(id) { mutableStateOf(false) }
    var receipt by rememberSaveable(id) { mutableStateOf(false) }
    var elapsedNow by remember(id) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(id, retry, ended) {
        if (ended) return@LaunchedEffect
        while (true) {
            val current = latestMatch
            val closeAt = if (current.optString("phase") == "running") current.optLong("nextAt") else 0L
            val wait = maxOf(closeAt, current.optLong("retryAt")) - System.currentTimeMillis()
            if (wait > 0) delay(wait)
            working = true
            unexpected = false
            val updated = try {
                PocketMatch.advance(current)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                unexpected = true
                null
            } finally {
                working = false
            }
            if (updated != null) {
                latestSave(updated)
                if (updated.optString("phase") == "ended") break
            }
            delay(15_000L)
        }
    }
    LaunchedEffect(id, phase) {
        if (!ended) while (true) {
            elapsedNow = System.currentTimeMillis()
            delay(1_000L)
        }
    }
    val observations = match.optJSONArray("observations")
    val count = observations?.length() ?: 0
    val last = if (count > 0) observations?.optJSONObject(count - 1) else null
    val gap = last?.optString("gapMicros").orEmpty()
    val value = gap.toBigIntegerOrNull()
    val time = last?.optString("observedUtc").orEmpty().ifBlank { last?.optString("utc").orEmpty() }
    val dip = fixed(match.getString("thresholdB"), 2)
    val remaining = ((match.optLong("nextAt") - elapsedNow + 999L) / 1000L).coerceAtLeast(0)
    val canRetry = elapsedNow >= match.optLong("retryAt")

    Tag(tr("WALLET SIGNED · PRIVATE MATCH", "지갑 서명 완료 · 개인 경기"))
    Head(if (ended) tr("What did waiting change?", "기다리니 얼마나 달라졌을까?") else tr("Buy now vs wait", "바로 매수 vs 기다리기"))
    if (ended && value != null) {
        Panel {
            Tag(tr("FINAL DIFFERENCE", "최종 차이"))
            if (value.signum() == 0) Body(tr("The two ghosts finished level.", "두 고스트의 최종 평가액이 같아요."), true)
            else {
                val leader = if (value.signum() > 0) "A" else "B"
                val amount = fixed(value.abs().toString())
                Body(tr("Ghost $leader finished $amount USDC ahead.", "고스트 ${leader}의 최종 평가액이 $amount USDC 더 높아요."), true)
            }
            Stats("A", last?.optString("valueAMicros").orEmpty())
            Stats("B", last?.optString("valueBMicros").orEmpty())
            if (match.optString("note") == "finished_no_quote")
                Body(tr("Ghost B reached its entry price. No valid quote was available to fill its order.",
                    "B의 매수 기준에 도달했지만 유효한 견적이 없어 모의 주문이 미체결됐어요."))
        }
        Act(tr("Race again", "다시 겨루기"), "act_rematch", true) { onRematch(match.getLong("thresholdB")) }
        Act(tr("Share result", "결과 공유"), "act_share") { onShare(gap, time) }
    } else Panel {
        Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
            when (phase) {
                "awaiting_open" -> Body(tr("Waiting for an opening price", "첫 시세를 기다리는 중"), true)
                else -> Body(tr("Opening round recorded", "첫 라운드 기록 완료"), true)
            }
        }
        if (phase == "running" && remaining > 0) {
            Body(tr("Next valuation in ${remaining}s. You can return to this match from My ghosts.", "${remaining}초 후 시세로 평가해요. 내 고스트에서 다시 열 수 있어요."))
        } else {
            Body(if (working) tr("Checking the latest SOL price and quote…", "최근 SOL 시세와 견적을 확인하고 있어요…")
                 else tr("Your signed match is saved on this phone.", "서명한 경기를 이 휴대폰에 저장했어요."))
        }
        if (working) LinearProgressIndicator(Modifier.fillMaxWidth())
        val note = match.optString("note")
        if (unexpected || note in setOf("market_unavailable", "market_stale", "market_unchanged", "quote_unavailable", "market_disagreement")) {
            Body(pocketStatus(note))
            TextButton(onClick = onRecorded) { Text(tr("Explore a recorded match while you wait", "기다리는 동안 기록 경기 보기")) }
            Body(tr("Reopen this signed match from My ghosts to check the live market again.",
                "내 고스트에서 이 서명 경기를 다시 열면 실시간 시세를 확인해요."))
        }
        if (!working && (phase == "awaiting_open" || remaining == 0L)) {
            Act(tr("Check market again", "시세 다시 확인"), "act_retry", enabled = canRetry) { retry++ }
        }
    }
    if (count > 0 && observations != null) {
        Panel {
            Tag(tr("MARKET OBSERVATIONS", "관측한 시세"))
            for (index in 0 until count) {
                val tick = observations.getJSONObject(index)
                if (index > 0) HorizontalDivider()
                Body(clock(tick.optString("observedUtc", tick.optString("utc")), korean), true)
                val price = tick.optString("priceMicros").toLongOrNull()
                if (price != null) Body("1 SOL = ${fixed(price.toString())} USDC")
                val check = tick.optJSONObject("crossCheck")
                when (check?.optString("status")) {
                    "primary" -> Body(tr("CoinGecko market price · SOL/USD ÷ USDC/USD",
                        "CoinGecko 시세 · SOL/USD ÷ USDC/USD"))
                    "confirmed" -> {
                        val reference = fixed(check.getString("priceMicros"))
                        Body(tr("CoinGecko reference · $reference USDC/SOL", "CoinGecko 교차 확인 · $reference USDC/SOL"))
                    }
                    "stale" -> Body(tr("GeckoTerminal mark · CoinGecko reference is stale.", "GeckoTerminal 평가 · CoinGecko 참조 시세가 오래됐어요."))
                    "unavailable" -> Body(tr("GeckoTerminal mark · CoinGecko reference unavailable.", "GeckoTerminal 평가 · CoinGecko 참조 시세를 받을 수 없었어요."))
                }
                Body("A · " + pocketAction(tick.optString("actionA")) + "     B · " + pocketAction(tick.optString("actionB")))
                tick.optString("amountOutLamports").toLongOrNull()?.let { lamports ->
                    if (lamports > 0) Body(tr("Simulated fill · 20 USDC → ${fixed(lamports.toString(), 9)} SOL",
                        "모의 체결 · 20 USDC → ${fixed(lamports.toString(), 9)} SOL"))
                }
            }
            if (match.optString("marketSource") != "coingecko") Row {
                TextButton(onClick = {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(match.getString("sourceUrl"))))
                }) { Text("On-chain data provided by GeckoTerminal") }
            }
            TextButton(onClick = {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.coingecko.com/en/api")))
            }) { Text("Powered by CoinGecko API") }
            Body(tr("Amount-specific SOL quotes from Jupiter.", "20 USDC의 SOL 견적은 Jupiter에서 조회해요."))
        }
    }
    TextButton(onClick = { receipt = !receipt }) {
        Art("act_verify", Modifier.size(24.dp))
        Text(if (receipt) tr("Hide signed rules", "서명한 규칙 닫기") else tr("Show signed rules", "서명한 규칙 확인"))
    }
    if (receipt) Panel {
        Tag(tr("ED25519 · VERIFIED ON THIS PHONE", "ED25519 · 이 휴대폰에서 검증"))
        Body(tr("A buys at the open. B buys only if the closing price is at least $dip% lower. The signature and results stay in this phone’s match archive.",
            "A는 시작할 때 매수하고 B는 종료 시세가 시작가보다 ${dip}% 이상 낮으면 매수해요. 서명과 결과는 이 휴대폰의 경기 기록에 저장돼요."))
        Body(match.getString("message"))
    }
}

@Composable private fun pocketAction(action: String): String = when {
    action.startsWith("BUY") -> tr("Bought", "매수")
    action.startsWith("HOLD") -> tr("Held", "관망")
    action.startsWith("UNFILLED") -> tr("Unfilled", "미체결")
    else -> action
}

@Composable private fun pocketStatus(note: String): String = when {
    note.contains("stale") || note.contains("late") ->
        tr("The latest price is too old to use. Waiting for a fresh observation.", "최근 시세가 오래되어 새 관측을 기다리고 있어요.")
    note.contains("quote") ->
        tr("Jupiter has not returned a usable 20 USDC quote.", "Jupiter에서 유효한 20 USDC 견적을 아직 받지 못했어요.")
    note == "market_unchanged" ->
        tr("Waiting for a later observation to compare with the opening price.", "시작가와 비교할 새로운 시세를 기다리고 있어요.")
    note == "market_disagreement" ->
        tr("The GeckoTerminal trade and CoinGecko reference differ by more than 5%. Waiting for a consistent price.",
            "GeckoTerminal 거래가와 CoinGecko 참조 시세가 5% 넘게 달라 다음 시세를 기다려요.")
    else -> tr("A usable market update has not arrived yet. Check your connection or retry.",
        "사용할 수 있는 시세를 아직 받지 못했어요. 인터넷 연결을 확인하거나 다시 눌러 주세요.")
}
