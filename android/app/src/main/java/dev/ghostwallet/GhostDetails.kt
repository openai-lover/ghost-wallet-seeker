package dev.ghostwallet

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
private fun ChoiceStrip(options: List<String>, current: String, select: (String) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val cols = (maxWidth.value / LocalDensity.current.fontScale / 90).toInt().coerceIn(1, options.size)
        Column {
            options.chunked(cols).forEach { group ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    group.forEach { choice ->
                        FilterChip(selected = choice == current, onClick = { select(choice) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Blue,
                                selectedLabelColor = Color.White), label = { Text(choice, fontWeight = FontWeight.Bold) })
                    }
                }
            }
        }
    }
}

@Composable
private fun DipInput(percent: String, onChange: (String) -> Unit, enabled: Boolean) {
    Column {
        OutlinedTextField(percent, { raw ->
            val text = raw.replace(',', '.')
            if (text.matches(Regex("[0-9]{0,2}([.][0-9]{0,2})?"))) onChange(text)
        }, Modifier.fillMaxWidth(), singleLine = true, enabled = enabled,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            label = { Text(tr("Buy after this drop (%)", "매수 하락률 (%)")) })
        if (enabled) ChoiceStrip(listOf("1%", "3%", "5%", "10%"), "$percent%") {
            onChange(it.removeSuffix("%"))
        }
    }
}

private fun parseDip(percent: String) = percent.toBigDecimalOrNull()?.movePointRight(2)?.toInt()?.takeIf { it in 1..9999 }

@Composable
internal fun GhostSetup(ko: Boolean, shared: Int?, past: Boolean, loading: Boolean,
    onStart: (Long, Int) -> Unit, onPast: (Long, Int) -> Unit, onHistory: () -> Unit) {
    fun t(en: String, kr: String) = if (ko) kr else en
    var budget by rememberSaveable { mutableStateOf("1,000") }
    var percent by rememberSaveable(shared) { mutableStateOf(fixed((shared ?: 300).toString(), 2)) }
    val dip = parseDip(percent)
    val amount = budget.replace(",", "").toLong() * 1_000_000
    Tag(if (shared != null) t("SHARED RULE  /  PREVIEW", "공유 규칙  /  미리보기") else t("PAPER TRADING", "모의 투자"))
    Head(t("One start. Three ghosts.", "같은 출발선, 세 가지 선택"))
    Body(t("You start in USDC. Compare buying SOL now, staying in cash and buying a dip. Tap You to make a paper trade.",
        "USDC로 시작해 지금 매수, 현금 보유, 하락 시 매수를 비교해요. ‘나의 선택’을 눌러 모의 매매해 보세요."))
    Panel {
        Tag(t("PRACTICE USDC EACH", "각각의 모의 자금 (USDC)"))
        ChoiceStrip(listOf("100", "1,000", "10,000"), budget) { if (!loading) budget = it }
        DipInput(percent, { percent = it }, !loading)
        GhostNote(if (dip == null) t("Enter a drop from 0.01% to 99.99%.", "0.01~99.99%를 입력하세요.")
            else t("Checks saved prices on refresh. No fees or real trades.", "새로고침 때 저장한 시세로 비교해요. 수수료와 실제 거래는 없어요."))
    }
    Act(if (loading) t("Checking SOL price…", "SOL 시세 확인 중…") else t("Start at current price", "현재가로 시작"),
        "act_create", true, !loading && dip != null) { dip?.let { onStart(amount, it) } }
    if (past) Act(t("Start from last match", "지난 경기 시세로 시작"), "act_replay", false, !loading && dip != null) {
        dip?.let { onPast(amount, it) }
    }
    TextButton(onClick = onHistory, enabled = !loading) { Text(t("Replay a past decision  →", "과거 선택 복기하기  →")) }
}

@Composable
internal fun GhostEditor(ko: Boolean, book: GhostBook, shared: Int?, loading: Boolean,
    onSave: (String, Int) -> Unit) {
    fun t(en: String, kr: String) = if (ko) kr else en
    val existing = book.lines.mapNotNull { it.dipBps }
    val initial = shared ?: listOf(500, 300, 1000, 100, 200, 400, 700, 800, 900).first { it !in existing }
    var name by rememberSaveable(initial) { mutableStateOf(if (shared != null) t("Shared ghost", "공유 고스트") else t("Patient ghost", "기다림")) }
    var percent by rememberSaveable(initial) { mutableStateOf(fixed(initial.toString(), 2)) }
    val dip = parseDip(percent)
    Tag(if (shared != null) t("SHARED RULE  /  PREVIEW", "공유 규칙  /  미리보기") else t("NEW GHOST", "새 고스트"))
    Head(t("How far would you wait?", "얼마나 떨어지면 살까요?"))
    if (existing.size >= 8) {
        Body(t("You have eight dip rules. Open a ghost to remove a rule first.", "하락 규칙 8개를 모두 썼어요. 고스트를 열어 하나를 지워 주세요."))
        return
    }
    Input(t("Ghost name", "고스트 이름"), name, { if (it.length <= 24 && it.none { c -> c.isISOControl() }) name = it })
    DipInput(percent, { percent = it }, !loading)
    if (dip == null) GhostNote(t("Choose 0.01% to 99.99%.", "0.01~99.99%를 입력하세요."), NegativeInk)
    else if (dip in existing) GhostNote(t("This dip is already in your portfolio. Pick another.", "이미 사용하는 하락률이에요. 다른 값을 입력하세요."), NegativeInk)
    else Panel {
        val trigger = fixed((book.open.priceMicros * (10000 - dip) / 10000).toString())
        Tag(t("BUY SOL AT OR BELOW", "SOL 모의 매수 기준가 이하"))
        Body("$trigger USDC", true)
        GhostNote(t("Buy once at the first saved price that qualifies, starting from ${localRaceTime(book.open.at, false)}. Earlier samples are replayed.",
            "${localRaceTime(book.open.at, true)}부터 저장한 시세 중 처음 조건을 충족한 가격에 한 번 매수해요. 과거 기록도 다시 계산합니다."))
        GhostSource(book)
    }
    Act(t("Add ghost", "고스트 추가"), "act_create", true, !loading && name.isNotBlank() && dip != null && dip !in existing) {
        dip?.let { onSave(name.trim(), it) }
    }
}

@Composable
internal fun GhostPosition(ko: Boolean, book: GhostBook, line: GhostLine, loading: Boolean,
    now: Long, refresh: () -> Unit, onTrade: (Boolean) -> Unit, onRename: (String) -> Unit, onRemove: () -> Unit) {
    fun t(en: String, kr: String) = if (ko) kr else en
    val dip = line.dipBps
    val isMine = line.id == "mine"
    val cash = line.solLamports == 0L
    Tag(t("PAPER POSITION", "모의 보유 현황"))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Art(ghostArt(line), Modifier.size(46.dp))
        Spacer(Modifier.width(10.dp))
        Head(ghostName(line, ko))
    }
    Panel {
        Text("${ghostMoney(line.valueMicros)} USDC", fontSize = 25.sp, lineHeight = 31.sp, color = Ink, fontWeight = FontWeight.Bold)
        if (!isMine) Body(ghostGap(line.deltaMicros) + t(" USDC vs you", " USDC · 나의 선택 대비"))
        if (dip != null) {
            val trigger = fixed((book.open.priceMicros * (10000 - dip) / 10000).toString())
            Body(t("Buy at or below $trigger USDC per SOL", "SOL당 $trigger USDC 이하일 때 매수"))
        }
        if (cash) Body(if (dip == null) t("Holding USDC", "USDC 보유 중") else t("Waiting for the dip", "하락 대기 중"), true)
        else {
            Body("${fixed(line.solLamports.toString(), 9)} SOL", true)
            line.boughtAt?.let { at -> GhostNote(t("Holding since ", "보유 시작 ") + localRaceTime(at, ko)) }
        }
        GhostNote("${localRaceTime(book.latest.at, ko)}  ·  ${fixed(book.latest.priceMicros.toString())} USDC/SOL")
        GhostSource(book)
    }
    if (isMine) {
        val ready = book.latest.freshAt(now) && book.canTrade
        GhostNote(t("Exchange your entire practice position at the displayed price. No fees, transfers or live orders.",
            "표시한 가격에 모의 보유 자산 전액을 교환해요. 수수료, 송금, 실제 주문은 없어요."))
        if (!ready) Body(t("A new price is needed before the next paper trade.", "다음 모의 매매에는 새 시세가 필요해요."))
        Act(if (cash) t("Paper buy SOL", "SOL 모의 매수") else t("Paper sell SOL", "SOL 모의 매도"),
            if (cash) "act_buy" else "act_sell", true, !loading && ready) { onTrade(cash) }
        Act(t("Refresh price", "시세 새로고침"), "act_retry", !ready, !loading, refresh)
    } else if (dip != null) {
        var name by rememberSaveable(line.id) { mutableStateOf(line.name) }
        var confirm by rememberSaveable(line.id) { mutableStateOf(false) }
        Input(t("Ghost name", "고스트 이름"), name, { if (it.length <= 24 && it.none { c -> c.isISOControl() }) name = it })
        Act(t("Save name", "이름 저장"), "act_edit", true, !loading && name.isNotBlank() && name.trim() != line.name) {
            onRename(name.trim())
        }
        if (confirm) GhostNote(t("Remove this rule? Your saved prices and other ghosts stay.", "이 규칙을 삭제할까요? 저장한 시세와 다른 고스트는 유지돼요."))
        TextButton(onClick = { if (confirm) onRemove() else confirm = true }, enabled = !loading) {
            Text(if (confirm) t("Confirm removal", "삭제 확인") else t("Remove ghost", "고스트 삭제"), color = NegativeInk)
        }
    }
}

@Composable
internal fun GhostWeek(ko: Boolean, book: GhostBook) {
    fun t(en: String, kr: String) = if (ko) kr else en
    val from = book.weekStart
    Tag(t("WEEKLY REPORT", "주간 리포트"))
    Head(t("How did you do?", "지난 한 주는 어땠을까요?"))
    GhostNote(t("Tracking since ", "추적 시작 ") + localRaceTime(book.open.at, ko) + "  ·  " +
        t("${book.marks.size} saved prices", "저장한 시세 ${book.marks.size}개"))
    if (from == null) Body(t("A week needs a price from seven to eight days before your latest sample. Here’s the change since you started.",
        "최근 시세보다 7~8일 앞선 기록이 필요해요. 지금은 시작 이후의 변화를 보여드려요."))
    Panel {
        Tag(if (from == null) t("SINCE START  /  USDC", "시작 대비  /  USDC") else t("WEEKLY CHANGE  /  USDC", "주간 변화  /  USDC"))
        GhostNote(localRaceTime((from ?: book.open).at, ko) + "  →  " + localRaceTime(book.latest.at, ko))
        book.lines.forEach { line ->
            val net = book.weekGain(line) ?: (line.valueMicros - book.budgetMicros)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Art(ghostArt(line), Modifier.size(32.dp))
                Text(ghostName(line, ko), Modifier.weight(1f), color = Ink, fontWeight = FontWeight.Bold)
                Text(ghostGap(net), color = if (net > 0) PositiveInk else if (net < 0) NegativeInk else Muted,
                    fontWeight = FontWeight.Bold)
            }
        }
        GhostSource(book)
    }
    GhostNote(t("Only saved samples count. Prices between checks and trading costs are excluded.",
        "저장한 관측값만 사용해요. 확인 사이의 가격과 거래 비용은 반영하지 않아요."))
}
