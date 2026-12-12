package dev.ghostwallet

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private const val WEEKLY = 716422
private const val CHANNEL = "ghost_weekly"
private const val WEEK = 604800000L
private const val WINDOW = 6 * 3600000L

internal fun weeklyDue(since: Long, now: Long) = since > 0 && now >= since && now - since >= WEEK - WINDOW

private fun Context.weeklyPrefs() = getSharedPreferences("ghost-weekly", Context.MODE_PRIVATE)

private fun Context.allowWeekly(): Boolean {
    val manager = getSystemService(NotificationManager::class.java)
    if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
    return manager.areNotificationsEnabled() && manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
}

private fun Context.scheduleWeekly(requested: Boolean): Boolean {
    val scheduler = getSystemService(JobScheduler::class.java)
    val nm = getSystemService(NotificationManager::class.java)
    val active = requested && allowWeekly() && runCatching {
        nm.createNotificationChannel(NotificationChannel(CHANNEL,"Ghost Wallet weekly review",NotificationManager.IMPORTANCE_DEFAULT))
        val job = JobInfo.Builder(WEEKLY, ComponentName(this, GhostReviewJob::class.java))
            .setPeriodic(WEEK, WINDOW).setPersisted(true).build()
        scheduler.schedule(job) == JobScheduler.RESULT_SUCCESS
    }.getOrDefault(false)
    if (!active) {
        scheduler.cancel(WEEKLY)
        nm.cancel(WEEKLY)
    }
    weeklyPrefs().edit().putLong("since", if (active) System.currentTimeMillis() else 0L).apply()
    return active
}

/** One opt-in local reminder. No price fetches or account information on the lock screen. */
class GhostReviewJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        val prefs = weeklyPrefs()
        val now = System.currentTimeMillis()
        if (!weeklyDue(prefs.getLong("since",0), now) || !allowWeekly()) return false
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        val ko = getSharedPreferences("ghost",MODE_PRIVATE).getBoolean("korean",false)
        val open = Intent(this,MainActivity::class.java).apply {
            action = GhostSocial.OPEN_BOOK
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val tap = PendingIntent.getActivity(this, WEEKLY, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notice = Notification.Builder(this,CHANNEL)
            .setSmallIcon(R.drawable.ic_ghost_review)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setContentTitle(if (ko) "이번 주 고스트 돌아보기" else "Your weekly ghost check-in")
            .setContentText(if (ko) "앱을 열어 시세를 갱신하고 내 선택을 비교하세요." else "Open Ghost Wallet to refresh prices and compare your choices.")
            .setContentIntent(tap).setAutoCancel(true).build()
        try {
            getSystemService(NotificationManager::class.java).notify(WEEKLY,notice)
            prefs.edit().putLong("since",now).apply()
        } catch (_: SecurityException) {
            // Permission can be revoked between the check and the call.
        }
        return false
    }

    override fun onStopJob(params: JobParameters): Boolean = false
}

@Composable
fun GhostWeeklyToggle(ko: Boolean) {
    val ctx = LocalContext.current
    var enabled by remember {
        mutableStateOf(ctx.weeklyPrefs().getLong("since",0) > 0 &&
            ctx.getSystemService(JobScheduler::class.java).getPendingJob(WEEKLY) != null && ctx.allowWeekly())
    }
    var denied by remember { mutableStateOf(false) }
    fun update(wanted: Boolean) {
        enabled = ctx.scheduleWeekly(wanted)
        denied = wanted && !enabled
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        update(granted)
        denied = !granted || !enabled
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(if (ko) "주간 복기 알림" else "Weekly check-in", color = Ink, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text(if (denied) (if (ko) "알림이 꺼져 있어요. Android 알림 설정을 확인하세요." else "Reminder off. Check Android notification settings.")
                else if (ko) "일주일에 한 번 내 선택을 돌아봐요. 절전 모드에서는 알림이 늦어질 수 있어요."
                else "A weekly reminder to review your choices. Battery saving may delay it.",
                fontSize = 13.sp, lineHeight = 18.sp, color = Muted)
        }
        Switch(checked = enabled, onCheckedChange = { value ->
            if (value && Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                request.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else update(value)
        })
    }
}

@Composable
fun GhostWidgetButton(ko: Boolean) {
    val ctx = LocalContext.current
    val manager = remember(ctx) { ctx.getSystemService(AppWidgetManager::class.java) }
    val provider = remember(ctx) { ComponentName(ctx,PocketWidget::class.java) }
    var help by remember { mutableStateOf(!manager.isRequestPinAppWidgetSupported) }
    if (!help) {
        Act(if (ko) "홈 화면에 위젯 추가" else "Add home screen widget", "nav_home") {
            help = !runCatching { manager.requestPinAppWidget(provider,null,null) }.getOrDefault(false)
        }
    } else Body(if (ko) "홈 화면을 길게 누르고 위젯에서 Ghost Wallet을 선택하세요."
        else "Long-press your home screen, then choose Widgets → Ghost Wallet.")
}
