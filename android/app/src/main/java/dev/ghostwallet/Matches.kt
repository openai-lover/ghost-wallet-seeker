package dev.ghostwallet

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode
import java.security.MessageDigest
import java.time.Instant
import java.util.UUID

fun fixed(units: String, decimals: Int = 6): String =
    BigDecimal(units).movePointLeft(decimals).stripTrailingZeros().toPlainString()
fun showValue(units: String): String = BigDecimal(units).movePointLeft(6).setScale(4,RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
fun atomic(value: String, scale: Int): Long {
    require(value.matches(Regex("[0-9]{1,12}(\\.[0-9]{1,$scale})?"))) { "Check the number and decimal places." }
    return BigDecimal(value).movePointRight(scale).longValueExact()
}
fun checkRules(a: String, b: String, size: String): Triple<Long, Long, Long> {
    val left = atomic(a,2); val right = atomic(b,2); val amount = atomic(size,6)
    require(left in 1..9999 && right in 1..9999 && left != right) { "Use two different thresholds between 0.01% and 99.99%." }
    require(amount in 1..400_000_000) { "Use an order above zero and at most 400 USDC." }
    return Triple(left, right, amount)
}
fun sha(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
fun recorded(context: Context) = context.assets.open("market-replay.json").bufferedReader().use { JSONObject(it.readText()) }

class Archive(context: Context): SQLiteOpenHelper(context, "ghosts.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) { db.execSQL("CREATE TABLE matches(id TEXT PRIMARY KEY, created INTEGER NOT NULL, json TEXT NOT NULL)") }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) { error("Unsupported archive upgrade") }
    fun save(match: JSONObject) {
        val row = ContentValues().apply {
            put("id", match.getString("id")); put("created", match.getLong("created")); put("json", match.toString())
        }
        writableDatabase.insertWithOnConflict("matches", null,row,SQLiteDatabase.CONFLICT_REPLACE)
    }
    fun all(): List<JSONObject> = readableDatabase.rawQuery("SELECT json FROM matches ORDER BY created DESC",null).use { rows ->
        buildList { while(rows.moveToNext()) add(JSONObject(rows.getString(0))) }
    }
    fun latestPocket(): JSONObject? = readableDatabase.rawQuery("SELECT json FROM matches ORDER BY created DESC", null).use { rows ->
        while (rows.moveToNext()) {
            val item = JSONObject(rows.getString(0))
            if (item.optString("kind") == "pocket") return@use item
        }
        null
    }
}

private data class ReplayGhost(val bps: Long, var cash: BigInteger, var sol: BigInteger, var filled: Boolean = false)
private fun ReplayGhost.mark(price: BigInteger): BigInteger = cash + sol * price / BigInteger.valueOf(1_000_000_000)
internal fun crossed(open:BigInteger, previous:BigInteger, price:BigInteger,bps:Long):Boolean {
    val level=open*(10000-bps).toBigInteger()
    return previous*10000.toBigInteger()>level && price*10000.toBigInteger()<=level
}
internal fun eligibleQuote(q:JSONObject?, amount:Long, utc:String):Boolean {
    if(q==null || q.optString("amountInMicros")!=amount.toString() || q.optString("quoteId").isBlank()) return false
    return runCatching {
        val now=Instant.parse(utc);val requested=Instant.parse(q.getString("requestedUtc"))
        val received=Instant.parse(q.getString("receivedUtc"));val expires=Instant.parse(q.getString("expiresUtc"))
        requested<=received && received<=now && now<expires && q.getString("amountOutLamports").toBigInteger().signum()>0
    }.getOrDefault(false)
}

/** Replay only a recorded, quantity-matched quote collected after its observation. */
fun practice(source: JSONObject, a: Long, b: Long, size: Long, sol: Long, usdc: Long, parent: String, snapshotTime: String): JSONObject {
    val observations = source.getJSONArray("observations")
    require(observations.length() > 0) { "Replay has no observations." }
    val open = (0 until observations.length()).asSequence().map{observations.getJSONObject(it)}
        .firstOrNull{ !it.isNull("priceMicros") }?.getString("priceMicros")?.toBigInteger() ?: error("No fresh opening mark")
    require(open.signum() > 0)
    val states = listOf(a,b).map { ReplayGhost(it, usdc.toBigInteger(),sol.toBigInteger()) }
    val base = ReplayGhost(0, usdc.toBigInteger(),sol.toBigInteger())
    var previous = open
    var previousGap = BigInteger.ZERO
    var maxChange = BigInteger.valueOf(-1)
    val events = JSONArray()
    val seen=mutableSetOf<String>()
    var turning = JSONObject()
    for (i in 0 until observations.length()) {
        val tick = observations.getJSONObject(i)
        if(!seen.add(tick.getString("eventId"))) continue
        if(tick.isNull("priceMicros")){
            events.put(JSONObject().put("eventId",tick.getString("eventId")).put("utc",tick.get("utc"))
                .put("actionA","HOLD · stale").put("actionB","HOLD · stale").put("status","unvalued"))
            continue
        }
        val price = tick.getString("priceMicros").toBigInteger()
        require(price.signum() > 0)
        val row = JSONObject().put("eventId",tick.getString("eventId")).put("utc",tick.get("utc")).put("priceMicros",price.toString())
        for ((index,state) in states.withIndex()) {
            val name = if(index == 0) "A" else "B"
            val cross = crossed(open,previous,price,state.bps)
            val quote = tick.optJSONObject("availableQuote")
            val eligible=cross && !state.filled
            if(eligible) state.filled=true
            val action = when {
                !eligible -> "HOLD"
                state.cash < size.toBigInteger() -> "UNFILLED · insufficient USDC"
                quote == null || !eligibleQuote(quote,size,tick.getString("utc")) -> "UNFILLED · no valid exact-size quote"
                else -> {
                    val out = quote.getString("amountOutLamports").toBigInteger()
                    if (out.signum() <= 0) "UNFILLED · invalid quote" else {
                        state.sol += out; state.cash -= size.toBigInteger()
                        row.put("quoteId",quote.getString("quoteId")).put("amountInMicros",size.toString()).put("amountOutLamports",out.toString())
                        "BUY"
                    }
                }
            }
            row.put("action$name",action).put("value${name}Micros",state.mark(price).toString())
        }
        val gap = states[0].mark(price) - states[1].mark(price)
        val change = gap - previousGap
        row.put("gapMicros",gap.toString()).put("valueHoldMicros",base.mark(price).toString())
        events.put(row)
        if(events.length() > 1 && change.abs() > maxChange) {
            maxChange = change.abs()
            turning = JSONObject().put("eventId",row.getString("eventId")).put("previousEventId",events.getJSONObject(events.length()-2).getString("eventId"))
                .put("deltaGapMicros",change.toString())
        }
        previousGap = gap; previous = price
    }
    val version = sha("ghost-practice-v1|solana:mainnet|So11111111111111111111111111111111111111112|EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v|$a|$b|$size|$parent")
    return JSONObject().put("id",UUID.randomUUID().toString()).put("created",System.currentTimeMillis()).put("kind","practice")
        .put("sourceTape",source)
        .put("startUtc",source.get("startUtc")).put("endUtc",source.get("endUtc")).put("source",source.get("source"))
        .put("sourceUrl",source.get("sourceUrl")).put("observations",events).put("turningPoint",turning)
        .put("thresholdA",a).put("thresholdB",b).put("orderMicros",size.toString()).put("version",version).put("parent",parent)
        .put("solLamports",sol.toString()).put("cashMicros",usdc.toString()).put("snapshotUtc",snapshotTime)
}

/** Older local rows can use the bundled recording only if the exact interval and source still match. */
internal fun originalTape(match:JSONObject,bundled:JSONObject?):JSONObject {
    match.optJSONObject("sourceTape")?.let{return it}
    if(match.has("openingBasket")) return match
    require(bundled!=null && listOf("sourceUrl","startUtc","endUtc").all{match.optString(it)==bundled.optString(it)}) { "Original market recording is unavailable." }
    return bundled
}
internal fun originalBasket(match:JSONObject):Pair<Long,Long> {
    val opening=match.optJSONObject("openingBasket")
    return if(opening!=null) opening.getString("solLamports").toLong() to opening.getString("usdcMicros").toLong()
        else match.getString("solLamports").toLong() to match.getString("cashMicros").toLong()
}

fun nowUtc() = Instant.now().toString()
