package dev.ghostwallet

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import org.json.JSONObject

val Ink = Color(0xff101d37)
val Muted = Color(0xff475569)
val Blue = Color(0xff1d55d8)
val Purple = Color(0xff693bc0)
val Paper = Color(0xfff4f6fc)
val Tinted = Color(0xffeaf0ff)
val Border = Color(0xffdce2ec)
val LocalKorean = compositionLocalOf { false }
val LocalReducedMotion = compositionLocalOf { false }
private val illustrations=mapOf(
    "ghost_hero" to R.drawable.ghost_hero,
    "ghost_hold" to R.drawable.ghost_hold,
    "ghost_rule" to R.drawable.ghost_rule,
    "ghost_ai" to R.drawable.ghost_ai,
    "act_create" to R.drawable.act_create,
    "act_replay" to R.drawable.act_replay,
    "act_connect" to R.drawable.act_connect,
    "act_practice" to R.drawable.act_practice,
    "act_interpret" to R.drawable.act_interpret,
    "act_edit" to R.drawable.act_edit,
    "act_clarify" to R.drawable.act_clarify,
    "act_compare" to R.drawable.act_compare,
    "act_sign" to R.drawable.act_sign,
    "act_turning" to R.drawable.act_turning,
    "act_change" to R.drawable.act_change,
    "act_rematch" to R.drawable.act_rematch,
    "act_challenge" to R.drawable.act_challenge,
    "act_evidence" to R.drawable.act_evidence,
    "act_verify" to R.drawable.act_verify,
    "act_share" to R.drawable.act_share,
    "act_copy" to R.drawable.act_copy,
    "act_download" to R.drawable.act_download,
    "act_retry" to R.drawable.act_retry,
    "act_stake" to R.drawable.act_stake,
    "act_buy" to R.drawable.act_buy,
    "act_sell" to R.drawable.act_sell,
    "act_hold" to R.drawable.act_hold,
    "nav_home" to R.drawable.nav_home,
    "nav_league" to R.drawable.nav_league,
    "nav_ghosts" to R.drawable.nav_ghosts,
    "util_back" to R.drawable.util_back,
    "util_close" to R.drawable.util_close,
    "util_settings" to R.drawable.util_settings,
    "util_more" to R.drawable.util_more,
    "act_alerts" to R.drawable.act_alerts,
    "act_import" to R.drawable.act_import,
    "act_memo" to R.drawable.act_memo,
    "act_open" to R.drawable.act_open,
)
@Composable fun tr(en: String, ko: String) = if(LocalKorean.current) ko else en
@Composable fun Art(id: String, modifier: Modifier = Modifier) {
    illustrations[id]?.let { Image(painterResource(it), null, modifier, contentScale = ContentScale.Fit) }
}
@Composable fun Head(text: String) {
    Text(text, fontSize = 29.sp, lineHeight = 35.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.9).sp, color = Ink)
}
@Composable fun Body(text: String, bold: Boolean = false) {
    Text(text, color=if(bold) Ink else Muted, fontSize = 15.sp, lineHeight = 21.sp, fontWeight = if(bold) FontWeight.SemiBold else FontWeight.Normal)
}
@Composable fun Tag(text: String) {
    Text(text, fontSize=12.sp, lineHeight=17.sp, letterSpacing=0.5.sp, fontWeight=FontWeight.Bold, color=Blue)
}
@Composable fun Panel(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color.White)
        .border(1.dp, Border, RoundedCornerShape(20.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp), content=content)
}
@Composable fun Act(text: String, action: String, primary: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val haptic = LocalHapticFeedback.current
    val pressed by src.collectIsPressedAsState()
    val scale by animateFloatAsState(if(pressed && !LocalReducedMotion.current) 0.98f else 1f, tween(if(LocalReducedMotion.current) 0 else if(pressed) 95 else 160), label="Press")
    Button(onClick={ if (primary) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onClick() }, enabled=enabled, interactionSource=src,modifier=Modifier.fillMaxWidth().heightIn(min=54.dp).scale(scale),
        colors=ButtonDefaults.buttonColors(containerColor=if(primary) Blue else Color.White,contentColor=if(primary) Color.White else Ink),
        border=if(primary) null else BorderStroke(1.dp,Border), shape=RoundedCornerShape(16.dp),
        contentPadding=PaddingValues(start=18.dp,end=12.dp,top=7.dp,bottom=7.dp)) {
        Text(text,Modifier.weight(1f),fontWeight=FontWeight.Bold,fontSize=16.sp,lineHeight=21.sp)
        Art(action, Modifier.size(36.dp))
    }
}
@Composable fun RuleCards(a: String,b: String) {
    Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        for((name,value) in listOf("A" to a,"B" to b)) {
            Column(Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).background(if(name=="A") Tinted else Color(0xfff0eafb)).padding(14.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically) {Art("ghost_rule",Modifier.size(30.dp));Body(tr("Ghost $name","고스트 $name"),true)}
                Text("−$value%",fontSize=27.sp,fontWeight=FontWeight.Bold,color=if(name=="A") Blue else Purple)
                Body(tr("Entry drop","매수 기준"))
            }
        }
    }
}
@Composable fun Input(label: String, value: String, onChange:(String)->Unit, single:Boolean=true,enabled:Boolean=true,modifier:Modifier=Modifier) {
    OutlinedTextField(value,onChange,modifier.fillMaxWidth(),label={Text(label)},singleLine=single,
        minLines=if(single) 1 else 2, enabled=enabled, shape=RoundedCornerShape(14.dp))
}
@Composable fun HomeHero() {
    val reduced = LocalReducedMotion.current
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }
    val reveal by animateFloatAsState(if (visible || reduced) 1f else 0f,
        tween(if (reduced) 0 else 550), label="Opening reveal")
    BoxWithConstraints(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Color(0xFF060D20))) {
        val compact = maxWidth.value/LocalDensity.current.fontScale < 298f
        val small = maxWidth.value/LocalDensity.current.fontScale < 350f
        if (compact) {
            Column {
                Image(painterResource(R.drawable.ghost_crossroads),null,
                    Modifier.fillMaxWidth().height(114.dp),contentScale=ContentScale.Crop,alignment=Alignment.CenterEnd)
                Text(tr("Buy SOL now or wait?", "지금 살까, 기다릴까?"),Modifier.padding(18.dp),
                    fontSize=24.sp,lineHeight=30.sp,color=Color.White,fontWeight=FontWeight.Bold)
            }
        } else {
            Image(painterResource(R.drawable.ghost_crossroads),null,Modifier.matchParentSize()
                .graphicsLayer { scaleX=1.035f-0.035f*reveal;scaleY=scaleX },
                contentScale=ContentScale.Crop,alignment=Alignment.CenterEnd)
            Box(Modifier.matchParentSize().background(Brush.horizontalGradient(
                0f to Color(0xff070d22),0.37f to Color(0xe6070d22),0.63f to Color.Transparent)))
            Column(Modifier.fillMaxWidth(0.57f).heightIn(min=(maxWidth*0.54f).coerceIn(176.dp,258.dp))
                .padding(start=18.dp,top=18.dp,bottom=18.dp),verticalArrangement=Arrangement.Center) {
                Text(tr("SOL   /   60 SEC", "SOL   /   60초"),color=Color(0xff90eed7),
                    fontSize=12.sp,lineHeight=16.sp,fontWeight=FontWeight.Bold,letterSpacing=1.sp)
                Spacer(Modifier.height(10.dp))
                val size=if(small) 25.sp else 29.sp
                Text(tr("Buy now?", "지금 살까?"),color=Color.White,fontSize=size,
                    lineHeight=if(small) 30.sp else 34.sp,fontWeight=FontWeight.ExtraBold,letterSpacing=(-0.8).sp)
                Text(tr("Or wait?", "기다릴까?"),color=Color(0xffbcabff),fontSize=size,
                    lineHeight=if(small) 30.sp else 34.sp,fontWeight=FontWeight.ExtraBold,letterSpacing=(-0.8).sp)
                Spacer(Modifier.height(13.dp))
                Text(tr("Paper trading","모의 투자"),color=Color(0xffc6d5f6),fontSize=13.sp,lineHeight=18.sp,fontWeight=FontWeight.Medium)
            }
        }
    }
}

@Composable fun ExploreItem(icon:String, title:String, hint:String, tint:Color, onClick:()->Unit) {
    Row(Modifier.fillMaxWidth().clickable(role=Role.Button,onClick=onClick)
        .padding(horizontal=14.dp,vertical=13.dp),verticalAlignment=Alignment.CenterVertically) {
        Box(Modifier.size(46.dp).background(tint,RoundedCornerShape(15.dp)),
            contentAlignment=Alignment.Center) { Art(icon,Modifier.size(40.dp)) }
        Column(Modifier.weight(1f).padding(horizontal=12.dp)) {
            Text(title,fontSize=16.sp,lineHeight=21.sp,color=Ink,fontWeight=FontWeight.Bold)
            Text(hint,fontSize=13.sp,lineHeight=18.sp,color=Muted)
        }
        Text("›",fontSize=24.sp,color=Muted)
    }
}

@Composable fun BottomDestination(id:String,label:String,active:Boolean,modifier:Modifier,onClick:()->Unit) {
    val strength by animateFloatAsState(if(active)1f else 0f,
        tween(if(LocalReducedMotion.current)0 else 170),label="Selected section")
    Column(modifier.clip(RoundedCornerShape(16.dp)).semantics { selected=active }
        .clickable(role=Role.Tab,onClick=onClick).padding(vertical=5.dp),
        horizontalAlignment=Alignment.CenterHorizontally) {
        Box(Modifier.width(58.dp).height(31.dp).background(Tinted.copy(alpha=strength),RoundedCornerShape(18.dp)),
            contentAlignment=Alignment.Center) { Art("nav_"+id,Modifier.size(27.dp)) }
        Text(label,color=if(active) Blue else Muted,fontWeight=if(active) FontWeight.Bold else FontWeight.Medium,
            fontSize=13.sp,lineHeight=18.sp)
    }
}
@Composable fun Stats(title:String, micros:String) {
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
        Text(title,Modifier.weight(0.9f),fontSize=14.sp,color=Muted)
        Text(if(micros.isEmpty()||micros=="null") "—" else "${showValue(micros)} USDC",
            Modifier.weight(1.1f),textAlign=androidx.compose.ui.text.style.TextAlign.End,color=Ink,fontWeight=FontWeight.SemiBold,fontSize=14.sp)
    }
}
