package dev.ghostwallet

import android.content.Context
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import dev.ghostwallet.ai.GhostModel
import kotlinx.coroutines.*
import org.json.JSONObject

/** A foreground competitor. Only the server may accept, schedule and fill a decision. */
@Composable fun LiveAi(c:Context, match:JSONObject, ready:Boolean, remote:JSONObject?, settings:()->Unit) {
    val token=match.optJSONObject("receipt")?.optString("aiToken").orEmpty()
    if(match.optJSONObject("manifest")?.optString("league")=="weekly") return
    val id=match.getString("id")
    val store=remember {c.getSharedPreferences("ai-live",Context.MODE_PRIVATE)}
    var running by remember(id) {mutableStateOf(false)}
    var status by remember(id) {mutableStateOf(store.getString(id,"").orEmpty())}
    val url=serviceUrl(match.getString("server"))+"/v1/matches/"+id
    LaunchedEffect(id,running) {
        if(!running) return@LaunchedEffect
        while(isActive) {
            try {
                val input=request("$url/ai-context",bearer=token)
                val state=input.getString("status")
                if(state=="ended") {status="Match ended";running=false;break}
                if(state=="ready" && input.getString("roundId")!=store.getString("$id/round","")) {
                    val round=input.getString("roundId")
                    val decision=withContext(Dispatchers.IO){GhostModel.decide(c,GhostModel.SOL_MINT,
                        input.getLong("openMicros"),input.getLong("priceMicros"),input.getLong("availableUsdcMicros"),input.getLong("availableSolLamports"),
                        input.getLong("observedAt"),input.getLong("cutoff"),120000L)}
                    val payload=JSONObject().put("inputHash",input.getString("inputHash")).put("roundId",input.get("roundId"))
                        .put("action",decision.getString("action")).put("amountAtoms",decision.getString("amountAtoms")).put("reason",decision.getString("reason"))
                    val reply=request("$url/ai-decisions",payload,token)
                    status=reply.getString("status")+" · "+decision.getString("action")+" · "+decision.getString("reason")
                    store.edit().putString(id,status).putString("$id/round",round).putString("$id/$round",decision.put("serverInput",input).toString()).apply()
                } else if(state!="ready") status=state
            } catch(e:CancellationException) {throw e}
            catch(e:Exception) {status=e.message ?: "Service unavailable"}
            delay(10000L)
        }
    }
    DisposableEffect(id){onDispose {GhostModel.cancel()}}
    Panel {
        Tag(tr("LOCAL AI COMPETITOR","로컬 AI 선수"))
        Body(tr("Keep this screen open to send decisions before the server deadline. Missed rounds hold.","이 화면을 열어 두면 마감 전 판단을 전송해요. 제출하지 못한 라운드는 관망해요."))
        if(status.isNotEmpty()) Body(status,true)
        if(!ready) Act(tr("Set up local model","로컬 모델 설정"),"act_download"){settings()}
        else if(token.isNotEmpty()) Act(if(running) tr("Pause AI ghost","AI 고스트 일시정지") else tr("Start local AI ghost","로컬 AI 고스트 시작"),"ghost_ai") {
            running=!running
            if(!running) GhostModel.cancel()
        } else Body(tr("AI enrollment is unavailable for this match.","이 경기에는 AI 참가 권한이 없어요."))
        remote?.optJSONObject("state")?.optJSONObject("ai")?.let{ai ->
            if(ai.has("cash")) Body(tr("Available USDC","가용 USDC")+" · "+fixed(ai.getString("cash")))
        }
    }
}
