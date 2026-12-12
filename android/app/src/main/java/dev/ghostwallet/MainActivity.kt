package dev.ghostwallet

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.solana.mobilewalletadapter.clientlib.ActivityResultSender
import dev.ghostwallet.ai.GhostModel
import kotlinx.coroutines.*
import org.json.JSONObject
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : ComponentActivity() {
    private var incoming by mutableStateOf<Intent?>(null)
    override fun onNewIntent(intent:Intent) {super.onNewIntent(intent);setIntent(intent);incoming=intent}
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val wallet = Wallet(ActivityResultSender(this))
        enableEdgeToEdge()
        incoming=intent
        setContent { GhostApp(this, wallet,incoming) { incoming=null } }
    }
}

@Composable private fun GhostApp(c: Context,wallet: Wallet,incoming:Intent?,handled:()->Unit) {
    val prefs = remember { c.getSharedPreferences("ghost",Context.MODE_PRIVATE) }
    val db = remember { Archive(c) }
    DisposableEffect(db) { onDispose { db.close() } }
    fun pref(name: String, value: String) { prefs.edit().putString(name,value).apply() }
    var ko by remember { mutableStateOf(prefs.getBoolean("korean",false)) }
    var sharedDip by rememberSaveable { mutableStateOf<Int?>(null) }
    var reducedMotion by remember {mutableStateOf(prefs.getBoolean("reducedMotion",false))}
    var clarification by rememberSaveable {mutableStateOf(false)}
    val sentenceFocus=remember {FocusRequester()}
    fun l(en: String,korean: String) = if(ko) korean else en
    var page by rememberSaveable { mutableStateOf("home") }
    var info by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var address by remember { mutableStateOf(prefs.getString("address","").orEmpty()) }
    var endpoint by remember { mutableStateOf(prefs.getString("endpoint",DEFAULT_SERVICE) ?: DEFAULT_SERVICE) }
    var draft by remember { mutableStateOf(prefs.getString("draft","").orEmpty()) }
    var resolvedDraft by remember {mutableStateOf(prefs.getString("resolvedDraft","").orEmpty())}
    fun acceptDraft(sentence:String){resolvedDraft=sentence;pref("resolvedDraft",sentence)}
    var a by remember { mutableStateOf(prefs.getString("a","5").orEmpty()) }
    var b by remember { mutableStateOf(prefs.getString("b","10").orEmpty()) }
    var order by remember { mutableStateOf(prefs.getString("order","20").orEmpty()) }
    var sol by remember { mutableLongStateOf(prefs.getLong("sol",4_000_000_000L)) }
    var cash by remember { mutableLongStateOf(prefs.getLong("cash",400_000_000L)) }
    var snap by remember { mutableStateOf(prefs.getString("snapshot","Practice").orEmpty()) }
    var snapTime by remember { mutableStateOf(prefs.getString("snapshotTime","").orEmpty()) }
    var snapId by remember { mutableStateOf(prefs.getString("snapshotId","").orEmpty()) }
    var excluded by remember { mutableIntStateOf(prefs.getInt("excluded",0)) }
    var parent by remember { mutableStateOf(prefs.getString("parent","").orEmpty()) }
    var singleFork by remember {mutableStateOf(prefs.getBoolean("singleFork",false))}
    var baseA by remember {mutableStateOf(prefs.getString("baseA","").orEmpty())}
    var forkTape by remember {mutableStateOf(prefs.getString("forkTape",null)?.let{JSONObject(it)})}
    var publicSource by remember { mutableStateOf(prefs.getString("publicSource","").orEmpty()) }
    var mode by rememberSaveable { mutableStateOf("personal") }
    var history by remember { mutableStateOf(db.all()) }
    var selected by rememberSaveable { mutableStateOf("") }
    var pocketDip by rememberSaveable { mutableLongStateOf(50L) }
    var focusEvent by rememberSaveable { mutableStateOf("") }
    var remote by remember { mutableStateOf<JSONObject?>(null) }
    var league by remember { mutableStateOf<JSONObject?>(null) }
    var pending by remember { mutableStateOf(prefs.getString("pending",null)?.let { JSONObject(it) }) }
    val replay = remember { runCatching { recorded(c) }.getOrNull() }
    val modelStop = remember { AtomicBoolean(false) }
    var modelProgress by remember { mutableStateOf("") }
    var modelReady by remember { mutableStateOf(GhostModel.ready(c)) }
    val scope = rememberCoroutineScope()
    val signing = remember { SigningAttempt() }
    var waitingForWallet by remember { mutableStateOf(false) }
    var signRequest by remember { mutableStateOf<Job?>(null) }
    var signTimer by remember { mutableStateOf<Job?>(null) }
    fun stopSigning() {
        signing.invalidate()
        waitingForWallet=false
        signTimer?.cancel()
        signRequest?.cancel()
    }
    fun go(name: String) {
        if(waitingForWallet) stopSigning()
        info=""; page=name
    }
    fun job(task:suspend ()->Unit) {
        if(busy) return
        info=""; busy=true
        scope.launch {
            try { task() } catch(ex: CancellationException) { throw ex }
            catch(ex: Exception) { info=ex.message ?: l("Action could not finish. Try again.","완료하지 못했어요. 다시 시도해 주세요.") }
            finally { busy=false }
        }
    }
    fun saveRules() { prefs.edit().putString("a",a).putString("b",b).putString("order",order).putString("draft",draft)
        .putString("parent",parent).putString("publicSource",publicSource).putBoolean("singleFork",singleFork).putString("baseA",baseA)
        .putString("forkTape",forkTape?.toString()).apply() }
    fun basket(name: String, s:Long, u:Long,id:String="",asOf:String=nowUtc(),ex:Int=0) {
        snap=name; sol=s; cash=u; snapTime=asOf;snapId=id;excluded=ex
        prefs.edit().putString("snapshot",snap).putString("snapshotTime",snapTime).putString("snapshotId",id).putInt("excluded",ex).putLong("sol",s).putLong("cash",u).apply()
    }
    fun openMatch(id:String) { selected=id; remote=null; focusEvent=""; go("match") }
    LaunchedEffect(incoming) {
        val dipDraft = GhostSocial.importDip(incoming?.data)
        if(dipDraft != null || incoming?.action==GhostSocial.OPEN_BOOK) {
            sharedDip=dipDraft
            go("home")
            handled()
            return@LaunchedEffect
        }
        val id=incoming?.getStringExtra("ghostMatchId")
        if(id!=null && history.any{it.optString("id")==id}) {openMatch(id);focusEvent=incoming?.getStringExtra("ghostEventId").orEmpty()}
        else if(incoming?.action == PocketWidget.OPEN_MATCH) { pocketDip=50L;go("pocketReview") }
        val uri=incoming?.data
        if(uri?.scheme=="https" && uri.host==BuildConfig.LINK_HOST && uri.pathSegments.firstOrNull()=="share") {
            val paths=uri.pathSegments
            if(paths==listOf("share","recorded")) go("replay")
            else if(paths.size==3 && paths[1] in setOf("strategy","match")) {
                runCatching {
                    val base=if(BuildConfig.LINK_HOST.endsWith(".invalid")) serviceUrl(endpoint) else "https://"+BuildConfig.LINK_HOST
                    val version=if(paths[1]=="strategy"){
                        require(paths[2].matches(Regex("[0-9a-f]{64}")))
                        request(base+"/v1/strategies/"+paths[2])
                    } else {
                        require(paths[2].matches(Regex("[0-9a-f-]{36}")))
                        val m=request(base+"/v1/matches/"+paths[2]).getJSONObject("manifest")
                        require(m.getString("league")=="weekly");m
                    }
                    val rules=version.getJSONArray("rules")
                    val aa=fixed(rules.getJSONObject(0).getString("thresholdBps"),2)
                    val bb=fixed(rules.getJSONObject(1).getString("thresholdBps"),2)
                    val size=fixed(rules.getJSONObject(0).getString("orderMicros"))
                    checkRules(aa,bb,size)
                    a=aa;b=bb;order=size;draft="";acceptDraft("");singleFork=false;baseA="";forkTape=null;publicSource=version.getString("strategyHash");parent=publicSource;mode="weekly";saveRules();go("assets")
                }.onFailure{info=it.message ?: "Could not open shared strategy"}
            }
        }
        if(incoming!=null) handled()
    }
    fun archive(obj:JSONObject) {
        db.save(obj);history=db.all();openMatch(obj.getString("id"))
        if(obj.optString("kind")=="pocket") PocketWidget.refresh(c)
    }
    fun prior() = when(page) {
        "assets","settings","league","ghosts","replay","stake","pocketReview" -> "home"
        "edit" -> "assets"; "compare" -> "edit"; "sign" -> "compare"; "match" -> "ghosts"; else -> "home"
    }
    fun connect() = job { val key=wallet.connect(); address=key; pref("address",key); info=l("Wallet connected on Devnet.","Devnet 지갑을 연결했어요.") }
    fun signPocket() {
        if(busy || waitingForWallet) return
        val attempt=signing.begin() ?: return
        val dip=pocketDip
        waitingForWallet=true
        info=""
        // Release the UI even if the adapter is still waiting for an activity result.
        signTimer=scope.launch {
            delay(95_000L)
            if(signing.finish(attempt)) {
                waitingForWallet=false
                signRequest?.cancel()
                info=l("Wallet request expired. Your rules are unchanged. Tap Sign to retry.",
                    "지갑 요청이 만료됐어요. 규칙은 그대로예요. 서명을 다시 눌러 주세요.")
            }
        }
        signRequest=scope.launch {
            val signed = try {
                wallet.signPocketMatch(dip)
            } catch (ex: Exception) {
                if (signing.finish(attempt)) {
                    signTimer?.cancel()
                    waitingForWallet=false
                    info = if (ex is PocketWalletException && ex.missingWallet)
                        l("Open a Solana wallet that supports Mobile Wallet Adapter on this phone, then try again.",
                            "이 휴대폰에서 Mobile Wallet Adapter를 지원하는 Solana 지갑을 준비한 뒤 다시 눌러 주세요.")
                    else l("No verified signature received. Review your rules and try again.",
                        "검증 가능한 서명을 받지 못했어요. 규칙을 확인한 뒤 다시 시도해 주세요.")
                }
                if (ex is CancellationException) throw ex
                return@launch
            }
            ensureActive()
            if(!signing.finish(attempt)) return@launch
            signTimer?.cancel()
            waitingForWallet=false
            try { archive(signed) } catch (_: Exception) {
                info=l("Could not open the saved match. Check My ghosts before trying again.",
                    "경기를 열지 못했어요. 다시 시도하기 전에 내 고스트를 확인해 주세요.")
            }
        }
    }
    fun prepare() = job {
        require(address.isNotEmpty())
        val (aa,bb,amt)=checkRules(a,b,order)
        require(amt in listOf(10000000L,20000000L,40000000L)) { l("Live order sizes are 10, 20 or 40 USDC.","라이브 주문은 10, 20, 40 USDC를 지원해요.") }
        val body=JSONObject().put("wallet",address).put("thresholdABps",aa).put("thresholdBBps",bb).put("orderMicros",amt.toString()).put("mode",mode)
        if(snapId.isNotEmpty() && mode!="weekly") body.put("sourceSnapshotId",snapId)
        if(publicSource.isNotEmpty()) body.put("sourceStrategyVersion",publicSource)
        val challenge=request(serviceUrl(endpoint)+"/v1/challenges",body)
        validateChallenge(challenge,address,aa,bb,amt,mode,snapId,sol,cash)
        pending=challenge; pref("pending",challenge.toString()); go("sign")
    }
    fun enroll() = job {
        val challenge=requireNotNull(pending); val (aa,bb,amt)=checkRules(a,b,order)
        validateChallenge(challenge,address,aa,bb,amt,mode,snapId,sol,cash)
        val message=challenge.getString("message"); val manifest=challenge.getJSONObject("manifest")
        val matchId=manifest.getString("matchId"); val cached=challenge.optString("signed")
        val sig=if(cached.isNotBlank()) cached else wallet.sign(address,message).also { challenge.put("signed",it); pref("pending",challenge.toString()) }
        val receipt=runCatching { request(serviceUrl(endpoint)+"/v1/enrollments",JSONObject().put("id",challenge.getString("id")).put("signature",sig)) }.getOrElse { failure ->
            runCatching {request(serviceUrl(endpoint)+"/v1/enrollments/"+challenge.getString("id"),recoverySignature=sig)}.getOrElse{throw failure}
        }
        check(receipt.getBoolean("verified") && receipt.getString("signer")==address && receipt.getString("matchId")==matchId && receipt.getString("commitment")==sha(canonical(manifest)))
        val match=JSONObject().put("id",matchId).put("kind","signed").put("created",System.currentTimeMillis())
            .put("manifest",manifest).put("receipt",receipt).put("address",address).put("server",endpoint)
            .put("version",manifest.getString("strategyHash")).put("thresholdA",aa).put("thresholdB",bb).put("orderMicros",amt.toString())
        prefs.edit().remove("pending").apply(); pending=null; archive(match); MatchAlerts.watch(c,serviceUrl(endpoint),matchId)
    }
    val importer=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if(uri!=null) job {
            modelStop.set(false)
            withContext(Dispatchers.IO) {
                c.contentResolver.openInputStream(uri)?.use { input ->
                    GhostModel.importModel(c,input,{n,t -> scope.launch {modelProgress="${n*100/t}%"}},modelStop)
                } ?: error("File unavailable")
            }
            modelReady=GhostModel.ready(c); modelProgress=""
        }
    }
    BackHandler(page!="home") { if(page=="edit") saveRules(); go(prior()) }
    CompositionLocalProvider(LocalKorean provides ko,LocalReducedMotion provides reducedMotion) {
        MaterialTheme(colorScheme=lightColorScheme(primary=Blue,onPrimary=Color.White,background=Paper,surface=Color.White)) {
            Column(Modifier.fillMaxSize().background(Paper).systemBarsPadding().imePadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal=16.dp).heightIn(min=56.dp),verticalAlignment=Alignment.CenterVertically) {
                    if(page !in listOf("home","league","ghosts")) {
                        TextButton(onClick={go(prior())}) { Text("‹  "+l("Back","뒤로"),color=Blue,fontWeight=FontWeight.Bold) }
                    } else {
                        Art("ghost_rule",Modifier.size(34.dp))
                        Spacer(Modifier.width(5.dp))
                    }
                    Text("GHOST WALLET",Modifier.weight(1f),fontSize=14.sp,lineHeight=18.sp,
                        letterSpacing=0.7.sp,fontWeight=FontWeight.Black,color=Ink)
                    if(page!="settings") TextButton(onClick={go("settings")}) {
                        Art("util_settings",Modifier.size(23.dp));Text(l("Settings","설정"),color=Muted,fontSize=13.sp)
                    }
                }
                key(page) {
                    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(start=20.dp,end=20.dp,top=9.dp,bottom=20.dp),
                        verticalArrangement=Arrangement.spacedBy(12.dp)) {
                        if(info.isNotEmpty()) Panel { Body(info,true) }
                        if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                        when(page) {
                            "home" -> {
                                GhostHome(ko, history, onMatch = { pocketDip=50L; go("pocketReview") },
                                    onOpenMatch = ::openMatch, sharedDip = sharedDip, onDipHandled = { sharedDip=null })
                                history.firstOrNull()?.takeUnless { it.optString("kind")=="pocket" && it.optString("phase")!="ended" }?.let { last ->
                                    val signed = last.optString("kind")=="pocket"
                                    val done = last.optString("phase")=="ended"
                                    Column(Modifier.fillMaxWidth().background(Tinted,RoundedCornerShape(20.dp))) {
                                        ExploreItem(if(done) "act_turning" else "act_open",
                                            if(signed && !done) l("Resume your match","진행 중인 경기 이어보기") else l("Open match","경기 열기"),
                                            if(signed) widgetText(last,ko).second else matchTitle(last,ko),Color.White){
                                            openMatch(last.getString("id"))
                                        }
                                    }
                                }
                                Tag(l("EXPLORE","둘러보기"))
                                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Color.White)) {
                                    ExploreItem("act_replay",l("Explore a recorded match","기록된 경기 보기"),
                                        l("Replay real prices offline","저장된 실제 시세로 재생"),Tinted) {go("replay")}
                                    HorizontalDivider(Modifier.padding(start=72.dp,end=16.dp),color=Border)
                                    ExploreItem("ghost_ai",l("Strategy lab","전략 실험실"),
                                        if(modelReady) l("Write a rule with on-device AI","기기에서 AI로 전략 작성")
                                        else l("Set a rule or add an offline model","규칙을 만들거나 오프라인 AI 추가"),Color(0xfff0eaff)) {
                                        parent="";publicSource="";singleFork=false;forkTape=null;baseA="";saveRules()
                                        go("assets")
                                    }
                                    HorizontalDivider(Modifier.padding(start=72.dp,end=16.dp),color=Border)
                                    ExploreItem("act_stake",l("Staking practice","스테이킹 연습"),
                                        l("Compare staking with holding SOL","스테이킹과 SOL 보유 비교"),Color(0xffe6f8f4)) {go("stake")}
                                }
                            }
                            "pocketReview" -> {
                                PocketReview(pocketDip, busy || waitingForWallet, {pocketDip=it}, {signPocket()})
                                if (waitingForWallet) {
                                    LinearProgressIndicator(Modifier.fillMaxWidth())
                                    Body(l("Waiting for your wallet. No funds move.","지갑 응답을 기다리고 있어요. 실제 자산은 이동하지 않아요."))
                                    TextButton(onClick={stopSigning();info=l("Cancelled. Your rules are unchanged.","요청을 취소했어요. 규칙은 유지됩니다.")}) {
                                        Text(l("Cancel request","요청 취소"))
                                    }
                                }
                            }
                            "stake" -> StakePractice(ko)
                            "assets" -> {
                                Head(l("Choose your basket","시작 자산 선택")); Body(l("Both ghosts start with the same quantities.","두 고스트는 같은 수량으로 시작해요."))
                                Panel { Tag(l("PRACTICE ASSETS","연습 자산"));Body("4 SOL  +  400 USDC",true); Body(l("Simulated starting balances. No funds move.","모의 시작 잔액이에요. 실제 자산은 이동하지 않아요.")) }
                                Act(l("Use practice assets","연습 자산 쓰기"),"act_practice",true,!busy) { basket("Practice",4_000_000_000,400_000_000);go("edit") }
                                Act(if(address.isBlank()) l("Connect wallet","지갑 연결") else l("Connected · switch wallet","연결됨 · 지갑 선택"),"act_connect",false,!busy) { connect() }
                                if(address.isNotBlank() && endpoint.isNotBlank()) {
                                    Body(l("Send the selected public address to your judge service for a read-only Mainnet SOL, wrapped SOL and USDC snapshot. Weekly matches use common practice assets.","선택한 공개 주소를 심사 서버로 보내 메인넷 SOL·wSOL·USDC 수량을 조회해요. 공개 주간 경기는 공통 연습 자산을 사용해요."))
                                    Act(l("Read my wallet balances","내 지갑 잔액 조회"),"act_evidence",false,!busy) { job {
                                        val s=request(serviceUrl(endpoint)+"/v1/snapshots",JSONObject().put("network","solana-mainnet").put("wallet",address))
                                        basket("Wallet",s.getString("solLamports").toLong(),s.getString("usdcMicros").toLong(),s.getString("id"),Instant.ofEpochMilli(s.getLong("asOf")).toString(),s.getInt("excludedCount"));go("edit")
                                    } }
                                }
                            }
                            "edit" -> {
                                var sourceNumbers by remember(draft) { mutableStateOf<Pair<String,String>?>(null) }
                                Head(l("Write your rule","내 규칙 작성")); Tag(if(snap=="Wallet") l("PRIVATE SNAPSHOT","비공개 스냅숏") else l("PRACTICE BASKET","연습 바구니"))
                                Body("${fixed(sol.toString(),9)} SOL + ${fixed(cash.toString())} USDC")
                                if(snap=="Wallet") Body("$snapTime · "+l("Excluded mints","제외 mint")+" · $excluded")
                                Input(l("Your strategy","나의 전략"),draft,{draft=it;pref("draft",it);clarification=false},false,modifier=Modifier.focusRequester(sentenceFocus))
                                if(clarification) Act(l("Clarify my sentence","기준 명확히 하기"),"act_clarify") {sentenceFocus.requestFocus()}
                                TextButton(onClick={draft=l("If SOL falls 5% from the opening price, buy 20 USDC","SOL이 시작가에서 5% 빠지면 20 USDC만큼 매수해줘");pref("draft",draft)}) {Text(l("Use an example","예문 사용"))}
                                if(modelReady && !singleFork) Act(l("Interpret on device","기기에서 전략 읽기"),"act_interpret",false,!busy && draft.isNotBlank()) {job {
                                    val sentence=draft
                                    val result=withContext(Dispatchers.IO) {GhostModel.interpret(c,sentence)}
                                    if(draft!=sentence) {info=l("Your sentence changed. Interpret it again.","문장이 바뀌었어요. 다시 읽어 주세요.");return@job}
                                    clarification=result.optString("status")=="clarify"
                                    sourceNumbers=null
                                    if(result.optString("status")=="review") {
                                        a=result.getString("dropPercent");order=result.getString("amountUsdc");saveRules()
                                        acceptDraft(draft)
                                        info=l("Local model returned a draft. Check the amount and direction below.","로컬 모델이 초안을 만들었어요. 아래에서 금액과 방향을 확인해 주세요.")
                                    } else if(result.optString("field")=="source_numbers") {
                                        acceptDraft("")
                                        sourceNumbers=result.getString("sourcePercent") to result.getString("sourceAmountUsdc")
                                        info=l("The model read different numbers. Confirm the values written in your sentence.","모델이 숫자를 다르게 읽었어요. 입력한 문장의 값을 확인해 주세요.")
                                    } else {acceptDraft("");info=result.optString("question",result.optString("reason",l("Clarify your opening price and exact USDC amount.","시작가와 정확한 USDC 금액을 지정해 주세요.")))}
                                } } else if(!modelReady) Act(l("Set up local model","로컬 모델 설정"),"act_download") {go("settings")}
                                if(draft!=resolvedDraft && !singleFork) sourceNumbers?.let { (drop,spend) ->
                                    Act(l("Use my $drop% drop and $spend USDC buy","내 문장의 ${drop}% 하락 · ${spend} USDC 매수 적용"),"act_edit",false,!busy) {
                                        a=drop;order=spend;saveRules();acceptDraft(draft);sourceNumbers=null
                                        info=l("Your values are in the editor below.","확인한 값을 아래 편집기에 적용했어요.")
                                    }
                                }
                                if(modelReady && busy) TextButton(onClick={GhostModel.cancel()}) {Text(l("Cancel inference","추론 취소"))}
                                Tag(l("MANUAL RULE EDITOR","수동 규칙 편집"));Body(l("One SOL buy per ghost, measured from the opening price.","시작가에서 하락하면 고스트마다 SOL을 한 번 매수해요."))
                                if(singleFork) {
                                    Body(l("Rematch · only A changes","재대결 · A만 변경")+" · "+(if(baseA=="open") l("opening buy","개장 매수") else "−$baseA%")+" → −$a%",true)
                                    Body(l("Parent","부모")+" · "+parent.take(14)+"   "+l("Same market interval","동일 시장 구간")+" · "+forkTape?.optString("startUtc").orEmpty())
                                }
                                Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                                    Box(Modifier.weight(1f)) {Input(l("A drop (%)","A 하락 (%)"),a,{a=it;pref("a",it)})}
                                    Box(Modifier.weight(1f)) {Input(l("B drop (%)","B 하락 (%)"),b,{b=it;pref("b",it)},enabled=!singleFork)}
                                }
                                Input(l("Each order (USDC)","각 주문 (USDC)"),order,{order=it;pref("order",it)},enabled=!singleFork)
                                if(draft.isNotBlank() && draft!=resolvedDraft) Act(l("Use these manual fields","이 수동 규칙 사용"),"act_edit",false,!busy){job {checkRules(a,b,order);acceptDraft(draft)}}
                                Act(l("Compare ghosts","전략 비교"),"act_compare",true,!busy && (draft.isBlank() || draft==resolvedDraft)) {job {checkRules(a,b,order);saveRules();go("compare")}}
                            }
                            "compare" -> {
                                Head(l("Only the entry threshold changes.","매수 기준만 달라요."));RuleCards(a,b)
                                Panel {Body(l("Each buys $order USDC of SOL once.","각각 $order USDC만큼 SOL을 한 번 매수해요."),true)
                                    Row(verticalAlignment=Alignment.CenterVertically) {Art("ghost_hold",Modifier.size(46.dp));Body(l("Hold baseline","관망 기준선"),true)}
                                    Body(l("Hold keeps the opening basket. Each ghost gets the same market observations and exact-size quote policy.","관망은 초기 수량을 유지해요. 모든 고스트에 같은 시세와 수량별 견적 정책이 적용돼요.")) }
                                Act(l("Start private replay","개인 재생 시작"),"act_rematch",true,!busy && (forkTape!=null || replay!=null)) {job {
                                    val (aa,bb,amt)=checkRules(a,b,order)
                                    require(!singleFork || baseA=="open" || atomic(baseA,2)!=aa) {l("Change A's threshold for this rematch.","재대결의 A 기준을 변경해 주세요.")}
                                    archive(practice(requireNotNull(forkTape ?: replay),aa,bb,amt,sol,cash,parent,snapTime)
                                        .put("snapshotId",snapId).put("snapshotKind",snap).put("excluded",excluded))
                                }}
                                Tag(l("VERIFIED LIVE MATCH","검증 라이브 경기"))
                                Body(l("Sign a fee-free Devnet message. Personal matches use the selected quantities. Weekly matches use 4 SOL + 400 USDC. Market prices come from Mainnet.","Devnet 메시지 서명은 무료예요. 개인 경기는 선택한 수량, 공개 주간 경기는 4 SOL + 400 USDC로 시작하며 메인넷 시세를 사용해요."))
                                val liveSize=runCatching{atomic(order,6)}.getOrNull() in listOf(10000000L,20000000L,40000000L)
                                val liveBasket=mode=="weekly" || snapId.isNotEmpty() || (sol==4_000_000_000L && cash==400_000_000L)
                                Body(l("Live order sizes: 10, 20 or 40 USDC per ghost.","라이브 주문은 고스트마다 10, 20, 40 USDC를 지원해요."),true)
                                if(!liveBasket) Act(l("Choose a verified live snapshot","라이브용 시작 자산 선택"),"act_practice") {go("assets")}
                                if(!liveSize) {
                                    Body(l("Your $order USDC rule can run in private replay. To enter live, choose a supported amount in the editor.","$order USDC 규칙은 개인 재생에서 실행할 수 있어요. 라이브 경기에는 지원 수량을 직접 선택해 주세요."))
                                    Act(l("Edit order size","주문 금액 편집"),"act_edit") {singleFork=false;saveRules();go("edit")}
                                }
                                for((id,title) in listOf("personal" to l("Personal · 7 days","개인 · 7일"),"judge" to l("Judge · 10 minutes","심사 · 10분"),"weekly" to l("Weekly league · 7 days","공개 리그 · 7일"))) {
                                    Row(verticalAlignment=Alignment.CenterVertically) { RadioButton(mode==id,{mode=id}); Text(title,Modifier.clickable {mode=id}) }
                                }
                                if(endpoint.isNotBlank()) {
                                    Act(if(address.isEmpty()) l("Connect wallet","지갑 연결") else l("Review enrollment","참가 서명 검토"),"act_sign",false,!busy && liveSize && liveBasket) {if(address.isEmpty()) connect() else prepare()}
                                } else {
                                    Body(l("Server-verified entries need a league service. Start a private wallet match here on your phone.","서버 검증 경기에 참가하려면 리그 서버가 필요해요. 개인 서명 경기는 이 휴대폰에서 시작할 수 있어요."))
                                    Act(l("Start a wallet match","지갑으로 첫 경기 시작"),"act_sign") {pocketDip=runCatching {atomic(b,2)}.getOrDefault(50L);go("pocketReview")}
                                }
                            }
                            "sign" -> {
                                Head(l("Sign and start","서명하고 시작"));val p=pending
                                if(p!=null) {
                                    val manifest=p.getJSONObject("manifest")
                                    Panel {Tag("DEVNET");Body(p.getString("message").substringBeforeLast('\n'))
                                        Body(l("Starts","시작")+" · "+Instant.ofEpochMilli(manifest.getLong("start")))
                                        Body(l("Ends","종료")+" · "+Instant.ofEpochMilli(manifest.getLong("end")))
                                        Body("SHA-256 · "+manifest.getString("strategyHash"));Body(l("A verified enrollment links your signer to the server record.","서버의 검증 기록에 서명자 주소가 연결돼요.")) }
                                    Act(l("Sign and start","서명하고 시작"),"act_sign",true,!busy) {enroll()}
                                    Act(l("Request a fresh challenge","새 서명 요청"),"act_retry",false,!busy) {prepare()}
                                } else Act(l("Return to comparison","전략 비교로 돌아가기"),"act_compare") {go("compare")}
                            }
                            "replay","match" -> {
                                val item=if(page=="replay") replay else history.find {it.optString("id")==selected}
                                if(item==null) {Head(l("Match unavailable","경기를 열 수 없어요"));Body(l("Return home and select a saved match.","홈에서 저장된 경기를 선택해 주세요."))}
                                else if(item.optString("kind")=="pocket") {
                                    PocketResult(item,
                                        onSave={ updated -> db.save(updated);history=db.all();PocketWidget.refresh(c) },
                                        onRematch={ dip -> pocketDip=dip;go("pocketReview") },
                                        onRecorded={go("replay")},
                                        onShare={gap,utc -> job {shareResultCard(c,gap,utc,ko,true,true)}})
                                } else if(item.optString("kind")=="signed") {
                                    val manifest=item.getJSONObject("manifest")
                                    Head(l("Your live match","내 라이브 경기"));Tag(l("VERIFIED MESSAGE · DEVNET","메시지 서명 검증 · DEVNET"))
                                    Panel {Body(matchTitle(item,ko),true);Body("UTC · "+Instant.ofEpochMilli(manifest.getLong("start"))+" → "+Instant.ofEpochMilli(manifest.getLong("end")))
                                        Body(l("Status","상태")+" · "+(remote?.optString("status") ?: l("Refresh from server","서버에서 새로고침"))) }
                                    Act(l("Refresh rounds","라운드 새로고침"),"act_retry",true,!busy) {job {remote=request(serviceUrl(item.getString("server"))+"/v1/matches/"+item.getString("id"))}}
                                    val state=remote?.optJSONObject("state")
                                    val rounds=state?.optJSONArray("rounds")
                                    if(state!=null && rounds!=null && rounds.length()>0) Panel {
                                        Tag(l("LATEST MARK","최근 평가"));val latest=rounds.getJSONObject(rounds.length()-1)
                                        Stats("A",latest.optString("valueAMicros"));Stats("B",latest.optString("valueBMicros"));Stats(l("Hold","관망"),latest.optString("valueHoldMicros"))
                                        for(key in listOf("a","b")) state.optJSONObject(key)?.let{g ->
                                            Body(key.uppercase()+" · MDD "+fixed(g.optString("maxDrawdownPpm","0"),4)+"% · "+l("unfilled ","미체결 ")+g.optString("misses","0"))
                                        }
                                        TextButton(onClick={c.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://www.geckoterminal.com")))}){Text("On-chain data provided by GeckoTerminal")}
                                    }
                                    LaunchedEffect(selected,focusEvent) { if(focusEvent.isNotBlank()) runCatching{request(serviceUrl(item.getString("server"))+"/v1/matches/"+selected)}.onSuccess{remote=it}.onFailure{info=it.message.orEmpty()} }
                                    rounds?.let {val indices=(0 until it.length()).filter {i -> i>=it.length()-8 || it.getJSONObject(i).optString("eventId")==focusEvent}.reversed()
                                    for(i in indices) {
                                        val row=it.getJSONObject(i);Panel {Tag(row.optString("utc"));for(k in 0..1) {val d=row.getJSONArray("decisions").getJSONObject(k);Body("${if(k==0) "A" else "B"} · ${d.optString("action")} · ${d.optString("reason")}")}; Stats("A − B",row.optString("gapMicros"))}
                                    } }
                                    LiveAi(c,item,modelReady,remote,{go("settings")})
                                    Body(l("Optional Devnet Memo publishes the commitment and your signer address. Your wallet pays a Devnet network fee.","선택적 Devnet Memo는 약정 해시와 서명자 주소를 공개하며, 지갑이 Devnet 수수료를 지불해요."))
                                    val proof=item.optString("proof")
                                    if(proof.isBlank()) Act(l("Record Devnet Memo","Devnet Memo 기록"),"act_memo",false,!busy) {job {
                                        val sig=wallet.submitMemo(item.getString("address"),item.getJSONObject("receipt").getString("commitment"));item.put("proof",sig);db.save(item);history=db.all();info=l("Submitted. Check confirmation.","전송했어요. 확인 상태를 조회해 주세요.")
                                    }} else {
                                        Act(l("Check Memo confirmation","Memo 확인 상태 조회"),"act_verify",false,!busy) {job {val state=memoStatus(proof);item.put("proofState",state);db.save(item);history=db.all();info=state}}
                                        if(item.optString("proofState") in setOf("confirmed","finalized")) TextButton(onClick={ c.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://explorer.solana.com/tx/$proof?cluster=devnet"))) }) {Text(l("Open Devnet Explorer","Devnet Explorer 열기"))}
                                    }
                                } else ReplayScreen(item, ko, busy, modelReady, onFork={job {
                                    val tape=originalTape(item,replay);val (originalSol,originalCash)=originalBasket(item)
                                    basket(item.optString("snapshotKind",if(item.has("openingBasket")) "Practice" else "Copied"),originalSol,originalCash,
                                        item.optString("snapshotId",""),item.optString("snapshotUtc",tape.getString("startUtc")),item.optInt("excluded",0))
                                    parent=item.optString("version",item.optString("id"));publicSource="";draft="";acceptDraft("");singleFork=true;forkTape=tape
                                    baseA=if(item.has("thresholdA")) fixed(item.getLong("thresholdA").toString(),2) else "open"
                                    b=if(item.has("thresholdB")) fixed(item.getLong("thresholdB").toString(),2) else "5"
                                    a=listOf("7","6","8").first{it!=baseA && it!=b}
                                    order=fixed(item.optString("orderMicros","20000000"));saveRules();go("edit")}
                                },onAI={go("ai")},onShare={gap,utc -> job {shareResultCard(c,gap,utc,ko,true)}})
                                if(page=="replay" && endpoint.startsWith("https://")) Act(l("Copy public link","공개 링크 복사"),"act_copy") {copyPublicLink(c,serviceUrl(endpoint)+"/share/recorded");info=l("Public replay link copied.","공개 경기 링크를 복사했어요.")}
                            }
                            "ai" -> AiReplay(replay,modelReady,onSettings={go("settings")})
                            "ghosts" -> {
                                Head(l("My ghosts","내 고스트"))
                                if(history.isEmpty()) Body(l("Your first match will appear here.","첫 경기를 시작하면 여기에 표시돼요."))
                                history.forEach {m -> Panel {Tag(when(m.optString("kind")) {
                                    "pocket" -> l("WALLET SIGNED · PRIVATE","지갑 서명 · 개인 경기")
                                    "signed" -> "DEVNET"
                                    else -> l("PRIVATE REPLAY","개인 재생")
                                });Body(matchTitle(m,ko),true)
                                    if(m.optString("kind")=="pocket") Body(widgetText(m,ko).second)
                                    Body(localRaceTime(m.getLong("created"),ko));Act(l("Open match","경기 열기"),"act_evidence"){openMatch(m.getString("id"))} } }
                                Act(l("Create a ghost","고스트 만들기"),"act_create",history.isEmpty()) { parent="";publicSource="";singleFork=false;forkTape=null;baseA="";saveRules();go("assets") }
                            }
                            "league" -> if(endpoint.isBlank()) {
                                PrivateScorecard(history,ko,::openMatch,{ dip -> pocketDip=dip;go("pocketReview") },{go("replay")})
                            } else {
                                Head(l("Weekly league","주간 리그"));Body(l("All entrants use 4 SOL and 400 USDC, common UTC rounds and the same quote policy.","모든 참가자는 4 SOL과 400 USDC, 같은 UTC 라운드와 견적 정책을 사용해요."))
                                if(endpoint.isNotBlank()) Act(l("Load standings","순위 조회"),"act_retry",true,!busy) {job { league=request(serviceUrl(endpoint)+"/v1/league") }}
                                else Panel {
                                    Body(l("The weekly league opens when a league service is connected.","리그 서버가 연결되면 주간 리그가 열려요."))
                                    Act(l("Start a private wallet match","개인 서명 경기 시작"),"act_sign",true) {pocketDip=50L;go("pocketReview")}
                                }
                                league?.let {data ->
                                    Body("UTC · "+Instant.ofEpochMilli(data.getLong("start"))+" → "+Instant.ofEpochMilli(data.getLong("end")))
                                    val rows=data.getJSONArray("rows");if(rows.length()==0) Panel {Body(l("No entrants in this season yet.","아직 이번 시즌 참가자가 없어요."))}
                                    for(i in 0 until rows.length()) { val row=rows.getJSONObject(i);Panel {
                                        Body(l("Ghost ","고스트 ")+row.optString("ghost")+" · "+row.optString("valuationStatus"),true);Stats(l("Net P&L","순손익"),row.optString("pnlMicros"))
                                        Body(l("Rank","순위")+" · "+(if(row.isNull("rank")) "—" else row.optString("rank"))+"    MDD · "+fixed(row.optString("drawdownPpm","0"),4)+"%")
                                        Body(l("Unfilled","미체결")+" · "+row.optString("unfilled","0"))
                                        Act(l("Challenge with my wallet","내 지갑에서 도전"),"act_challenge") {
                                            val rules=row.getJSONArray("rules");a=fixed(rules.getJSONObject(0).getString("thresholdBps"),2);b=fixed(rules.getJSONObject(1).getString("thresholdBps"),2);order=fixed(rules.getJSONObject(0).getString("orderMicros"))
                                            publicSource=row.getString("strategyHash");parent=publicSource;draft="";acceptDraft("");singleFork=false;baseA="";forkTape=null;mode="weekly";saveRules();go("assets")
                                        }
                                        if(endpoint.startsWith("https://")) TextButton(onClick={copyPublicLink(c,serviceUrl(endpoint)+"/share/strategy/"+row.getString("strategyHash"));info=l("Strategy link copied.","전략 링크를 복사했어요.")}) {Text(l("Copy strategy link","전략 링크 복사"))}
                                    }}
                                }
                                if(endpoint.isNotBlank()) Act(l("Enter a new match","새 경기 참가"),"act_challenge"){mode="weekly";parent="";publicSource="";singleFork=false;baseA="";forkTape=null;saveRules();go("assets")}
                                Act(l("Staking practice","스테이킹 연습"),"act_stake"){go("stake")}
                            }
                            "settings" -> {
                                Head(l("Settings","설정"))
                                Panel {Tag(l("LANGUAGE","언어"));TextButton(onClick={ko=!ko;prefs.edit().putBoolean("korean",ko).apply();PocketWidget.refresh(c)}) {Text(if(ko) "English" else "한국어")}}
                                Row(verticalAlignment=Alignment.CenterVertically) {Text(l("Reduce motion","동작 줄이기"),Modifier.weight(1f));Switch(reducedMotion,{reducedMotion=it;prefs.edit().putBoolean("reducedMotion",it).apply()})}
                                Panel {Tag(l("ON-DEVICE MODEL","온디바이스 모델"));Body("Qwen3-0.6B · Q4_K_M",true)
                                    Body(if(modelReady) l("Installed · works offline","설치 완료 · 오프라인 사용 가능") else l("396.7 MB · download once or import a verified GGUF.","396.7 MB · 한 번 다운로드하거나 검증된 GGUF를 가져오세요."))
                                    if(modelProgress.isNotBlank()) Body(modelProgress)
                                    if(!modelReady) {
                                        Act(l("Download model","모델 받기"),"act_download",true,!busy){job {
                                            modelStop.set(false)
                                            withContext(Dispatchers.IO){GhostModel.download(c,{n,t -> scope.launch {modelProgress="${n*100/t}%"}},modelStop)}
                                            modelReady=GhostModel.ready(c); modelProgress=""
                                        }}
                                        Act(l("Import model file","모델 파일 가져오기"),"act_import",false,!busy){importer.launch(arrayOf("*/*"))}
                                    }
                                    if(busy) TextButton(onClick={modelStop.set(true);GhostModel.cancel()}) {Text(l("Cancel","취소"))}
                                }
                                Input(l("League service URL (optional)","리그 서버 주소 (선택)"),endpoint,{endpoint=it})
                                Act(l("Test and save connection","연결 확인 후 저장"),"act_verify",false,!busy && endpoint.isNotBlank()){job {val url=serviceUrl(endpoint);check(request("$url/v1/health").getBoolean("ok"));pref("endpoint",url);endpoint=url;info=l("Connected.","연결됐어요.")}}
                                if(address.isNotBlank()) Act(l("Disconnect wallet","지갑 연결 해제"),"act_connect",false,!busy){job {wallet.disconnect();address="";pref("address","");basket("Practice",4_000_000_000,400_000_000)}}
                                MatchInbox(ko) {id,event -> if(history.any{it.optString("id")==id}) {openMatch(id);focusEvent=event}}
                            }
                        }
                    }
                }
                if(page in listOf("home","league","ghosts")) Row(Modifier.fillMaxWidth().background(Color.White),horizontalArrangement=Arrangement.SpaceEvenly) {
                    for((id,title) in listOf("home" to l("Home","홈"),"league" to (if(endpoint.isBlank()) l("Scorecard","전적") else l("League","리그")),"ghosts" to l("My ghosts","내 고스트")))
                        BottomDestination(id,title,page==id,Modifier.weight(1f).heightIn(min=52.dp)) {go(id)}
                }
            }
        }
    }
}

private fun matchTitle(m: JSONObject,ko:Boolean):String = if(m.optString("kind")=="pocket") {
    val dip=fixed(m.getString("thresholdB"),2)
    if(ko) "바로 매수 vs ${dip}% 하락 기다리기" else "Buy now vs wait for a ${dip}% dip"
} else if(m.has("thresholdA"))
    "−${fixed(m.getString("thresholdA"),2)}%  /  −${fixed(m.getString("thresholdB"),2)}%" else if(ko) "기록된 경기" else "Recorded match"

private fun copyPublicLink(c:Context,url:String) {
    val clipboard=c.getSystemService(android.content.ClipboardManager::class.java)
    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Ghost Wallet",url))
}

internal fun canonical(v: Any?):String = when(v) {
    null, JSONObject.NULL -> "null"
    is JSONObject -> v.keys().asSequence().toList().sorted().joinToString(",","{","}") { JSONObject.quote(it)+":"+canonical(v.get(it)) }
    is org.json.JSONArray -> (0 until v.length()).joinToString(",","[","]") {canonical(v.get(it))}
    is String -> JSONObject.quote(v).replace("\\/","/")
    else -> v.toString()
}
private fun validateChallenge(c:JSONObject,address:String,a:Long,b:Long,amt:Long,mode:String,snapshotId:String,sol:Long,cash:Long) {
    val manifest=c.getJSONObject("manifest");val message=c.getString("message"); val payload=JSONObject(message.lineSequence().last())
    require(message.startsWith("GHOST WALLET • Simulation enrollment\n") && payload.getString("wallet")==address)
    require(payload.getString("manifestHash")==sha(canonical(manifest)) && payload.getString("network")=="solana-devnet")
    require(manifest.getString("league")==mode && manifest.getString("network")=="solana-devnet" && manifest.getString("marketNetwork")=="solana-mainnet")
    require(payload.getString("matchId")==manifest.getString("matchId") && payload.getString("strategyHash")==manifest.getString("strategyHash"))
    val basket=manifest.getJSONObject("basket")
    require(payload.getString("snapshotHash")==sha(canonical(basket)) && manifest.getString("snapshotHash")==payload.getString("snapshotHash"))
    if(snapshotId.isNotBlank() && mode!="weekly") {
        require(basket.getString("kind")=="wallet-simulation-copy" && basket.getString("id")==snapshotId && basket.getString("cash")==cash.toString() && basket.getString("sol")==sol.toString())
    } else require(basket.getString("kind")=="simulation-practice-basket" && basket.getString("cash")=="400000000" && basket.getString("sol")=="4000000000")
    val rules=manifest.getJSONArray("rules")
    listOf(a,b).forEachIndexed { i,bps -> val rule=rules.getJSONObject(i)
        require(rule.getLong("thresholdBps")==bps && rule.getString("orderMicros")==amt.toString() && rule.getString("direction")=="BUY") }
}
