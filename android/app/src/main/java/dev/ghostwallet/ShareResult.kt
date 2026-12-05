package dev.ghostwallet

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.*
import androidx.core.content.FileProvider
import java.io.File
import java.math.BigDecimal

/** Export only the provided gap and public observation timestamp. */
fun shareResultCard(context: Context, differenceMicros: String, utc: String, ko: Boolean, isGeckoData: Boolean = true, signedPrivate: Boolean = false) {
    val delta = BigDecimal(differenceMicros).movePointLeft(6)
    val value = (if (delta.signum() > 0) "+" else "") + delta.stripTrailingZeros().toPlainString()
    val bitmap = Bitmap.createBitmap(1080, 1200, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val ink = Color.rgb(23,36,58)
    val muted = Color.rgb(71,85,105)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    fun line(text: String, y: Float, size: Float, color: Int, bold: Boolean = false) {
        paint.color = color
        paint.typeface = Typeface.create("sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL)
        paint.textSize = size
        val length = paint.measureText(text)
        if (length > 920f) paint.textSize *= 920f / length
        canvas.drawText(text, 80f, y, paint)
    }
    canvas.drawColor(Color.rgb(246,248,251))
    line("GHOST WALLET", 112f, 40f, ink, true)
    val hero = BitmapFactory.decodeResource(context.resources, R.drawable.ghost_hero)
    canvas.drawBitmap(hero, null, Rect(436,136,1000,700), Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
    hero.recycle()
    paint.color = Color.WHITE
    canvas.drawRoundRect(48f,652f,1032f,1152f,48f,48f,paint)
    val category = if (signedPrivate) {
        if (ko) "개인 서명 경기  /  모의 결과" else "SIGNED PRIVATE MATCH  /  SIMULATION"
    } else if (ko) "기록 경기  /  모의 결과" else "RECORDED MATCH  /  SIMULATION"
    line(category, 750f, 32f, muted)
    line(if (ko) "A와 B의 평가액 차이" else "Ghost A minus Ghost B", 835f, 47f, ink, true)
    line(value + " USDC", 957f, 92f, Color.rgb(36,87,214), true)
    line(utc, 1040f, 33f, muted)
    if (isGeckoData) line("Powered by CoinGecko API  ·  coingecko.com/en/api", 1100f, 30f, muted)
    val dir = File(context.cacheDir, "shared-results").apply { mkdirs() }
    // A content URI for one result must keep its bytes when another match is shared.
    val file = File.createTempFile("ghost-result-", ".png", dir)
    try {
        file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    } finally {
        bitmap.recycle()
    }
    val uri = FileProvider.getUriForFile(context, context.packageName + ".shared", file)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        if (isGeckoData) putExtra(Intent.EXTRA_TEXT, "Powered by CoinGecko API · https://www.coingecko.com/en/api/")
        clipData = ClipData.newRawUri("Ghost Wallet", uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, if (ko) "결과 공유" else "Share result"))
}
