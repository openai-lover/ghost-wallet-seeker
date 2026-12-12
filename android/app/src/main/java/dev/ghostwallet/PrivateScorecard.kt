package dev.ghostwallet

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.json.JSONObject

internal fun localRaceTime(ms: Long, ko: Boolean): String =
    DateTimeFormatter.ofPattern(if (ko) "M월 d일 · HH:mm" else "MMM d · HH:mm",
        if (ko) Locale.KOREAN else Locale.ENGLISH)
        .withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(ms))

internal data class Finish(val id: String, val dip: Long, val lead: Int, val filled: Boolean, val missed: Boolean)

/** Derived on the phone. Only consistent private match receipts enter the score. */
internal fun privateFinishes(rows: List<JSONObject>): List<Finish> = rows.mapNotNull { row ->
    val id = row.optString("id")
    if (id.isBlank() || row.optString("kind") != "pocket" || row.optString("phase") != "ended" ||
        row.optString("signature").isBlank()) return@mapNotNull null
    val lens = DecisionLens.from(row) ?: return@mapNotNull null
    val result = lens.replay(lens.dipBps) ?: return@mapNotNull null
    Finish(id, lens.dipBps, result.gap?.signum() ?: return@mapNotNull null,
        result.action == DecisionLens.Action.BUY, result.action == DecisionLens.Action.UNFILLED)
}.distinctBy { it.id }

@Composable
internal fun PrivateScorecard(rows: List<JSONObject>, ko: Boolean, open: (String)->Unit,
    start: (Long)->Unit, replay: ()->Unit) {
    fun t(en:String,kr:String) = if(ko) kr else en
    val results = remember(rows) { privateFinishes(rows) }
    val ongoing = rows.firstOrNull { it.optString("kind") == "pocket" &&
        it.optBoolean("verified") && it.optString("phase") in setOf("running","awaiting_open") }
    val context = LocalContext.current
    val mgr = remember(context) { AppWidgetManager.getInstance(context) }
    val provider = remember(context) { ComponentName(context,PocketWidget::class.java) }
    var pinHelp by remember { mutableStateOf(false) }
    Tag(t("ON THIS PHONE", "이 휴대폰에 저장된 기록"))
    Head(t("Was it worth waiting?", "기다리는 게 나았을까?"))
    if (ongoing != null) {
        Act(t("Resume signed match","서명한 경기 이어보기"),"act_open",true) { open(ongoing.getString("id")) }
    }
    if (results.isEmpty()) {
        Panel {
            Tag(t("YOUR FIRST RESULT","첫 경기 결과"))
            Body(t("Sign a practice match. After the first price, wait a minute and open the match to compare both choices.",
                "모의경기에 서명하고 첫 시세가 잡히면 1분 뒤 경기를 열어 두 선택을 비교하세요."))
            if(ongoing==null) Act(t("Start a wallet match","지갑으로 경기 시작"),"act_sign",true) { start(50L) }
            Act(t("Explore a recorded match","기록된 경기 보기"),"act_replay",false,onClick=replay)
        }
    } else {
        val blue = results.count { it.lead > 0 }
        val purple = results.count { it.lead < 0 }
        val tied = results.size - blue - purple
        val filled = results.count { it.filled }
        val missed = results.count { it.missed }
        Panel {
            Tag(t("FINISHED MATCHES","완료된 경기")+"  ·  "+results.size)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                for ((name,count,color) in listOf(Triple(t("A bought","A 즉시 매수"),blue,Blue),
                        Triple(t("B waited","B 대기 전략"),purple,Purple))) {
                    Column(Modifier.weight(1f)) {
                        Text(name,color=color,fontWeight=FontWeight.SemiBold,fontSize=15.sp)
                        Text(count.toString()+t(if(count==1) " win" else " wins","승"),
                            color=color,fontWeight=FontWeight.Bold,fontSize=24.sp)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(8.dp))) {
                for ((count,color) in listOf(blue to Blue,tied to Border,purple to Purple)) {
                    if(count>0) Spacer(Modifier.weight(count.toFloat()).fillMaxHeight().background(color))
                }
            }
            Body(t("Ties · $tied", "무승부 · ${tied}회"))
            Body(t("B bought in $filled of ${results.size} matches.","총 ${results.size}회 중 B가 매수한 경기는 ${filled}회예요."),true)
            if (missed>0) Body(t("No valid closing quote for B in $missed qualifying matches.",
                "B가 매수 조건에 도달했지만 견적을 받지 못한 경기가 ${missed}회 있어요."))
            Body(t("Counts include all signed dip settings on this device. Replays and open matches are excluded.",
                "이 기기에서 서명한 모든 하락 기준을 포함해요. 재생과 진행 중인 경기는 제외해요."))
        }
        val last=results.first()
        Act(t("Open last result","최근 결과 보기"),"act_open",true) { open(last.id) }
        val dip=fixed(last.dip.toString(),2)
        Act(t("Race again at −$dip%","−${dip}% 기준으로 재대결"),"act_rematch") { start(last.dip) }
    }
    Panel {
        Tag(t("HOME SCREEN WIDGET","홈 화면 위젯"))
        Body(t("Check the last saved result or tap to resume a match. Your address stays hidden.",
            "저장된 최근 결과를 확인하고 눌러서 경기를 이어가세요. 지갑 주소는 표시하지 않아요."))
        if(mgr.isRequestPinAppWidgetSupported && !pinHelp) {
            TextButton(onClick={
                pinHelp = !runCatching { mgr.requestPinAppWidget(provider,null,null) }.getOrDefault(false)
            }) { Text(t("Add Ghost Wallet widget","고스트월렛 위젯 추가")) }
        } else Body(t("On your home screen, long press an empty spot and choose Widgets → Ghost Wallet.",
            "홈 화면의 빈 곳을 길게 누른 뒤 위젯 → Ghost Wallet을 선택하세요."))
    }
}
