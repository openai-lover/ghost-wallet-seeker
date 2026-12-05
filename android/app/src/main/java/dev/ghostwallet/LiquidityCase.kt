package dev.ghostwallet

import android.content.Intent
import android.net.Uri
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode

@Composable
fun LiquidityCase(ko: Boolean) {
    val context = LocalContext.current
    var expanded by rememberSaveable { mutableStateOf(false) }
    fun t(en: String, kr: String) = if (ko) kr else en
    Act(t(if(expanded) "Close liquidity example" else "Why can an exit be unpriced?",
          if(expanded) "유동성 사례 닫기" else "매도 평가를 보류하는 이유"),if(expanded) "util_close" else "util_more") {expanded=!expanded}
    if (!expanded) return
    val item = remember { context.assets.open("liquidity.json").bufferedReader().use { JSONObject(it.readText()) } }
    Panel {
        Tag(t("RECORDED THIN POOL", "유동성이 낮은 풀 · 기록"))
        val mark = BigDecimal(item.getString("markUsd")).setScale(2,RoundingMode.HALF_UP).toPlainString()
        val pool = BigDecimal(item.getString("poolReserveUsd")).setScale(2,RoundingMode.HALF_UP).toPlainString()
        Body(t("Marked value  ·  USD ", "표시 평가액  ·  USD ") + mark,true)
        Body(t("Pool liquidity  ·  USD ", "풀 유동성  ·  USD ") + pool)
        val estimate = if(item.isNull("quoteUsdcMicros")) t("Unconfirmed","미확정") else
            BigDecimal(item.getString("quoteUsdcMicros")).movePointLeft(6).toPlainString()+" USDC"
        Body(t("Exact-size exit  ·  ","해당 수량 매도 견적  ·  ") + estimate,true)
        Body(t("The ledger keeps the token quantity when an exit quote is unavailable. This pool is excluded from league rankings.",
               "매도 견적을 확인할 수 없어도 원장에는 수량을 남겨요. 이 풀은 공개 순위에서 제외해요."))
        Body(item.getString("observedAt").substringBefore(".").replace('T',' ') + " UTC · Jupiter HTTP " +
             item.getJSONObject("quoteEvidence").getInt("http"))
        TextButton(onClick={runCatching {context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(item.getString("poolUrl"))))}}) {
            Text("On-chain data provided by GeckoTerminal")
        }
    }
}
