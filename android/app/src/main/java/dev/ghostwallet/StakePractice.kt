package dev.ghostwallet

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import java.math.BigDecimal

@Composable
fun StakePractice(ko: Boolean) {
    val context = LocalContext.current
    val record = remember { context.assets.open("staking.json").bufferedReader().use { JSONObject(it.readText()) } }
    fun t(en: String, kr: String) = if (ko) kr else en
    fun amount(key: String) = BigDecimal(record.getString(key)).movePointLeft(9).stripTrailingZeros().toPlainString() + " SOL"
    val steps = listOf(
        t("Liquid", "거래 가능"), t("Activating", "위임 대기"), t("Active", "위임 활성"),
        t("Deactivating", "비활성화 대기"), t("Withdrawable", "인출 가능"), t("Withdrawn", "인출 완료")
    )
    var step by rememberSaveable { mutableIntStateOf(0) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
        Text(t("Native staking", "네이티브 스테이킹"), style = MaterialTheme.typography.headlineMedium)
        Text(t("Historical practice · Epoch ", "과거 기록 연습 · 에포크 ") + record.getInt("epoch"))
        Column(Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(20.dp)).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(t("One epoch reward", "한 에포크의 실제 보상"))
            Text("+" + amount("rewardLamports"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(t("Both start with ", "두 가설의 시작 수량  ") + amount("beforeLamports"))
            Text(t("Remained staked  ", "위임 유지  ") + amount("afterLamports"))
            Text(t("Held liquid  ", "관망 기준선  ") + amount("holdAfterLamports"))
            Text(t("One finalized credit to an already-active stake account. The liquid balance is a comparison. Totals include the account reserve.",
                "이미 위임 중이던 계정에서 확인된 보상 한 건입니다. 관망 금액은 비교용이며, 계정 총액에는 예치 준비금이 포함돼요."))
            Text(record.getString("recordedAt") + " · slot " + record.getLong("effectiveSlot"), style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = {
                try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(record.getString("blockUrl")))) }
                catch (_: android.content.ActivityNotFoundException) { /* The slot remains visible for offline verification. */ }
            }) { Text(t("View block on Solana Explorer", "Solana Explorer에서 블록 보기")) }
        }
        Text(t("Try locking 1 SOL", "모의 1 SOL의 잠금 과정"), style = MaterialTheme.typography.titleLarge)
        Text(t("Advance through hypothetical network confirmations. Activation and cooldown can span multiple epochs.",
            "가상의 네트워크 확인을 단계별로 진행하세요. 활성화와 비활성화에는 여러 에포크가 걸릴 수 있어요."))
        Text(steps[step], fontWeight = FontWeight.Bold)
        Text(if (step == 0 || step == 5) t("Available 1 SOL · Locked 0 SOL", "거래 가능 1 SOL · 잠금 0 SOL")
            else if (step == 4) t("Wallet 0 SOL · Ready to withdraw 1 SOL", "지갑 0 SOL · 인출 가능 1 SOL")
            else t("Available 0 SOL · Locked 1 SOL", "거래 가능 0 SOL · 잠금 1 SOL"))
        val next = listOf(t("Delegate in practice", "모의 위임"), t("Confirm activation", "활성화 확인"),
            t("Request deactivation", "비활성화 요청"), t("Confirm cooldown ended", "비활성화 완료 확인"),
            t("Withdraw in practice", "모의 인출"), t("Reset practice", "연습 초기화"))
        Act(next[step],if(step==steps.lastIndex) "act_retry" else "act_stake") { step = (step + 1) % steps.size }
    }
}
