package dev.ghostwallet

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigInteger
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** A replay is an observation, not a claim of ownership. No address, signature or tx link is saved. */
internal data class PastChoice(
    val at: Long, val lamports: Long, val cash: Long, val fee: Long?, val kind: String
) {
    init {
        require(at > 0 && lamports > 0 && cash in 1_000_000L..1_000_000_000_000L)
        require(kind in setOf("sale", "match", "sample") && (kind == "sale") == (fee != null))
        require((fee ?: 0) >= 0)
        val price = cash.toBigInteger() * 1_000_000_000L.toBigInteger() / lamports.toBigInteger()
        require(price in BigInteger.ONE..1_000_000_000_000L.toBigInteger())
    }

    fun json() = JSONObject().put("at", at).put("lamports", lamports.toString())
        .put("cash", cash.toString()).put("fee", fee?.toString()).put("kind", kind)

    fun book() = GhostBook.fromSale(lamports, cash, at, source = when (kind) {
        "sale" -> "Solana sale"
        "match" -> "Match · Jupiter quote"
        else -> "Sample · Jupiter quote"
    })
}

internal object SaleReplay {
    private const val RPC = "https://api.mainnet.solana.com"
    internal const val JUPITER = "JUP6LkbZbjS1jKKwapdHNy74zcZ3tLUZoi5QNyVTaV4"
    private val txLink = Regex("""https://(?:solscan\.io|explorer\.solana\.com)/tx/([1-9A-HJ-NP-Za-km-z]{64,88})/?(?:\?cluster=mainnet-beta)?""")

    // A bare base58 string could also be a private key. Only accept public explorer URLs.
    fun txId(link: String): String? {
        val id = txLink.matchEntire(link.trim())?.groupValues?.get(1) ?: return null
        val decoded = decode58(id)
        return id.takeIf { decoded.size == 64 && base58(decoded) == id && decoded.any { b -> b != 0.toByte() } }
    }

    suspend fun lookup(link: String): PastChoice? {
        val id = requireNotNull(txId(link))
        val options = JSONObject().put("commitment", "finalized").put("encoding", "jsonParsed")
            .put("maxSupportedTransactionVersion", 0)
        val reply = request(RPC, JSONObject().put("jsonrpc", "2.0").put("id", 1)
            .put("method", "getTransaction").put("params", JSONArray().put(id).put(options)))
        check(!reply.has("error"))
        return reply.optJSONObject("result")?.let { parse(it, id, System.currentTimeMillis()) }
    }

    private data class Token(val owner: String, val mint: String, val amount: BigInteger)
    private fun tokens(rows: JSONArray, accountCount: Int) = buildMap<Int, Token> {
        for (n in 0 until rows.length()) {
            val r = rows.getJSONObject(n)
            val index = r.getInt("accountIndex")
            require(index in 1 until accountCount && !containsKey(index))
            val mint = r.getString("mint")
            val owner = r.getString("owner")
            val ui = r.getJSONObject("uiTokenAmount")
            if (mint == PocketMatch.USDC) require(ui.getInt("decimals") == 6)
            if (mint == PocketMatch.SOL) require(ui.getInt("decimals") == 9)
            val amount = ui.getString("amount").toBigInteger()
            require(amount.signum() >= 0 && owner.isNotBlank() && mint.isNotBlank())
            put(index, Token(owner, mint, amount))
        }
    }

    /** Compare the fee payer's net SOL outflow to their net USDC inflow. Include owned token-account
     * lamports on both sides to cancel ATA rent and account for wrapped SOL exactly once. */
    fun parse(row: JSONObject, txId: String, now: Long): PastChoice? = runCatching {
        val tx = row.getJSONObject("transaction")
        val sigs = tx.getJSONArray("signatures")
        require(sigs.length() == 1 && sigs.getString(0) == txId)
        val msg = tx.getJSONObject("message")
        val keys = msg.getJSONArray("accountKeys")
        val payer = keys.getJSONObject(0).getString("pubkey")
        require(payer.isNotBlank() && keys.getJSONObject(0).getBoolean("signer"))
        require((1 until keys.length()).none { keys.getJSONObject(it).getBoolean("signer") })
        val instructions = msg.getJSONArray("instructions")
        require((0 until instructions.length()).count {
            instructions.getJSONObject(it).optString("programId") == JUPITER
        } == 1)
        val meta = row.getJSONObject("meta")
        require(meta.has("err") && meta.isNull("err"))
        val at = Math.multiplyExact(row.getLong("blockTime"), 1000L)
        require(at in 1..now)
        val fee = meta.getLong("fee")
        val before = meta.getJSONArray("preBalances")
        val after = meta.getJSONArray("postBalances")
        require(before.length() == keys.length() && after.length() == keys.length())
        val pre = tokens(meta.getJSONArray("preTokenBalances"), keys.length())
        val post = tokens(meta.getJSONArray("postTokenBalances"), keys.length())
        fun delta(i: Int): BigInteger {
            val start = before.getStringOrNumber(i)
            val end = after.getStringOrNumber(i)
            require(start.signum() >= 0 && end.signum() >= 0)
            return start - end
        }
        var spent = delta(0) - fee.toBigInteger()
        var received = BigInteger.ZERO
        for (i in pre.keys + post.keys) {
            val a = pre[i]
            val b = post[i]
            if (a?.owner != payer && b?.owner != payer) continue
            require(a == null || b == null || a.owner == b.owner && a.mint == b.mint)
            if (a == null) require(before.getStringOrNumber(i) == BigInteger.ZERO)
            if (b == null) require(after.getStringOrNumber(i) == BigInteger.ZERO)
            spent += delta(i)
            val change = (b?.amount ?: BigInteger.ZERO) - (a?.amount ?: BigInteger.ZERO)
            when (a?.mint ?: b?.mint) {
                PocketMatch.USDC -> received += change
                PocketMatch.SOL -> Unit
                else -> require(change == BigInteger.ZERO)
            }
        }
        PastChoice(at, spent.checkedLong(), received.checkedLong(), fee, "sale")
    }.getOrNull()

    private fun JSONArray.getStringOrNumber(i: Int) = get(i).toString().toBigInteger()

    fun fromRecord(row: JSONObject, sample: Boolean): PastChoice? = runCatching {
        if (!sample) {
            require(row.optString("kind") == "pocket" && row.optString("phase") == "ended")
            require(row.optString("signature").isNotBlank() && DecisionLens.from(row) != null)
        }
        val tick = row.getJSONArray("observations").getJSONObject(0)
        require(tick.getString("actionA") == "BUY")
        val quote = tick.optJSONObject("quote") ?: tick.getJSONObject("availableQuote")
        val amount = tick.getLong("amountInMicros")
        val tokens = tick.getLong("amountOutLamports")
        require(quote.getLong("amountOutLamports") == tokens && quote.getLong("amountInMicros") == amount)
        PastChoice(Instant.parse(quote.getString("receivedUtc")).toEpochMilli(), tokens, amount, null,
            if (sample) "sample" else "match")
    }.getOrNull()

    fun recordedClose(row: JSONObject, sample: Boolean): GhostMark? = runCatching {
        val ticks = row.getJSONArray("observations")
        val tick = ticks.getJSONObject(ticks.length() - 1)
        val source = if (sample || tick.getString("marketSource") == "geckoterminal") "GeckoTerminal" else "CoinGecko"
        GhostMark(Instant.parse(tick.getString("observedUtc")).toEpochMilli(), tick.getLong("priceMicros"), source)
    }.getOrNull()

    fun saved(context: Context): List<PastChoice> {
        val raw = context.getSharedPreferences("ghost-replays", Context.MODE_PRIVATE).getString("rows", "[]")
        val rows = runCatching { JSONArray(raw ?: "[]") }.getOrNull() ?: return emptyList()
        return (0 until rows.length()).mapNotNull { i ->
            runCatching {
                val r = rows.getJSONObject(i)
                PastChoice(r.getLong("at"), r.getLong("lamports"), r.getLong("cash"),
                    if (r.isNull("fee")) null else r.getLong("fee"), r.getString("kind"))
            }.getOrNull()
        }
    }

    fun save(context: Context, choices: List<PastChoice>) {
        val list = JSONArray()
        choices.forEach { list.put(it.json()) }
        context.getSharedPreferences("ghost-replays", Context.MODE_PRIVATE).edit().putString("rows", list.toString()).apply()
    }
}

@Composable
internal fun GhostHistory(ko: Boolean, onBack: () -> Unit, onSaved: () -> Unit) {
    fun t(en: String, kr: String) = if (ko) kr else en
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    val fmt = remember(ko) {
        DateTimeFormatter.ofPattern(if (ko) "yyyy년 M월 d일 HH:mm" else "MMM d, yyyy · HH:mm",
            if (ko) Locale.KOREAN else Locale.ENGLISH).withZone(ZoneId.systemDefault())
    }
    fun date(ms: Long) = fmt.format(Instant.ofEpochMilli(ms))
    fun label(choice: PastChoice) = when (choice.kind) {
        "sale" -> t("Solana sale", "솔라나 매도")
        "sample" -> t("Recorded example", "기록된 예시")
        else -> t("Paper match", "모의 경기")
    }
    var saved by remember { mutableStateOf(SaleReplay.saved(c)) }
    var records by remember { mutableStateOf(emptyMap<PastChoice, GhostMark?>()) }
    var selected by remember { mutableStateOf<PastChoice?>(null) }
    val portfolio = remember { GhostBook.load(c) }
    var mark by remember { mutableStateOf(portfolio?.latest?.takeIf { it.source == "CoinGecko" || it.source == "GeckoTerminal" }) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var link by remember { mutableStateOf("") }
    var showInput by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        records = withContext(Dispatchers.IO) {
            val own = runCatching { Archive(c).use { it.all() } }.getOrDefault(emptyList())
                .asSequence().mapNotNull { row -> SaleReplay.fromRecord(row, false)?.let {
                    it to SaleReplay.recordedClose(row, false)
                } }.take(4).toList()
            val demo = runCatching { recorded(c) }.getOrNull()?.let { row ->
                SaleReplay.fromRecord(row, true)?.let { it to SaleReplay.recordedClose(row, true) }
            }
            (own + listOfNotNull(demo)).toMap()
        }
    }
    fun refresh() {
        if (busy) return
        busy = true
        error = ""
        scope.launch {
            try {
                val next = GhostBook.spot()
                if (next.at >= (mark?.at ?: 0L)) mark = next
                if (next.at <= (selected?.at ?: 0L)) error = t("Waiting for a newer price.", "더 최근의 가격을 기다리고 있어요.")
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = t("No fresh price. Check your connection and retry.", "새 시세가 없어요. 연결 후 다시 시도해 주세요.") }
            finally { busy = false }
        }
    }
    fun open(choice: PastChoice) {
        error = ""
        selected = choice
        scope.launch { scroll.scrollTo(0) }
        val prev = mark
        if (prev == null || prev.at <= choice.at || !prev.freshAt(System.currentTimeMillis())) refresh()
    }
    val choice = selected
    Column(Modifier.fillMaxWidth().imePadding().verticalScroll(scroll).padding(horizontal = 20.dp)
        .padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Tag(t("DECISION REPLAY", "선택 복기"))
                Head(t("What if I held?", "계속 보유했다면?"))
            }
            TextButton(onClick = onBack) { Text(t("Close", "닫기")) }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (error.isNotEmpty()) Body(error, true)
        if (choice == null) {
            Body(t("See what the same SOL would be worth at a later price. No wallet connection needed.",
                "같은 수량의 SOL을 나중에 평가하면 얼마였을까요? 지갑 연결 없이 확인하세요."))
            if (saved.isNotEmpty()) {
                Tag(t("SAVED ON THIS PHONE", "이 휴대폰에 저장됨"))
                saved.forEach { item ->
                    Act(label(item) + " · " + date(item.at) + " · " + fixed(item.cash.toString()) + " USDC", "act_hold", enabled = !busy) { open(item) }
                }
            }
            if (records.isNotEmpty()) {
                Tag(t("REPLAY A BUY VS CASH", "매수와 현금 보유 비교"))
                records.keys.forEach { item ->
                    Act(label(item) + " · " + date(item.at), "act_replay", enabled = !busy) { open(item) }
                }
            }
            Act(t("Look up a public sale", "공개 매도 거래 조회"), "act_import", true, !busy) {
                showInput = !showInput
                scope.launch { scroll.animateScrollTo(scroll.maxValue) }
            }
            if (showInput) {
                Panel {
                    Body(t("Paste a Solscan or Solana Explorer transaction link. Only single-signer Jupiter v6 SOL → USDC swaps are supported.",
                        "Solscan 또는 Solana Explorer 거래 링크를 붙여 넣으세요. 서명자 1명의 Jupiter v6 SOL → USDC 교환만 지원해요."))
                    Input(t("Public transaction URL", "공개 거래 링크"), link, {
                        link = it.take(220)
                        error = ""
                    }, enabled = !busy)
                    Body(t("Look up sends just the public transaction ID to Solana’s mainnet RPC. Never enter keys or recovery words.",
                        "조회하면 공개 거래 ID만 솔라나 메인넷 RPC에 보내요. 개인 키나 복구 문구를 입력하지 마세요."))
                    val valid = remember(link) { SaleReplay.txId(link) != null }
                    if (link.isNotBlank() && !valid) Body(t("Use https://solscan.io/tx/… or https://explorer.solana.com/tx/…", "https://solscan.io/tx/… 또는 https://explorer.solana.com/tx/… 링크를 넣으세요."))
                    Act(t("Look up sale", "매도 조회"), "act_evidence", true, valid && !busy) {
                        busy = true
                        error = ""
                        scope.launch {
                            val found = try { SaleReplay.lookup(link) }
                            catch (e: CancellationException) { throw e }
                            catch (_: Exception) {
                                error = t("Solana RPC unavailable. Try later or use a recorded match.", "솔라나 RPC에 연결할 수 없어요. 나중에 다시 시도하거나 기록된 경기를 선택하세요.")
                                null
                            } finally { busy = false }
                            if (found != null) {
                                link = ""
                                showInput = false
                                open(found)
                            } else {
                                if (error.isBlank()) error = t("No supported finalized sale found. Check the trade and network.", "지원하는 확정 매도 거래를 찾지 못했어요. 거래와 네트워크를 확인하세요.")
                                scroll.animateScrollTo(0)
                            }
                        }
                    }
                }
            }
        } else {
            val sale = choice.fee != null
            val now = System.currentTimeMillis()
            val later = listOfNotNull(mark, records[choice]).filter { it.at > choice.at && it.at <= now }.maxByOrNull { it.at }
            val held = later?.let { runCatching { GhostBook.valueMicros(choice.lamports, it.priceMicros) }.getOrNull() }
            val sol = fixed(choice.lamports.toString(), 9)
            val cash = fixed(choice.cash.toString())
            Column(Modifier.fillMaxWidth().background(Ink, RoundedCornerShape(22.dp)).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(label(choice) + " · " + date(choice.at), color = Color(0xffd3dfff), fontSize = 13.sp)
                if (held != null) {
                    val difference = held - choice.cash
                    val title = when {
                        difference > 0 -> t("Holding SOL led by", "SOL 보유 우위")
                        difference < 0 -> t("Keeping cash led by", "현금 보유 우위")
                        else -> t("Same value", "동일한 가치")
                    }
                    Text(title, color = Color.White, fontSize = 16.sp)
                    Text(fixed(kotlin.math.abs(difference).toString()) + " USDC", fontSize = 27.sp,
                        color = Color(0xff91f5de), fontWeight = FontWeight.Bold, lineHeight = 33.sp)
                    Text("$sol SOL ≈ " + fixed(held.toString()) + " USDC", color = Color.White)
                    val prefix = if (!later.freshAt(now)) t("Saved price", "저장 시세") else t("As of", "시세 시각")
                    Text(prefix + " · " + date(later.at), fontSize = 13.sp, color = Color(0xffd3dfff))
                    Text(later.source + " · " + fixed(later.priceMicros.toString()) + " USDC/SOL", fontSize = 13.sp, color = Color(0xffd3dfff))
                    Text(t("Powered by CoinGecko API", "CoinGecko API 제공"), fontSize = 12.sp, color = Color(0xffd3dfff))
                } else Text(t("Waiting for a later valuation", "이후 시세를 기다리고 있어요"), color = Color.White)
            }
            Panel {
                Body(if (sale) "$sol SOL → $cash USDC" else "$cash USDC → $sol SOL", true)
                if (sale) {
                    val fee = fixed(requireNotNull(choice.fee).toString(), 9)
                    Body(t("Net changes for the fee payer. Network fee of $fee SOL excluded. Token account rent is offset. Other costs such as tips may remain.",
                        "수수료 납부자의 순잔액 변동이에요. 네트워크 수수료 $fee SOL과 토큰 계좌 예치금은 제외하며 팁 등 기타 비용은 포함될 수 있어요."))
                } else Body(t("Jupiter’s recorded opening quote for a simulated buy. The alternative is keeping the same USDC.",
                    "모의 매수 당시 Jupiter의 시작 견적이에요. 같은 USDC를 보유한 경우와 비교해요."))
                Body(t("Indicative value only. No live trade or exit quote.", "참고용 평가액이에요. 실제 매매나 매도 견적은 없어요."))
            }
            Act(t("Refresh price", "가격 새로고침"), "act_retry", enabled = !busy) { refresh() }
            val pinned = choice in saved
            Act(if (pinned) t("Remove from saved", "저장 목록에서 빼기") else t("Save this comparison", "이 비교 저장"),
                if (pinned) "util_close" else "act_hold", !pinned, pinned || saved.size < 12) {
                saved = if (pinned) saved - choice else listOf(choice) + saved
                SaleReplay.save(c, saved)
            }
            if (!pinned && saved.size >= 12) Body(t("Remove one of your 12 saved comparisons to add another.", "저장한 비교 12개 중 하나를 뺀 뒤 추가하세요."))
            if (portfolio == null && later != null && later.freshAt(now) && held != null && choice.kind != "sample") {
                Body(t("Start a paper portfolio with cash as your baseline and the same SOL as the hold ghost. No prices between those dates are inferred.",
                    "현금을 기준으로 같은 수량의 SOL을 보유하는 고스트와 비교해요. 중간 기간 가격은 추정하지 않아요."))
                Act(t("Start a portfolio", "포트폴리오 시작"), "act_create", enabled = !busy) {
                    if (GhostBook.load(c) == null) {
                        if (runCatching { choice.book().step(later).save(c) }.isSuccess) onSaved()
                        else error = t("Refresh the price and try again.", "가격을 새로고침하고 다시 시도해 주세요.")
                    }
                }
            }
            TextButton(onClick = {
                selected = null
                error = ""
                scope.launch { scroll.scrollTo(0) }
            }, enabled = !busy) { Text(t("← All replays", "← 복기 목록")) }
        }
    }
}
