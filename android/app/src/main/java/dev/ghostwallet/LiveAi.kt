package dev.ghostwallet

import android.content.Context
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import dev.ghostwallet.ai.GhostModel
import kotlinx.coroutines.*
import org.json.JSONObject

internal fun aiCash(remote:JSONObject?):String? {
    val raw=remote?.optJSONObject("state")?.optJSONObject("ai")?.optJSONObject("basket")?.opt("cash")
    val amount=raw as? String ?: return null
    return amount.takeIf{it.isNotBlank() && it.all{c -> c in '0'..'9'}}?.let{fixed(it)}
}

internal fun skippedRound(error:ServiceError):Boolean = error.status==409 &&
    error.code in setOf("late_or_stale_context","decision_already_locked")

/** A foreground competitor. Only the server may accept, schedule and fill a decision. */
@Composable fun LiveAi(c:Context, match:JSONObject, ready:Boolean, remote:JSONObject?, settings:()->Unit) {
    val token=match.optJSONObject("receipt")?.optString("aiToken").orEmpty()
    if(match.optJSONObject("manifest")?.optString("league")=="weekly") return
    val id=match.getString("id")
    val store=remember {c.getSharedPreferences("ai-live",Context.MODE_PRIVATE)}
    var running by remember(id) {mutableStateOf(false)}
    var status by remember(id) {mutableStateOf(store.getString(id,"").orEmpty())}
    var previousMiss by remember(id) {mutableStateOf(false)}
    val ko=LocalKorean.current
    val url=serviceUrl(match.getString("server"))+"/v1/matches/"+id
    LaunchedEffect(id,running) {
        if(!running) return@LaunchedEffect
        while(isActive) {
            try {
                val input=request("$url/ai-context",bearer=token)
                val state=input.getString("status")
                if(state=="ended") {status=if(ko) "경기가 종료됐어요." else "Match ended.";running=false;previousMiss=false;break}
                if(state=="ready" && input.getString("roundId")!=store.getString("$id/round","")) {
                    val round=input.getString("roundId")
                    val decision=withContext(Dispatchers.IO){GhostModel.decide(c,GhostModel.SOL_MINT,
                        input.getLong("openMicros"),input.getLong("priceMicros"),input.getLong("availableUsdcMicros"),input.getLong("availableSolLamports"),
                        input.getLong("observedAt"),input.getLong("cutoff"),120000L)}
                    val payload=JSONObject().put("inputHash",input.getString("inputHash")).put("roundId",input.get("roundId"))
                        .put("action",decision.getString("action")).put("amountAtoms",decision.getString("amountAtoms")).put("reason",decision.getString("reason"))
                    try {
                        val reply=request("$url/ai-decisions",payload,token)
                        status=reply.getString("status")+" · "+decision.getString("action")+" · "+decision.getString("reason")
                        previousMiss=false
                        store.edit().putString(id,status).putString("$id/round",round).putString("$id/$round",decision.put("serverInput",input).toString()).apply()
                    } catch(e:ServiceError) {
                        if(!skippedRound(e)) throw e
                        previousMiss=true
                        status=if(e.code=="late_or_stale_context") {
                            if(ko) "이 라운드의 제출 시간이 지났어요. 다음 유효 라운드에서 다시 판단해요."
                            else "This round closed. The ghost will decide again at the next fresh round."
                        } else {
                            if(ko) "이번 라운드의 판단은 이미 잠겼어요. 다음 유효 라운드를 기다려요."
                            else "This round already has a decision. Waiting for the next fresh round."
                        }
                        store.edit().putString(id,status).putString("$id/round",round).apply()
                    }
                } else if(state!="ready" && !previousMiss) status=if(ko) "다음 유효 라운드를 기다리고 있어요." else "Waiting for a fresh round."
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
        Body(tr("Available USDC","가용 USDC")+" · "+(aiCash(remote) ?: tr("Unavailable","확인 전")))
    }
}
