package dev.ghostwallet

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import org.json.JSONObject
import java.util.Locale

/** Shows the most recent observation saved by the app, with no background polling or address display. */
class PocketWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        update(context, manager, ids)
    }

    companion object {
        const val OPEN_MATCH = "dev.ghostwallet.OPEN_PRIVATE_MATCH"

        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, PocketWidget::class.java))
            if (ids.isNotEmpty()) update(context, manager, ids)
        }

        private fun update(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val match = Archive(context).use { it.latestPocket() }
            val ko = context.getSharedPreferences("ghost", Context.MODE_PRIVATE)
                .getBoolean("korean", Locale.getDefault().language == "ko")
            val (title, detail) = widgetText(match, ko)
            for (id in ids) {
                val launch = Intent(context, MainActivity::class.java).apply {
                    action = OPEN_MATCH
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    match?.let { putExtra("ghostMatchId", it.getString("id")) }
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

internal fun widgetText(match: JSONObject?, ko: Boolean): Pair<String, String> {
    fun l(en: String, kr: String) = if (ko) kr else en
    if (match == null) return l("Start a wallet match", "지갑으로 첫 경기 시작") to
        l("Buy now or wait for a dip?", "바로 살까, 하락을 기다릴까?")
    val observations = match.optJSONArray("observations")
    val last = observations?.optJSONObject(observations.length() - 1)
    if (match.optString("phase") != "ended" || last == null) return l("Your signed match", "내 서명 경기") to
        if (last == null) l("Waiting for opening price", "첫 시세 대기 중") else l("Open for the next valuation", "열어서 다음 평가 확인")
    val gap = last.optString("gapMicros").toBigIntegerOrNull()
        ?: return l("Latest match", "최근 경기") to l("Open result", "결과 확인")
    val leader = if (gap.signum() > 0) "A" else "B"
    val magnitude = fixed(gap.abs().toString())
    val outcome = if (gap.signum() == 0) l("Level finish", "무승부")
        else l("Ghost $leader led by $magnitude USDC", "고스트 ${leader}의 우위 $magnitude USDC")
    return l("Last result", "최근 경기 결과") to outcome
}
