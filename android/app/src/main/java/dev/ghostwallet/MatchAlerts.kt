package dev.ghostwallet

import android.Manifest
import android.app.*
import android.app.job.*
import android.content.*
import android.content.pm.PackageManager
import android.database.sqlite.*
import android.os.Build
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.*
import org.json.JSONObject

private class AlertDb(context: Context) : SQLiteOpenHelper(context, "match-alerts.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE watches(id TEXT PRIMARY KEY,url TEXT NOT NULL,ended INTEGER NOT NULL DEFAULT 0)")
        db.execSQL("CREATE TABLE inbox(matchId TEXT NOT NULL,event TEXT NOT NULL,kind TEXT NOT NULL,stamp TEXT NOT NULL,PRIMARY KEY(matchId,event,kind))")
    }
    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) = Unit
}

object MatchAlerts {
    private const val JOB = 716411
    fun watch(context: Context, serviceUrl: String, matchId: String) {
        val id = java.util.UUID.fromString(matchId).toString()
        val base = dev.ghostwallet.serviceUrl(serviceUrl)
        AlertDb(context).use { it.writableDatabase.execSQL("INSERT OR IGNORE INTO watches(id,url) VALUES(?,?)", arrayOf(id,base)) }
        val scheduler = context.getSystemService(JobScheduler::class.java)
        if (scheduler.getPendingJob(JOB) == null) scheduler.schedule(JobInfo.Builder(JOB, ComponentName(context, MatchWatchService::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPeriodic(15 * 60000L).build())
    }
}

private data class MatchNotice(val id: String, val event: String, val kind: String, val stamp: String)

private fun changes(matchId: String, snapshot: JSONObject): List<MatchNotice> {
    val rows = snapshot.getJSONObject("state").getJSONArray("rounds")
    val notices = mutableListOf<MatchNotice>()
    var leader = 0
    for (i in 0 until rows.length()) {
        val row = rows.getJSONObject(i)
        if (row.optString("status") != "marked") continue
        val next = row.optString("gapMicros").toBigIntegerOrNull()?.signum() ?: continue
        if (next != 0 && leader != 0 && next != leader)
            notices.add(MatchNotice(matchId,row.getString("eventId"),if (next>0) "A" else "B",row.getString("utc")))
        if (next != 0) leader = next
    }
    if (snapshot.optString("status") == "ended") {
        val last = if (rows.length()>0) rows.getJSONObject(rows.length()-1).getString("eventId") else "end"
        val end = snapshot.getJSONObject("manifest").getLong("end")
        notices.add(MatchNotice(matchId,last,"end",java.time.Instant.ofEpochMilli(end).toString()))
    }
    return notices
}

private fun label(kind: String, ko: Boolean) = when(kind) {
    "A", "B" -> if (ko) "고스트 ${kind}가 앞섰어요" else "Ghost ${kind} took the lead"
    else -> if (ko) "경기가 끝났어요" else "Your match has ended"
}

class MatchWatchService : JobService() {
    private var running: Job? = null
    override fun onStartJob(params: JobParameters): Boolean {
        running = CoroutineScope(Dispatchers.IO).launch {
            var retry = false
            AlertDb(this@MatchWatchService).use { store ->
                val db = store.writableDatabase
                val watched = db.rawQuery("SELECT id,url FROM watches WHERE ended=0",null).use { c ->
                    buildList { while(c.moveToNext()) add(c.getString(0) to c.getString(1)) }
                }
                for ((id,url) in watched) {
                    ensureActive()
                    try {
                        val state = request("$url/v1/matches/$id")
                        if (state.optString("matchId") != id) continue
                        val added = mutableListOf<MatchNotice>()
                        db.beginTransaction()
                        try {
                            for (n in changes(id,state)) {
                                val values = ContentValues().apply { put("matchId",id); put("event",n.event); put("kind",n.kind); put("stamp",n.stamp) }
                                if (db.insertWithOnConflict("inbox",null,values,SQLiteDatabase.CONFLICT_IGNORE) >= 0) added.add(n)
                            }
                            if (state.optString("status") == "ended") db.execSQL("UPDATE watches SET ended=1 WHERE id=?", arrayOf(id))
                            db.setTransactionSuccessful()
                        } finally { db.endTransaction() }
                        added.lastOrNull()?.let { post(it) }
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { retry = true }
                }
            }
            jobFinished(params, retry)
        }
        return true
    }
    override fun onStopJob(params: JobParameters): Boolean { running?.cancel(); return true }
    private fun post(n: MatchNotice) {
        val prefs = getSharedPreferences("ghost-alerts", MODE_PRIVATE)
        if (!prefs.getBoolean("optIn",false)) return
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("rounds", "Match updates", NotificationManager.IMPORTANCE_DEFAULT))
        val ko = prefs.getBoolean("ko",false)
        val open = Intent(this,MainActivity::class.java).setData(Uri.Builder().scheme("ghost-inbox").authority("event").appendPath(n.id).appendPath(n.event).build())
            .setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra("ghostMatchId",n.id).putExtra("ghostEventId",n.event)
        val action = PendingIntent.getActivity(this,0,open,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = Notification.Builder(this,"rounds").setSmallIcon(android.R.drawable.ic_menu_recent_history)
            .setContentTitle(label(n.kind,ko)).setContentText(n.stamp).setContentIntent(action).setAutoCancel(true).build()
        nm.notify(n.id,1,notification)
    }
}

@Composable
fun MatchInbox(ko: Boolean, onOpenMatch: (String,String) -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("ghost-alerts",Context.MODE_PRIVATE) }
    var enabled by remember { mutableStateOf(prefs.getBoolean("optIn",false) && context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()) }
    var notices by remember { mutableStateOf(emptyList<MatchNotice>()) }
    LaunchedEffect(ko) {
        prefs.edit().putBoolean("ko",ko).apply()
        notices = withContext(Dispatchers.IO) {
            AlertDb(context).use { db -> db.readableDatabase.rawQuery("SELECT matchId,event,kind,stamp FROM inbox ORDER BY stamp DESC LIMIT 50",null).use { c ->
                buildList { while(c.moveToNext()) add(MatchNotice(c.getString(0),c.getString(1),c.getString(2),c.getString(3))) }
            } }
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        enabled = granted
        prefs.edit().putBoolean("optIn",granted).apply()
    }
    Text(if(ko) "경기 알림" else "Match updates",style=MaterialTheme.typography.titleLarge)
    Text(if(ko) "선두가 바뀌거나 경기가 끝나면 알려드려요. Android 절전 모드에서는 늦어질 수 있어요."
         else "Get an update when the lead changes or a match ends. Android power saving can delay delivery.")
    Act(if (enabled) (if(ko) "알림 끄기" else "Turn off notifications") else (if(ko) "알림 켜기" else "Enable notifications"),"act_alerts") {
        if (enabled) { enabled=false; prefs.edit().putBoolean("optIn",false).apply() }
        else if (Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        else { enabled=true; prefs.edit().putBoolean("optIn",true).apply() }
    }
    if (notices.isEmpty()) Text(if(ko) "아직 받은 경기 소식이 없어요." else "No match updates yet.")
    notices.forEach { n -> TextButton(onClick={onOpenMatch(n.id,n.event)}) { Text(label(n.kind,ko) + " · " + n.stamp) } }
}
