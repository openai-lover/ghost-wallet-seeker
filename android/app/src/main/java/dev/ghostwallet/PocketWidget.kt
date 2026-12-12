package dev.ghostwallet

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Shows the most recent observation saved by the app, with no background polling or address display. */
class PocketWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        val app = context.applicationContext
        worker.launch {
            try {
                runCatching { lock.withLock { update(app, manager, ids) } }
            } finally { pending?.finish() }
        }
    }

    companion object {
        const val OPEN_MATCH = "dev.ghostwallet.OPEN_PRIVATE_MATCH"
        private val worker = CoroutineScope(Dispatchers.IO + SupervisorJob())
        private val lock = Mutex()

        fun refresh(context: Context) {
            val app = context.applicationContext
            worker.launch {
                runCatching {
                    lock.withLock {
                        val manager = AppWidgetManager.getInstance(app)
                        val ids = manager.getAppWidgetIds(ComponentName(app, PocketWidget::class.java))
                        if (ids.isNotEmpty()) update(app, manager, ids)
                    }
                }
            }
        }

        private fun update(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val match = runCatching { Archive(context).use { preferredMatch(it.all()) } }.getOrNull()
            val book = runCatching { GhostBook.load(context) }.getOrNull()
            val openBook = match == null || (match.optString("phase") == "ended" && book != null)
            val ko = context.getSharedPreferences("ghost", Context.MODE_PRIVATE)
                .getBoolean("korean", false)
            val (title, detail) = if (openBook) bookWidgetText(book, ko) else widgetText(match, ko)
            for (id in ids) {
                val launch = Intent(context, MainActivity::class.java).apply {
                    action = if (openBook) GhostSocial.OPEN_BOOK else OPEN_MATCH
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    if (!openBook) match?.let { putExtra("ghostMatchId", it.getString("id")) }
                }
                val pending = PendingIntent.getActivity(context, id, launch,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                val view = RemoteViews(context.packageName, R.layout.pocket_widget)
                view.setTextViewText(R.id.pocket_widget_title, title)
                view.setTextViewText(R.id.pocket_widget_detail, detail)
                view.setOnClickPendingIntent(R.id.pocket_widget, pending)
                manager.updateAppWidget(id, view)
            }
        }
    }
}

/** Rows are newest first. A completed receipt should never hide a running signed match. */
internal fun preferredMatch(rows: List<JSONObject>): JSONObject? {
    val matches = rows.filter { it.optString("kind") == "pocket" && it.optBoolean("verified") && it.optString("id").isNotBlank() }
    return matches.firstOrNull { it.optString("phase") in setOf("running", "awaiting_open") }
        ?: matches.firstOrNull { it.optString("phase") == "ended" }
}

private fun widgetTime(at: Long) = DateTimeFormatter.ofPattern("MM/dd HH:mm", Locale.ENGLISH)
    .withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(at))

internal fun bookWidgetText(book: GhostBook?, ko: Boolean): Pair<String, String> {
    if (book == null) return if (ko) "나의 고스트" to "다른 선택도 비교해 보세요"
        else "Ghost Portfolio" to "Try a different decision"
    val best = book.best
    val title = when {
        book.lines.map { it.valueMicros }.distinct().size == 1 -> if (ko) "모두 동률" else "All ghosts tied"
        best.id == "mine" -> if (ko) "내 선택" else "Your pick"
        best.id == "hold" -> if (ko) "보유" else "Hold"
        best.id == "cash" -> if (ko) "현금" else "Cash"
        best.dipBps != null -> "−" + socialDip(requireNotNull(best.dipBps))
        else -> if (ko) "최고 성과" else "Top ghost"
    }
    val time = widgetTime(book.latest.at)
    val provider = if (book.latest.source.contains("terminal", true)) "GeckoTerminal" else "CoinGecko API"
    val result = ghostReturn(best.valueMicros, book.budgetMicros)
    return "$title  $result" to (if (ko) "모의 · $time\n$provider 제공" else "Paper · $time\nPowered by $provider")
}

internal fun widgetText(match: JSONObject?, ko: Boolean): Pair<String, String> {
    fun l(en: String, kr: String) = if (ko) kr else en
    if (match == null) return l("Start a wallet match", "지갑으로 첫 경기 시작") to
        l("Buy now or wait for a dip?", "바로 살까, 하락을 기다릴까?")
    val observations = match.optJSONArray("observations")
    val last = observations?.optJSONObject(observations.length() - 1)
    if (match.optString("phase") != "ended" || last == null) {
        val next = maxOf(match.optLong("nextAt"), match.optLong("retryAt"))
        val hint = when {
            next > 0 -> l("Check from ", "다음 확인 ") + widgetTime(next)
            last == null -> l("Waiting for opening price", "첫 시세 대기 중")
            else -> l("Open for the next valuation", "열어서 다음 평가 확인")
        }
        return l("Your signed match", "내 서명 경기") to hint
    }
    val gap = last.optString("gapMicros").toBigIntegerOrNull()
        ?: return l("Latest match", "최근 경기") to l("Open result", "결과 확인")
    val leader = if (gap.signum() > 0) "A" else "B"
    val magnitude = fixed(gap.abs().toString())
    val outcome = if (gap.signum() == 0) l("Level finish", "무승부")
        else l("Ghost $leader led by $magnitude USDC", "고스트 ${leader}의 우위 $magnitude USDC")
    return l("Last result", "최근 경기 결과") to outcome
}
