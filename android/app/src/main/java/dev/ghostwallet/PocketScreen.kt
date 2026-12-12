package dev.ghostwallet

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.math.BigInteger
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val SoftPurple = Color(0xFFF2EDFF)
private val AOnDark = Color(0xFFA5CCFF)
private val BOnDark = Color(0xFFDFC1FF)

/** A stays blue and B stays violet across setup, the result and the signed receipt. */
@Composable
private fun WalletRule(
    first: Boolean,
    dip: String,
    modifier: Modifier,
    compact: Boolean
) {
    val tint = if (first) Blue else Purple
    val surface = if (first) Tinted else SoftPurple
    val line = if (first) Color(0xFFCEDFFF) else Color(0xFFE2D5FF)
    val capsule = RoundedCornerShape(20.dp)
    val display = if (first) tr("Now", "바로 매수") else "−$dip%"
    val label = if (first) tr("GHOST A", "고스트 A") else tr("GHOST B", "고스트 B")
    val rule = if (first) tr("Buy 20 USDC of SOL at the open.", "시작할 때 20 USDC만큼 SOL 매수")
        else tr("Buy only if the closing price is at least $dip% lower.", "종료 시세가 시작가보다 ${dip}% 이상 낮으면 같은 금액 매수")
    Column(
        modifier.clip(capsule)
            .background(Brush.linearGradient(listOf(surface, Color.White)))
            .border(1.dp, line, capsule)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), color = tint, fontSize = 12.sp, lineHeight = 16.sp,
                letterSpacing = 0.5.sp, fontWeight = FontWeight.Bold)
            Art(if (first) "ghost_rule" else "ghost_hold", Modifier.size(if (compact) 38.dp else 46.dp))
        }
        Text(display, fontSize = if (compact) 22.sp else 27.sp, lineHeight = if (compact) 26.sp else 31.sp,
            letterSpacing = (-0.7).sp, fontWeight = FontWeight.ExtraBold, color = tint)
        Text(rule, color = Ink, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun WalletRules(dip: String) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // Large type gets the full width and normal flow instead of clipped side-by-side text.
        val scale = LocalDensity.current.fontScale
        if (maxWidth.value / scale >= 310f) {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                WalletRule(true, dip, Modifier.weight(1f).fillMaxHeight(), false)
                WalletRule(false, dip, Modifier.weight(1f).fillMaxHeight(), false)
            }
        } else {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                WalletRule(true, dip, Modifier.fillMaxWidth(), true)
                WalletRule(false, dip, Modifier.fillMaxWidth(), true)
            }
        }
    }
}

@Composable
private fun DipChoices(options: List<Long>, current: Long, enabled: Boolean, onDip: (Long) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val scale = LocalDensity.current.fontScale
        val columns = (maxWidth.value / (92f * scale)).toInt().coerceIn(1, 3)
        Column(Modifier.fillMaxWidth()) {
            for (group in options.chunked(columns)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (option in group) {
                        val percent = fixed(option.toString(), 2)
                        FilterChip(selected = current == option, enabled = enabled, modifier = Modifier.weight(1f),
                            onClick = { onDip(option) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Purple, selectedLabelColor = Color.White),
                            label = { Text("−$percent%", Modifier.fillMaxWidth(), textAlign = TextAlign.Center) })
                    }
                    repeat(columns - group.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
fun PocketReview(dipBps: Long, busy: Boolean, onDip: (Long) -> Unit, onSign: () -> Unit) {
    var editing by rememberSaveable { mutableStateOf(false) }
    val dip = fixed(dipBps.toString(), 2)
    Head(tr("Buy now or wait?", "지금 살까, 기다릴까?"))
    Body(tr("Compare two SOL prices at least 60 seconds apart.",
        "최소 60초 간격으로 관측한 SOL 시세 두 개를 비교해요."))
    WalletRules(dip)
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Art("act_verify", Modifier.size(27.dp))
        Text(tr("Your wallet signs the rules for this private simulation. Both ghosts start with 4 SOL and 400 USDC in practice funds. There is no fee or transfer.",
            "지갑으로 이 개인 모의경기의 규칙을 서명해요. 두 고스트 모두 연습 자산 4 SOL과 400 USDC로 시작해요. 수수료와 실제 이체는 없어요."),
            Modifier.weight(1f), color = Muted, fontSize = 14.sp, lineHeight = 19.sp)
    }
    Act(tr("Sign and start match", "서명하고 경기 시작"), "act_sign", true, !busy, onSign)
    TextButton(onClick = { editing = !editing }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
        Art(if (editing) "util_close" else "act_edit", Modifier.size(24.dp))
        Spacer(Modifier.width(6.dp))
        Text(if (editing) tr("Close rule options", "규칙 선택 닫기") else tr("Change the dip threshold", "하락 기준 바꾸기"),
            color = if (busy) Muted else Purple, fontWeight = FontWeight.SemiBold)
    }
    if (editing) Panel {
        Tag(tr("GHOST B · ENTRY DROP", "고스트 B · 매수 기준"))
        DipChoices((listOf(1L, 5L, 10L, 50L, 100L, 500L) + dipBps).distinct().sorted(), dipBps, !busy, onDip)
    }
}

private fun clock(utc: String, korean: Boolean): String = runCatching {
    val locale = if (korean) Locale.KOREAN else Locale.ENGLISH
    DateTimeFormatter.ofPattern("MMM d · HH:mm:ss z", locale)
        .withZone(ZoneId.systemDefault()).format(Instant.parse(utc))
}.getOrDefault(utc)

private val Ice = Color(0xFFBED5FF)
private val Mint = Color(0xFF83F5DC)

@Composable
private fun MatchClock(remaining: Long) {
    val description = tr("Next check in ${remaining}s", "${remaining}초 뒤 시세 확인")
    val digital = String.format(Locale.ROOT, "%02d:%02d", remaining / 60, remaining % 60)
    Row(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = description },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        // Discrete second ticks. No interpolated price series or perpetual animation.
        Canvas(Modifier.size(48.dp).padding(3.dp)) {
            val stroke = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
            drawCircle(Color(0xFF42547F), style = stroke)
            drawArc(Mint, startAngle = -90f, sweepAngle = 360f * remaining.coerceIn(0L, 60L) / 60f,
                useCenter = false, style = stroke)
            drawCircle(Mint, radius = 3.dp.toPx())
        }
        Column(Modifier.weight(1f)) {
            Text(tr("Next market check", "다음 시세 확인까지"), color = Ice, fontSize = 13.sp, lineHeight = 17.sp)
            Text(digital, color = Color.White, fontSize = 32.sp, lineHeight = 36.sp,
                letterSpacing = (-0.8).sp, fontWeight = FontWeight.Bold,
                style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"))
        }
    }
}

@Composable
private fun MatchDifference(gap: BigInteger) {
    val leader = if (gap.signum() > 0) "A" else "B"
    val amount = fixed(gap.abs().toString())
    val tied = gap.signum() == 0
    val accent = if (tied) Mint else if (leader == "A") AOnDark else BOnDark
    val description = if (tied) tr("A and B tied", "A와 B 무승부")
        else tr("$leader led by $amount USDC", "${leader}가 ${amount} USDC 앞섰어요")
    Column(Modifier.fillMaxWidth().clearAndSetSemantics {
        liveRegion = LiveRegionMode.Polite
        contentDescription = description
    }, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        if (tied) {
            Text(description, color = Mint, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        } else {
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Art(if (leader == "A") "ghost_rule" else "ghost_hold", Modifier.size(30.dp))
                Text(tr("Ghost $leader led by", "고스트 $leader 우세"), color = accent,
                    fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
            }
            Text(buildAnnotatedString {
                append(amount)
                withStyle(SpanStyle(fontSize = 16.sp, color = accent, letterSpacing = 0.3.sp,
                    fontWeight = FontWeight.SemiBold)) { append("  USDC") }
            }, color = Color.White, fontSize = 32.sp, lineHeight = 36.sp, letterSpacing = (-0.8).sp,
                style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"), fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun LensRow(label: String, value: String, accent: Color = Color.White) {
    if (LocalDensity.current.fontScale > 1.25f) {
        Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
            Text(label, color = Ice, fontSize = 13.sp, lineHeight = 17.sp)
            Text(value, color = accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, lineHeight = 19.sp)
        }
        return
    }
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1.1f), color = Ice, fontSize = 13.sp, lineHeight = 17.sp)
        Text(value, Modifier.weight(1f), color = accent, textAlign = TextAlign.End,
            fontSize = 15.sp, fontWeight = FontWeight.SemiBold, lineHeight = 19.sp)
    }
}

@Composable
private fun DecisionCard(lens: DecisionLens, remaining: Long) {
    val outcome = lens.replay(lens.dipBps)
    val gap = outcome?.gap
    val threshold = fixed(lens.dipBps.toString(), 2)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF0F1D3D), Color(0xFF203865),
                if ((gap?.signum() ?: 0) < 0) Color(0xFF413270) else Color(0xFF1D4583))))
            .padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (gap == null) {
            Text(tr("Opening round recorded", "첫 라운드 기록 완료"), color = Ice,
                fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            if (remaining > 0L) {
                MatchClock(remaining)
            } else {
                Text(tr("Waiting for a fresh close", "새 종료 시세를 기다리는 중"),
                    color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
        } else {
            Text(tr("FINAL DIFFERENCE", "최종 차이"), color = Ice, fontSize = 12.sp,
                fontWeight = FontWeight.Bold, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            MatchDifference(gap)
        }
        val why = when (outcome?.action) {
            DecisionLens.Action.BUY -> when (gap?.signum()) {
                1 -> tr("B bought after a $threshold% dip. A’s opening quote gave more SOL for the same budget.",
                    "B도 ${threshold}% 하락 기준을 충족해 매수했어요. 같은 금액으로 A가 SOL을 더 많이 받았어요.")
                -1 -> tr("B’s $threshold% rule triggered. Waiting bought B more SOL for the same budget.",
                    "B가 ${threshold}% 하락 기준까지 기다려 같은 금액으로 SOL을 더 많이 받았어요.")
                else -> tr("B bought at the close. The two fills had the same closing value.",
                    "B도 종료 시점에 매수했어요. 두 매수분의 종료 평가액이 같아요.")
            }
            DecisionLens.Action.UNFILLED -> tr("B reached its entry price. Jupiter had no usable quote, so B kept the cash.",
                "B의 매수 조건을 충족했지만 유효한 Jupiter 견적이 없어 현금을 유지했어요.")
            DecisionLens.Action.HOLD -> when (gap?.signum()) {
                1 -> tr("B waited for a $threshold% drop. A’s SOL was worth more than the cash B kept.",
                    "B는 ${threshold}% 하락을 기다렸어요. A가 산 SOL의 가치가 B가 남긴 현금보다 컸어요.")
                -1 -> tr("B kept the cash. SOL closed below A’s break-even price.",
                    "B는 현금을 유지했고 종료 시세가 A의 손익분기점보다 낮았어요.")
                else -> tr("B kept the cash. A’s SOL matched it to the last micro-USDC.",
                    "B가 유지한 현금과 A가 산 SOL의 평가액이 소수점 여섯 자리까지 같아요.")
            }
            else -> tr("A bought at the open. B needs a $threshold% drop at the close.",
                "A는 시작할 때 샀어요. B는 종료 시세가 ${threshold}% 이상 하락하면 사요.")
        }
        Text(why, color = Color(0xFFE4EDFF), fontSize = 14.sp, lineHeight = 19.sp)
        HorizontalDivider(color = Color(0xFF46618E))
        LensRow(tr("SOL · USDC per coin", "SOL 한 개당 USDC"), lens.move ?: tr("OPEN", "시작"), Mint)
        if (LocalDensity.current.fontScale > 1.25f) {
            LensRow(tr("Open", "시작가"), fixed(lens.open.toString()))
            LensRow(tr("Close", "종료가"), lens.close?.let { fixed(it.toString()) } ?: tr("Pending", "확인 전"))
        } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(tr("Open", "시작가"), color = Ice, fontSize = 12.sp)
                Text(fixed(lens.open.toString()), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
            Text("→", color = Ice, fontSize = 20.sp)
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                Text(tr("Close", "종료가"), color = Ice, fontSize = 12.sp)
                Text(lens.close?.let { fixed(it.toString()) } ?: tr("Pending", "확인 전"),
                    color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
        }
        LensRow(tr("A · Break-even", "A · 손익분기점"), fixed(lens.breakEven.toString()), AOnDark)
        LensRow(tr("B · Buy at or below", "B · 이 가격 이하 매수"), fixed(lens.trigger(lens.dipBps).toString()), BOnDark)
    }
}

@Composable
private fun DipReplay(lens: DecisionLens, onRematch: (Long) -> Unit) {
    var choice by rememberSaveable(lens.dipBps) { mutableLongStateOf(lens.dipBps) }
    val replay = lens.replay(choice) ?: return
    Panel {
        Tag(tr("SAME PRICES · CHANGE B’S RULE", "같은 시세에서 B의 기준 바꾸기"))
        Body(tr("Try a different dip with the two saved prices. The signed result stays intact.",
            "기록한 두 시세로 다른 하락 기준을 시험해요. 서명한 경기 결과는 그대로예요."))
        DipChoices(lens.choices(), choice, true) { choice = it }
        val trigger = fixed(lens.trigger(choice).toString())
        Body(tr("B’s entry · $trigger USDC/SOL or less", "B의 매수 기준 · SOL당 ${trigger} USDC 이하"), true)
        Body(when (replay.action) {
            DecisionLens.Action.BUY -> tr("B buys with the saved closing quote.", "B가 기록된 종료 견적으로 매수해요.")
            DecisionLens.Action.HOLD -> tr("B keeps the cash.", "B는 현금을 유지해요.")
            DecisionLens.Action.UNFILLED -> tr("B qualifies, but the closing quote failed. B keeps the cash.",
                "매수 기준에 도달했지만 종료 견적을 받지 못해 B는 현금을 유지해요.")
            DecisionLens.Action.NO_QUOTE_RECORDED -> tr("B would qualify. The original rule never requested a closing quote, so the gap is unknown.",
                "매수 기준을 충족해요. 원래 경기에서는 종료 견적을 요청하지 않아 차이를 계산할 수 없어요.")
        })
        replay.gap?.let { gap ->
            val leader = if (gap.signum() > 0) "A" else "B"
            val difference = fixed(gap.abs().toString())
            Body(if (gap == BigInteger.ZERO) tr("The replay ends level.", "다시 계산한 결과는 무승부예요.")
                else tr("$leader leads by $difference USDC.", "${leader}가 ${difference} USDC 앞서요."), true)
        }
        if (choice != lens.dipBps) {
            Act(tr("Review this rule for a new match", "이 기준으로 새 경기 검토"), "act_rematch", true) { onRematch(choice) }
        }
    }
}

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
    var compareDip by rememberSaveable(id) { mutableStateOf(false) }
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
    val checkAt = maxOf(match.optLong("nextAt"), match.optLong("retryAt"))
    val remaining = ((checkAt - elapsedNow + 999L) / 1000L).coerceAtLeast(0)
    val canRetry = elapsedNow >= match.optLong("retryAt")
    val lens = remember(match) { DecisionLens.from(match) }

    Tag(tr("WALLET SIGNED · PRIVATE MATCH", "지갑 서명 완료 · 개인 경기"))
    Head(if (ended) tr("What did waiting change?", "기다리니 얼마나 달라졌을까?") else tr("Buy now vs wait", "바로 매수 vs 기다리기"))
    if (lens != null) DecisionCard(lens, remaining)
    if (count > 0) {
        Column(Modifier.fillMaxWidth()) {
            Text("Powered by CoinGecko API", fontSize = 13.sp, lineHeight = 17.sp, color = Blue,
                fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.coingecko.com/en/api")))
                }.padding(vertical = 6.dp))
            if (match.optString("marketSource") != "coingecko") {
                Text("On-chain data provided by GeckoTerminal", fontSize = 13.sp, lineHeight = 17.sp, color = Blue,
                    modifier = Modifier.clickable {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(match.optString("sourceUrl", "https://www.geckoterminal.com"))))
                    }.padding(vertical = 6.dp))
            }
            Text(tr("Simulated fills use Jupiter quotes.", "Jupiter 견적으로 모의 체결해요."),
                color = Muted, fontSize = 13.sp, lineHeight = 18.sp)
        }
    }
    if (ended && value != null) {
        if (lens == null) {
            Panel {
                Tag(tr("FINAL DIFFERENCE", "최종 차이"))
                if (value.signum() == 0) Body(tr("The two ghosts finished level.", "두 고스트의 최종 평가액이 같아요."), true)
                else {
                    val leader = if (value.signum() > 0) "A" else "B"
                    val amount = fixed(value.abs().toString())
                    Body(tr("Ghost $leader finished $amount USDC ahead.", "고스트 ${leader}의 최종 평가액이 $amount USDC 더 높아요."), true)
                }
                Body(tr("The saved details are incomplete or inconsistent. Rule replay is unavailable.",
                    "저장된 상세 기록이 누락되었거나 일치하지 않아 기준을 바꿔 볼 수 없어요."))
            }
        } else {
            Act(if (compareDip) tr("Close rule replay", "기준 비교 닫기") else tr("Test another dip", "하락 기준 바꿔보기"),
                "act_compare", true) { compareDip = !compareDip }
            if (compareDip) key(id) { DipReplay(lens, onRematch) }
        }
        Act(tr("Race again", "다시 겨루기"), "act_rematch", lens == null) { onRematch(match.getLong("thresholdB")) }
        Act(tr("Share result", "결과 공유"), "act_share") { onShare(gap, time) }
        Panel {
            Tag(tr("CLOSING BALANCES", "종료 평가액"))
            Stats("A", last?.optString("valueAMicros").orEmpty())
            Stats("B", last?.optString("valueBMicros").orEmpty())
        }
    } else Panel {
        if (lens == null) Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
            when (phase) {
                "awaiting_open" -> Body(tr("Waiting for an opening price", "첫 시세를 기다리는 중"), true)
                else -> Body(tr("Opening round recorded", "첫 라운드 기록 완료"), true)
            }
        }
        if (phase == "running" && remaining > 0) {
            Body(tr("Keep this screen open for the next check, or resume from My ghosts.",
                "이 화면을 열어 두면 다음 시세를 확인해요. 내 고스트에서 다시 열어도 돼요."))
        } else {
            Body(if (working) tr("Checking the latest SOL price and quote…", "최근 SOL 시세와 견적을 확인하고 있어요…")
                 else tr("Your signed match is saved on this phone.", "서명한 경기를 이 휴대폰에 저장했어요."))
        }
        if (working && !LocalReducedMotion.current) LinearProgressIndicator(Modifier.fillMaxWidth())
        val note = match.optString("note")
        if (unexpected || note in setOf("market_unavailable", "market_stale", "market_unchanged", "market_too_soon", "quote_unavailable", "market_disagreement")) {
            Body(if (unexpected) tr("The check could not finish. Your last saved observation is unchanged.",
                "확인을 마치지 못했어요. 마지막으로 저장한 기록은 그대로예요.") else pocketStatus(note))
            if (!canRetry && lens == null) {
                val wait = (match.optLong("retryAt") - elapsedNow + 999L) / 1000L
                Tag(tr("Retry in ${wait}s", "${wait}초 뒤 다시 확인"))
            }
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
            if (count == 2) {
                val interval = remember(match) {
                    runCatching {
                        val open = Instant.parse(observations.getJSONObject(0).getString("observedUtc"))
                        val close = Instant.parse(observations.getJSONObject(1).getString("observedUtc"))
                        java.time.Duration.between(open, close).seconds
                    }.getOrNull()
                }
                if (interval != null && interval >= 0L) {
                    Body(tr("Market timestamps · ${interval}s apart", "시세 관측 간격 · ${interval}초"))
                }
            }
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
                    val spent = tick.optString("amountInMicros").toLongOrNull()
                    if (lamports > 0 && spent != null) Body(tr("Jupiter · ${fixed(spent.toString())} USDC → ${fixed(lamports.toString(), 9)} SOL (simulated)",
                        "Jupiter 모의 체결 · ${fixed(spent.toString())} USDC → ${fixed(lamports.toString(), 9)} SOL"))
                }
            }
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
    note == "market_too_soon" ->
        tr("The latest market update is less than 60 seconds past the opening price. We’ll check again automatically.",
            "아직 시작 시세와 60초 이상 차이 나는 시세가 없어요. 자동으로 다시 확인해요.")
    note == "market_disagreement" ->
        tr("The GeckoTerminal trade and CoinGecko reference differ by more than 5%. Waiting for a consistent price.",
            "GeckoTerminal 거래가와 CoinGecko 참조 시세가 5% 넘게 달라 다음 시세를 기다려요.")
    else -> tr("A usable market update has not arrived yet. Check your connection or retry.",
        "사용할 수 있는 시세를 아직 받지 못했어요. 인터넷 연결을 확인하거나 다시 눌러 주세요.")
}
