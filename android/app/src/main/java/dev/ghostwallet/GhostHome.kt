package dev.ghostwallet

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

internal val PositiveInk = Color(0xff006857)
internal val NegativeInk = Color(0xffab3347)
private val Ice = Color(0xff9df8d9)
private val Mist = Color(0xffc6d5f6)
internal fun ghostMoney(v: Long): String =
    DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(Locale.US))
        .format(BigDecimal.valueOf(v, 6).setScale(2, RoundingMode.HALF_UP))

internal fun ghostGap(v: Long): String = when {
    v == 0L -> "0.00"
    v in -9_999L..9_999L -> (if (v > 0) "+" else "−") + fixed(kotlin.math.abs(v).toString())
    v > 0 -> "+" + ghostMoney(v)
    else -> "−" + ghostMoney(-v)
}

internal fun ghostName(line: GhostLine, ko: Boolean): String = when (line.id) {
    "mine" -> if (ko) "나의 선택" else "You"
    "hold" -> if (!ko) line.name else if (line.name == "Never sold") "계속 보유" else "매수 후 보유"
    "cash" -> if (ko) "현금 보유" else "Stay in cash"
    else -> line.name
}

internal fun ghostArt(line: GhostLine) = when (line.id) {
    "mine" -> "act_practice"
    "hold" -> "ghost_hold"
    "cash" -> "act_hold"
    else -> "ghost_rule"
}

@Composable
internal fun GhostNote(text: String, color: Color = Muted, modifier: Modifier = Modifier) {
    Text(text, modifier, fontSize = 13.sp, lineHeight = 18.sp, color = color)
}

private fun credit(source: String) = when {
    source.contains("GeckoTerminal", true) -> "On-chain data provided by GeckoTerminal"
    source.contains("CoinGecko", true) -> "Powered by CoinGecko API"
    else -> source
}

@Composable
internal fun GhostSource(book: GhostBook) {
    val sources = book.marks.map { credit(it.source) }.distinct()
    GhostNote(sources.joinToString("  ·  "))
}

/** Empty portfolios do not display invented quotes, rankings or a simulated history. */
@Composable
private fun PortfolioIntro() {
    val quiet = LocalReducedMotion.current
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }
    val progress by animateFloatAsState(if (quiet || entered) 1f else 0f, tween(if (quiet) 0 else 500), label = "Ghost reveal")
    BoxWithConstraints(Modifier.fillMaxWidth().clip(RoundedCornerShape(25.dp)).background(Color(0xff080f25))) {
        val available = maxWidth.value / LocalDensity.current.fontScale
        val small = available < 295f
        Image(painterResource(R.drawable.ghost_crossroads), null,
            Modifier.matchParentSize().graphicsLayer { scaleX = 1.04f - .04f * progress; scaleY = scaleX },
            contentScale = ContentScale.Crop, alignment = Alignment.CenterEnd)
        Box(Modifier.matchParentSize().background(Brush.horizontalGradient(
            0f to Color(0xff080f25), .38f to Color(0xf2080f25), .67f to (if (small) Color(0xcf080f25) else Color(0x25080f25)), 1f to Color.Transparent
        )))
        Column(Modifier.fillMaxWidth(if (small) .90f else .67f).heightIn(min = 167.dp)
            .padding(start = 18.dp, top = 18.dp, bottom = 18.dp), verticalArrangement = Arrangement.Center) {
            Text(tr("GHOST PORTFOLIO", "고스트 포트폴리오"), color = Ice, fontSize = 11.sp,
                lineHeight = 15.sp, letterSpacing = 1.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(11.dp))
            val size = if (available < 329f) 24.sp else 28.sp
            Text(tr("Every choice.", "다른 선택을"), color = Color.White, fontSize = size,
                lineHeight = 30.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-.8).sp)
            Text(tr("A new ghost.", "따라가 보세요."), color = Color(0xffc8baff), fontSize = size,
                lineHeight = 30.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-.8).sp)
            Spacer(Modifier.height(11.dp))
            GhostNote(tr("SOL  /  Paper trading", "SOL  /  모의 투자"), Mist)
        }
    }
}

/** Time-proportional sample positions. A one-point history has no interpolated trend. */
@Composable
private fun PriceTrace(book: GhostBook, ko: Boolean) {
    val points = book.marks.takeLast(64)
    if (points.size < 2) return
    val low = points.minOf { it.priceMicros }
    val high = points.maxOf { it.priceMicros }
    val span = (points.last().at - points.first().at).coerceAtLeast(1L)
    val label = if (ko) "최근 SOL 관측값 ${points.size}개" else "Last ${points.size} SOL observations"
    Canvas(Modifier.fillMaxWidth().height(42.dp).semantics { contentDescription = label }) {
        val gap = 5.dp.toPx()
        val height = size.height - 2 * gap
        val width = size.width - 2 * gap
        fun point(m: GhostMark) = Offset(
            gap + width * ((m.at - points.first().at).toDouble() / span).toFloat(),
            if (high == low) size.height / 2 else gap + height * ((high - m.priceMicros).toDouble() / (high - low)).toFloat()
        )
        drawLine(Mist.copy(alpha = .22f), Offset(gap, point(points.first()).y),
            Offset(gap + width, point(points.first()).y), 1.dp.toPx())
        points.zipWithNext().forEach { (a, b) ->
            drawLine(Ice, point(a), point(b), 2.dp.toPx(), StrokeCap.Round)
        }
        drawCircle(Ice, 3.dp.toPx(), point(points.first()))
        drawCircle(Ice.copy(alpha = .25f), gap, point(points.last()))
        drawCircle(Color.White, 3.dp.toPx(), point(points.last()))
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        GhostNote(localRaceTime(points.first().at, ko), Mist, Modifier.weight(1f))
        GhostNote(localRaceTime(points.last().at, ko), Mist, Modifier.weight(1f))
    }
}

@Composable
private fun PortfolioHeader(book: GhostBook, ko: Boolean, fresh: Boolean, loading: Boolean, refresh: () -> Unit) {
    val mine = book.mine
    val gain = mine.valueMicros - book.budgetMicros
    val shade = if (gain < 0) Color(0xffffb7c5) else Ice
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
        .background(Brush.linearGradient(listOf(Color(0xff09112b), Color(0xff172c59), Color(0xff362967))))
        .padding(horizontal = 18.dp, vertical = 15.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(tr("MY PAPER PORTFOLIO", "내 모의 포트폴리오"), fontWeight = FontWeight.Bold,
                    color = Ice, fontSize = 11.sp, lineHeight = 15.sp, letterSpacing = .9.sp)
                Text(ghostMoney(mine.valueMicros), color = Color.White, fontSize = 31.sp, lineHeight = 37.sp,
                    letterSpacing = (-1).sp, fontWeight = FontWeight.ExtraBold)
                GhostNote("${ghostGap(gain)} USDC  ·  " + tr("since start", "시작 대비"), shade)
            }
            Art("ghost_hero", Modifier.size(70.dp))
        }
        HorizontalDivider(Modifier.padding(vertical = 5.dp), color = Color.White.copy(alpha = .13f))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("SOL  /  ${ghostMoney(book.latest.priceMicros)} USDC", fontSize = 14.sp,
                    lineHeight = 19.sp, fontWeight = FontWeight.Bold, color = Color.White)
                GhostNote((if (fresh) tr("As of ", "기준 ") else tr("Saved ", "저장됨 ")) +
                    localRaceTime(book.latest.at, ko), Mist)
            }
            TextButton(onClick = refresh, enabled = !loading,
                colors = ButtonDefaults.textButtonColors(contentColor = Ice, disabledContentColor = Mist)) {
                Text(if (loading) tr("Checking…", "확인 중…") else tr("Refresh", "새로고침"), fontWeight = FontWeight.Bold)
            }
        }
        PriceTrace(book, ko)
        Text(book.marks.map { credit(it.source) }.distinct().joinToString("  ·  "),
            fontSize = 11.sp, lineHeight = 15.sp, color = Mist)
    }
}

@Composable
private fun GhostRow(line: GhostLine, ko: Boolean, onClick: () -> Unit) {
    val isMine = line.id == "mine"
    val dip = line.dipBps
    val hint = when {
        isMine -> tr("Your paper trades", "직접 모의 매매")
        dip != null -> "−${fixed(dip.toString(), 2)}%  ·  " +
            if (line.boughtAt == null) tr("Waiting", "대기 중") else tr("Bought", "매수됨")
        line.id == "hold" -> tr("SOL from day one", "처음부터 SOL 보유")
        else -> tr("Keep USDC", "USDC 보유")
    }
    val shade = when {
        isMine -> Blue
        line.deltaMicros > 0 -> PositiveInk
        line.deltaMicros < 0 -> NegativeInk
        else -> Muted
    }
    val sub = if (isMine) tr("Baseline", "비교 기준") else if (line.deltaMicros == 0L)
        tr("Even", "동일") else ghostGap(line.deltaMicros)
    BoxWithConstraints(Modifier.fillMaxWidth().background(if (isMine) Tinted else Color.White)
        .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp, vertical = 12.dp)) {
        val tight = maxWidth.value / LocalDensity.current.fontScale < 265f
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(39.dp).background(if (isMine) Color.White else if (dip == null)
                Color(0xffe9f7f2) else Color(0xfff1ebff), RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
                Art(ghostArt(line), Modifier.size(36.dp))
            }
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text(ghostName(line, ko), fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold,
                    color = Ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                GhostNote(hint)
                if (tight) Text("${ghostMoney(line.valueMicros)}  ·  $sub", color = shade, fontSize = 14.sp,
                    lineHeight = 20.sp, fontWeight = FontWeight.Bold)
            }
            if (!tight) Column(horizontalAlignment = Alignment.End) {
                Text(ghostMoney(line.valueMicros), color = Ink, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold)
                GhostNote(sub, shade)
            }
            Text("›", color = Muted, fontSize = 21.sp, modifier = Modifier.padding(start = 9.dp))
        }
    }
}

@Composable
private fun PortfolioList(book: GhostBook, ko: Boolean, add: () -> Unit, select: (GhostLine) -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Your ghosts", "내 고스트"), modifier = Modifier.weight(1f), fontWeight = FontWeight.ExtraBold,
                color = Ink, fontSize = 21.sp, lineHeight = 26.sp, letterSpacing = (-.5).sp)
            TextButton(onClick = add) { Text(tr("+ New ghost", "+ 고스트 추가"), fontWeight = FontWeight.Bold) }
        }
        GhostNote(tr("Practice USDC  ·  Difference from you", "모의 USDC  ·  내 선택과의 차이"))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
            .border(1.dp, Border, RoundedCornerShape(20.dp))) {
            val rows = listOf(book.mine) + book.lines.filter { it.id != "mine" }.sortedByDescending { it.valueMicros }
            rows.forEachIndexed { index, item ->
                if (index > 0) HorizontalDivider(color = Border)
                GhostRow(item, ko) { select(item) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GhostHome(
    ko: Boolean, history: List<JSONObject>, onMatch: () -> Unit, onOpenMatch: (String) -> Unit,
    sharedDip: Int? = null, onDipHandled: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var book by remember { mutableStateOf(GhostBook.load(context)) }
    var modal by rememberSaveable { mutableStateOf("") }
    var lineId by rememberSaveable { mutableStateOf("") }
    var shared by rememberSaveable { mutableStateOf<Int?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val launches = history.filter { it.optString("kind") == "pocket" && it.optBoolean("verified") }
    val completed = launches.firstOrNull { it.optString("phase") == "ended" }
    val ongoing = launches.firstOrNull { it.optString("phase") in setOf("awaiting_open", "running") }
    fun t(en: String, kr: String) = if (ko) kr else en
    fun close() { modal = ""; shared = null; error = "" }
    fun show(name: String) { error = ""; modal = name }
    fun save(updated: GhostBook) {
        updated.save(context)
        book = updated
        now = System.currentTimeMillis()
    }
    fun change(done: Boolean = true, block: () -> GhostBook) {
        if (loading) return
        try {
            save(block())
            if (done) close()
        } catch (_: Exception) {
            error = t("Couldn’t save this change. Check the rule and latest price.",
                "변경을 저장하지 못했어요. 규칙과 최근 시세를 확인해 주세요.")
        }
    }
    fun fetch(budget: Long? = null, dip: Int = 300) {
        if (loading) return
        loading = true
        error = ""
        val before = book
        val target = modal
        scope.launch {
            try {
                val mark = GhostBook.spot()
                if (book !== before || (budget != null && modal != target)) return@launch
                val next = if (budget != null) GhostBook.start(mark, budget, dip) else before?.step(mark) ?: return@launch
                save(next)
                if (budget != null) close()
                else if (before != null && next.latest.at == before.latest.at) {
                    error = t("No newer SOL price yet. Check again shortly.", "새 SOL 시세를 기다리고 있어요. 잠시 후 확인해 주세요.")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (book === before) error = if (budget != null)
                    t("A fresh SOL price is unavailable. Try again or replay a past decision.",
                        "최신 SOL 시세를 받지 못했어요. 다시 시도하거나 과거 결정을 복기해 보세요.")
                else t("No fresh SOL price. Showing your saved comparison.", "새 시세가 없어 저장한 비교를 보여드려요.")
            } finally { loading = false }
        }
    }
    LaunchedEffect(sharedDip) {
        if (sharedDip != null && sharedDip in 1..9999) {
            shared = sharedDip
            show(if (book == null) "create" else "add")
            onDipHandled()
        }
    }
    LaunchedEffect(Unit) {
        if (book?.fresh == false && modal.isEmpty()) fetch()
        while (true) { delay(10_000); now = System.currentTimeMillis() }
    }
    val present = book
    if (present == null) {
        PortfolioIntro()
        Body(t("Track what buying, holding or waiting would be worth. Each ghost starts with the same practice funds.",
            "지금 사거나 기다렸다면 얼마일까요? 같은 모의 자금으로 여러 선택을 추적해요."))
        Act(t("Create my portfolio", "포트폴리오 만들기"), "act_create", true) { show("create") }
    } else {
        PortfolioHeader(present, ko, now - present.latest.at in 0L..120000L, loading) { fetch() }
        if (error.isNotEmpty() && modal.isEmpty()) GhostNote(error, NegativeInk)
    }
    if (ongoing != null) {
        Act(t("Resume signed match", "서명한 경기 이어보기"), "act_open", true) { onOpenMatch(ongoing.getString("id")) }
    } else {
        Act(t("Start a wallet match", "지갑으로 경기 시작"), "act_sign", present != null) { onMatch() }
    }
    if (present != null) {
        PortfolioList(present, ko, { show("add") }) { line -> lineId = line.id; show("detail") }
        GhostShareActions(present, ko)
    } else GhostNote(t("Sign two rules for a one-minute practice match. No funds move.",
        "두 규칙에 서명하고 1분간 모의 경기를 해보세요. 실제 자산은 이동하지 않아요."))
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color.White)) {
        ExploreItem("act_replay", t("What if I held?", "매도하지 않았다면?"),
            t("Replay a sale or a past match", "매도와 지난 경기를 복기해요"), Color(0xfff0eaff)) { show("history") }
        if (present != null) {
            HorizontalDivider(Modifier.padding(start = 72.dp, end = 16.dp), color = Border)
            ExploreItem("act_evidence", t("Weekly report", "주간 리포트"),
                t("Compare your choices over seven days", "최근 7일간 내 선택을 비교해요"), Tinted) { show("week") }
        }
    }
    if (present != null) {
        GhostWeeklyToggle(ko)
        GhostWidgetButton(ko)
    }
    if (modal.isNotEmpty()) {
        ModalBottomSheet(
            onDismissRequest = { close() },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Paper
        ) {
            if (modal == "history") {
                GhostHistory(ko, onBack = { close() }, onSaved = { book = GhostBook.load(context); close() })
            } else {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)
                    .padding(bottom = 26.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
                    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (error.isNotBlank()) GhostNote(error, NegativeInk)
                    when {
                        modal == "create" && present == null -> GhostSetup(ko, shared, completed != null, loading,
                            onStart = { budget, dip -> fetch(budget, dip) },
                            onPast = { budget, dip ->
                                if (completed != null) {
                                    change { GhostBook.fromMatch(completed, budget, dip) }
                                    if (book != null) fetch()
                                }
                            }, onHistory = { show("history") })
                        modal == "add" && present != null -> GhostEditor(ko, present, shared, loading,
                            onSave = { name, dip -> change { present.add(name, dip) } })
                        modal == "detail" && present != null -> present.lines.firstOrNull { it.id == lineId }?.let { item ->
                            GhostPosition(ko, present, item, loading, now, { fetch() },
                                onTrade = { buy -> change { present.trade(buy) } },
                                onRename = { name -> change { present.rename(lineId, name) } },
                                onRemove = { change { present.remove(lineId) } })
                        }
                        modal == "week" && present != null -> GhostWeek(ko, present)
                    }
                    TextButton(onClick = { close() }, modifier = Modifier.fillMaxWidth()) { Text(t("Close", "닫기")) }
                }
            }
        }
    }
}
