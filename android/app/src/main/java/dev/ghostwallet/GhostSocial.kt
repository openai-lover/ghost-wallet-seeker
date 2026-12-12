package dev.ghostwallet

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Public links carry a single threshold. No accounts, balances, names, IDs or timestamps. */
object GhostSocial {
    const val OPEN_BOOK = "dev.ghostwallet.OPEN_BOOK"
    fun importDip(uri: Uri?): Int? = dipFromUrl(uri?.toString(), BuildConfig.LINK_HOST)

    internal fun dipFromUrl(url: String?, host: String): Int? {
        if (url == null || host.endsWith(".invalid") || host.isBlank() || url.length > 310) return null
        val prefix = "https://$host/share/ghost?dip="
        if (!url.startsWith(prefix)) return null
        val value = url.substring(prefix.length)
        return value.toIntOrNull()?.takeIf { it in 1..9999 && value == it.toString() }
    }

    internal fun ruleLink(bps: Int, host: String): String? {
        require(bps in 1..9999)
        val link = "https://$host/share/ghost?dip=$bps"
        return link.takeIf { dipFromUrl(it, host) == bps }
    }
}

internal fun socialDip(bps: Int): String =
    BigDecimal.valueOf(bps.toLong(), 2).stripTrailingZeros().toPlainString() + "%"

internal fun ghostReturn(value: Long, budget: Long): String {
    require(budget > 0 && value >= 0)
    val base = BigDecimal.valueOf(budget)
    val n = BigDecimal.valueOf(value).subtract(base).movePointRight(2)
        .divide(base, 2, RoundingMode.HALF_UP)
    return (if (n.signum() > 0) "+" else "") + n.toPlainString() + "%"
}

/** Whitelist for the renderer: independently simulated strategy returns only. */
internal data class PublicGhost(
    val dip: Int,
    val result: String,
    val hold: String,
    val entered: Boolean,
    val opened: Long,
    val latest: Long,
    val geckoTerminal: Boolean
)

internal fun publicGhost(book: GhostBook, bps: Int): PublicGhost {
    val line = book.lines.first { it.dipBps == bps }
    val hold = book.lines.first { it.id == "hold" }
    return PublicGhost(bps, ghostReturn(line.valueMicros, book.budgetMicros),
        ghostReturn(hold.valueMicros, book.budgetMicros), line.boughtAt != null,
        book.open.at, book.latest.at, book.marks.any { it.source.contains("terminal", true) })
}

private fun shareStamp(at: Long): String =
    DateTimeFormatter.ofPattern("MMM d, yyyy  HH:mm", Locale.ENGLISH)
        .withZone(ZoneOffset.UTC).format(Instant.ofEpochMilli(at))

@Composable
internal fun GhostShareActions(book: GhostBook, ko: Boolean) {
    val options = book.lines.filter { it.dipBps != null }.sortedByDescending { it.valueMicros }
    val first = options.firstOrNull()?.dipBps ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var show by remember { mutableStateOf(false) }
    var chosen by remember(book.open.at) { mutableIntStateOf(first) }
    val bps = chosen.takeIf { n -> options.any { it.dipBps == n } } ?: first
    val link = GhostSocial.ruleLink(bps, BuildConfig.LINK_HOST)
    var loading by remember { mutableStateOf(false) }
    fun l(en: String, kr: String) = if (ko) kr else en
    Act(l("Share a ghost", "고스트 공유"), "act_share") { show = true }
    if (!show) return
    val data = publicGhost(book, bps)
    AlertDialog(onDismissRequest = { if (!loading) show = false },
        title = { Text(l("Share a paper strategy", "모의 전략 공유")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Body(l("Choose the dip a friend can try.", "친구가 따라 해볼 하락 기준을 골라요."))
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    options.forEach { row ->
                        val dip = requireNotNull(row.dipBps)
                        FilterChip(selected = dip == bps, onClick = { chosen = dip }, enabled = !loading,
                            label = { Text("−" + socialDip(dip)) })
                    }
                }
                Body(l("Buy the dip  ${data.result}", "하락 시 매수  ${data.result}"), true)
                Body(l("Buy & hold  ${data.hold}", "즉시 매수 후 보유  ${data.hold}"), true)
                Body(shareStamp(data.latest) + " UTC")
                Body(l("The card shows paper returns and market times. The link copies only the rule. Your wallet, balance and ghost names stay private.",
                    "카드에는 모의 수익률과 시세 시각이 들어가요. 링크에는 규칙만 들어가고, 지갑과 잔액, 이름은 공개되지 않아요."))
                Body("Powered by CoinGecko API" + if (data.geckoTerminal) " · GeckoTerminal" else "")
                if (link != null) {
                    Act(l("Copy rule link", "전략 링크 복사"), "act_copy", enabled = !loading) {
                        context.getSystemService(ClipboardManager::class.java)
                            .setPrimaryClip(ClipData.newPlainText("Ghost Wallet", link))
                        Toast.makeText(context, l("Rule link copied", "전략 링크를 복사했어요"), Toast.LENGTH_SHORT).show()
                        show = false
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !loading, onClick = {
                loading = true
                scope.launch {
                    try {
                        val send = withContext(Dispatchers.IO) { ghostShareIntent(context, data, link) }
                        context.startActivity(Intent.createChooser(send, l("Share card", "카드 공유")))
                        show = false
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        Toast.makeText(context, l("Can't share right now. Try the link.", "공유할 수 없어요. 링크 복사를 사용해 주세요."), Toast.LENGTH_SHORT).show()
                    } finally { loading = false }
                }
            }) { Text(l("Share card", "카드 공유")) }
        },
        dismissButton = { TextButton(enabled = !loading, onClick = { show = false }) { Text(l("Cancel", "취소")) } }
    )
}

private fun ghostShareIntent(context: Context, data: PublicGhost, link: String?): Intent {
    val dir = File(context.cacheDir, "shared-results").apply { mkdirs() }
    val expiry = System.currentTimeMillis() - 7L * 24 * 3600 * 1000
    dir.listFiles()?.filter { it.name.startsWith("paper-card-") && it.name.endsWith(".png") && it.lastModified() < expiry }
        ?.forEach { it.delete() }
    val file = File.createTempFile("paper-card-", ".png", dir)
    val card = Bitmap.createBitmap(1080, 1350, Bitmap.Config.ARGB_8888)
    try {
        val canvas = Canvas(card)
        val ink = Color.rgb(247,249,255)
        val sea = Color.rgb(137,244,219)
        val lavender = Color.rgb(194,176,255)
        val subdued = Color.rgb(188,202,227)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        fun label(text: String, x: Float, y: Float, max: Float, size: Float, color: Int, weight: Int = 500) {
            paint.shader = null
            paint.color = color
            paint.typeface = Typeface.create(Typeface.SANS_SERIF, weight, false)
            paint.textSize = size
            val width = paint.measureText(text)
            if (width > max) paint.textSize *= max / width
            canvas.drawText(text, x, y, paint)
        }
        paint.shader = LinearGradient(0f, 0f, 1080f, 1350f, Color.rgb(7,16,37), Color.rgb(35,31,89), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, 1080f, 1350f, paint)
        paint.shader = null
        val art = BitmapFactory.decodeResource(context.resources, R.drawable.ghost_crossroads,
            BitmapFactory.Options().apply { inScaled = false })
        if (art != null) {
            canvas.drawBitmap(art, null, Rect(0,0,1080,608), paint)
            art.recycle()
            paint.shader = LinearGradient(0f,0f,710f,0f, Color.rgb(6,13,33), Color.TRANSPARENT, Shader.TileMode.CLAMP)
            canvas.drawRect(0f,0f,720f,608f,paint)
            paint.shader = LinearGradient(0f,430f,0f,608f,Color.TRANSPARENT,Color.rgb(17,21,55),Shader.TileMode.CLAMP)
            canvas.drawRect(0f,430f,1080f,608f,paint)
        }
        label("GHOST WALLET",66f,108f,500f,36f,ink,800)
        label("SOL  /  PAPER PORTFOLIO",66f,220f,500f,30f,sea,700)
        label("Buy now",64f,330f,515f,104f,ink,850)
        label("or wait?",64f,444f,510f,104f,lavender,850)
        label("SIMULATED RETURNS",68f,607f,700f,30f,subdued,700)
        fun row(top: Float, title: String, sub: String, value: String, color: Int) {
            paint.color = Color.argb(22,255,255,255)
            canvas.drawRoundRect(58f,top,1022f,top+161f,34f,34f,paint)
            label(title,95f,top+72f,450f,47f,ink,750)
            label(sub,95f,top+124f,460f,30f,subdued)
            label(value,582f,top+104f,404f,76f,color,800)
        }
        row(642f, "Buy & hold", "At the first sample",data.hold,sea)
        row(826f, "Wait for −"+socialDip(data.dip), if (data.entered) "Dip reached" else "Still in cash",data.result,lavender)
        label(shareStamp(data.opened)+"  →  "+shareStamp(data.latest)+" UTC",68f,1060f,946f,33f,ink,600)
        label("Sampled prices only. No real trades or fees.",68f,1116f,947f,32f,subdued)
        label("Powered by CoinGecko API  ·  coingecko.com/en/api",68f,1220f,950f,31f,sea,650)
        if (data.geckoTerminal) label("On-chain data provided by GeckoTerminal",68f,1265f,950f,29f,subdued)
        label(BuildConfig.LINK_HOST.takeUnless { it.endsWith(".invalid") } ?: "Ghost Wallet",68f,1312f,950f,28f,subdued)
        file.outputStream().use { check(card.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    } finally { card.recycle() }
    val uri = FileProvider.getUriForFile(context, context.packageName + ".shared", file)
    val caption = buildString {
        append("Would you wait for a ").append(socialDip(data.dip)).append(" dip in SOL? Try this simulation.")
        if (link != null) append("\n").append(link)
        append("\nPowered by CoinGecko API · https://www.coingecko.com/en/api")
        if (data.geckoTerminal) append("\nOn-chain data provided by GeckoTerminal · https://www.geckoterminal.com/")
    }
    return Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_TEXT, caption)
        clipData = ClipData.newRawUri("Ghost Wallet", uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}
