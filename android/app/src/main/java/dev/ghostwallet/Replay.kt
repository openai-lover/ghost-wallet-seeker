package dev.ghostwallet

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.*
import dev.ghostwallet.ai.GhostModel
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

@Composable fun ReplayScreen(item:JSONObject, ko:Boolean,busy:Boolean,modelReady:Boolean,onFork:()->Unit,
                             onAI:()->Unit,onShare:(String,String)->Unit) {
    fun l(en:String,k:String)=if(ko) k else en
    val c=LocalContext.current
    val events=item.getJSONArray("observations")
    if(events.length()==0) {Body(l("No observations recorded.","기록된 시세가 없어요."));return}
    val turning=item.optJSONObject("turningPoint")
    var index by rememberSaveable(item.optString("id")) { mutableIntStateOf(0) }
    val row=events.getJSONObject(index)
    val private=item.optString("kind")=="practice"
    val last=events.getJSONObject(events.length()-1)
    val actionA=row.optString("actionA");val actionB=row.optString("actionB")
    Tag(l("RECORDED PRACTICE","기록 재생 · 연습"))
    Head(if(private) l("Your replay","내 전략 재생") else l("One bought. One waited.","한 고스트만 매수했어요."))
    Body(if(private) l("Same recording, your opening thresholds.","같은 기록에 내 매수 기준을 적용했어요.") else l("Ghost A bought 20 USDC at the opening quote. Ghost B waited for a 5% dip.","A는 시작 시 20 USDC를 매수하고 B는 5% 하락을 기다렸어요."))
    Panel {
        Tag(l("SOURCE & PERIOD","출처와 기간"));Body("GeckoTerminal · Jupiter",true)
        Body(item.getString("startUtc")+" → "+item.getString("endUtc"))
        TextButton(onClick={ c.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(item.getString("sourceUrl")))) }) {Text("On-chain data provided by GeckoTerminal")}
    }
    Panel {
        Tag(l("PORTFOLIO VALUE · USDC","평가액 · USDC"))
        val plots=(0 until events.length()).map{events.getJSONObject(it)}
        PriceChart(plots,index)
        Body(l("A in blue · B in purple · Hold in gray","파랑 A · 보라 B · 회색 관망"))
        Stats("A",row.optString("valueAMicros"));Stats("B",row.optString("valueBMicros"));Stats(l("Hold","관망"),row.optString("valueHoldMicros"))
        Stats(l("A − B","A − B"),row.optString("gapMicros"))
    }
    if(turning!=null && turning.optString("deltaGapMicros","0")!="0") {
        Act(l("Open turning point","승부처 보기"),"act_turning",true) {
            index=(0 until events.length()).firstOrNull{events.getJSONObject(it).optString("eventId")==turning.optString("eventId")} ?: index
        }
    }
    Panel {
        Tag(row.optString("eventId")+"   ·   "+row.optString("utc"))
        for((side,action) in listOf("A" to actionA,"B" to actionB)) Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
            val art=when(action) {"BUY" -> "act_buy";"SELL" -> "act_sell";"HOLD" -> "act_hold";else -> "act_evidence"}
            Art(art,Modifier.size(26.dp));Body("$side · $action",true)
        }
        if(turning?.optString("eventId")==row.optString("eventId")) {
            Stats(l("Gap change","격차 변화"),turning.optString("deltaGapMicros"))
            val id=turning.optString("lastDivergenceEventId")
            (0 until events.length()).map{events.getJSONObject(it)}.firstOrNull{it.optString("eventId")==id}?.let{divergence ->
                Body(l("Earlier decision: ","앞선 결정 · ")+divergence.getString("utc")+" · A "+divergence.getString("actionA")+" / B "+divergence.getString("actionB"))
            }
        }
        if(!row.isNull("quoteId")) {
            Body(l("Simulated fill","모의 체결")+" · "+fixed(row.getString("amountInMicros"))+" USDC → "+fixed(row.getString("amountOutLamports"),9)+" SOL")
            Body("Quote · "+row.getString("quoteId"))
        }
        if(!row.isNull("priceMicros")) Body("1 SOL = "+fixed(row.getString("priceMicros"))+" USDC")
        Body(l("Jupiter net output. Assumed chain fee: 0 SOL.","Jupiter 수수료 반영 수령량. 모의 체인 수수료 0 SOL."))
        Row(horizontalArrangement=Arrangement.SpaceBetween,modifier=Modifier.fillMaxWidth()) {
            TextButton(onClick={index--},enabled=index>0) {Text(l("Previous","이전"))}
            Text("${index+1} / ${events.length()}",color=Muted)
            TextButton(onClick={index++},enabled=index<events.length()-1) {Text(l("Next","다음"))}
        }
    }
    Act(l("Change one rule","조건 하나 바꾸기"),"act_change") {onFork()}
    Act(l("Race a local AI ghost","로컬 AI 고스트 출전"),"ghost_ai") {onAI()}
    if(!last.isNull("gapMicros")) Act(l("Share result","결과 공유"),"act_share",false,!busy) {onShare(last.getString("gapMicros"),last.getString("utc"))}
    LiquidityCase(ko)
}

@Composable private fun PriceChart(rows:List<JSONObject>,index:Int) {
    val series=listOf("valueHoldMicros" to Color(0xff8793a6),"valueBMicros" to Purple,"valueAMicros" to Blue)
    val values=series.flatMap{(key,_)->rows.mapNotNull{it.optString(key).toDoubleOrNull()}}
    if(values.isEmpty()) return
    val low=values.min(); val high=values.max()
    val playhead by androidx.compose.animation.core.animateFloatAsState(index.toFloat(),
        androidx.compose.animation.core.tween(if(LocalReducedMotion.current) 0 else 540),label="Selected observation")
    Canvas(Modifier.fillMaxWidth().height(80.dp).semantics{contentDescription="Portfolio chart. All values are available below."}) {
        val step=size.width/(maxOf(1,rows.size-1))
        fun y(v:Double)=((high-v)/(high-low).coerceAtLeast(1.0)*size.height*0.88+size.height*0.06).toFloat()
        drawLine(Border,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx())
        for((key,color) in series) for(i in 1 until rows.size) {
            val left=rows[i-1].optString(key).toDoubleOrNull() ?: continue
            val right=rows[i].optString(key).toDoubleOrNull() ?: continue
            drawLine(color, Offset(step*(i-1),y(left)),Offset(step*i,y(right)),2.dp.toPx())
        }
        drawLine(Ink.copy(alpha=.45f),Offset(step*playhead,0f),Offset(step*playhead,size.height),1.dp.toPx())
    }
}

@Composable fun AiReplay(source:JSONObject?,ready:Boolean,onSettings:()->Unit) {
    val c=LocalContext.current; val scope=rememberCoroutineScope()
    val prefs=remember {c.getSharedPreferences("ai-replay",0)}
    val id=source?.optString("id") ?: ""
    var log by remember(id) {mutableStateOf(JSONArray(prefs.getString(id,"[]")))}
    var active by remember {mutableStateOf(false)}
    var error by remember {mutableStateOf("")}
    val observations=source?.optJSONArray("observations")
    Head(tr("Local AI ghost","로컬 AI 고스트"));Tag(tr("RECORDED EXPERIMENT","기록 기반 연습"))
    Body(tr("At each step the model sees one observed market summary and its available balance. It cannot see later rounds.","각 단계에서 모델은 해당 시점의 시세 요약과 가용 잔액만 읽어요. 이후 라운드는 보지 못해요."))
    if(error.isNotBlank()) Body(error)
    if(!ready) Act(tr("Set up local model","로컬 모델 설정"),"act_download",true){onSettings()}
    if(observations!=null && ready && log.length()<observations.length()) {
        Act(if(active) tr("Thinking on this phone…","이 기기에서 추론 중…") else tr("Run next decision","다음 결정 실행"),"ghost_ai",true,!active) {
            if(!active) {
                active=true;error=""
                scope.launch {
                    try {
                        val i=log.length();val tick=observations.getJSONObject(i)
                        val prior=log.optJSONObject(i-1)
                        var cash=prior?.getLong("afterUsdc") ?: 400000000L; var sol=prior?.getLong("afterSol") ?: 4000000000L
                        val result=withContext(Dispatchers.IO) {GhostModel.decide(c,GhostModel.SOL_MINT,
                            observations.getJSONObject(0).getLong("priceMicros"),tick.getLong("priceMicros"),cash,sol,
                            Instant.parse(tick.getString("observedUtc")).toEpochMilli(),Instant.parse(tick.getString("utc")).toEpochMilli(),120000)}
                        val q=tick.optJSONObject("availableQuote")
                        val outcome=when(result.getString("action")) {
                            "BUY" -> if(q!=null && eligibleQuote(q,result.getLong("amountAtoms"),tick.getString("utc")) && cash>=q.getLong("amountInMicros")) {
                                cash-=q.getLong("amountInMicros");sol=Math.addExact(sol,q.getLong("amountOutLamports"))
                                result.put("quoteId",q.getString("quoteId")); "SIMULATED FILL"
                            } else "UNFILLED · No exact-size quote"
                            "SELL" -> "UNFILLED · No sell quote captured"
                            else -> "HOLD"
                        }
                        result.put("eventId",tick.getString("eventId")).put("outcome",outcome).put("afterUsdc",cash).put("afterSol",sol)
                        val next=JSONArray(log.toString()).put(result);prefs.edit().putString(id,next.toString()).apply();log=next
                    } catch(e:Exception) {error=e.message ?: "Could not read model"} finally {active=false}
                }
            }
        }
    }
    if(active) TextButton(onClick={GhostModel.cancel()}){Text(tr("Cancel","취소"))}
    for(i in (log.length()-1) downTo 0) {
        val d=log.getJSONObject(i);Panel {Tag(d.getString("eventId")+" · "+d.getString("origin"));Body(d.getString("action")+" · "+d.getString("outcome"),true)
            Body(d.getString("reason"));Body(fixed(d.getString("afterSol"),9)+" SOL + "+fixed(d.getString("afterUsdc"))+" USDC");Body("SHA-256 · "+d.getString("inputHash"))}
    }
}
