package dev.ghostwallet

import com.google.crypto.tink.subtle.Ed25519Verify
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode
import java.time.Instant
import java.util.Base64
import java.util.UUID

/** A wallet-signed, two-observation paper race stored on this phone. */
object PocketMatch {
    internal const val SOL = "So11111111111111111111111111111111111111112"
    internal const val USDC = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"
    private const val POOL = "Czfq3xZZDmsdGdUyrNLtRhGc47cXcZtLG4crryfu44zE"
    private const val TRADES = "https://api.geckoterminal.com/api/v2/networks/solana/pools/$POOL/trades?trade_volume_in_usd_greater_than=10"
    private const val ORDERS = "https://api.jup.ag/swap/v2/order?inputMint=$USDC&outputMint=$SOL&amount="
    private const val REFERENCE = "https://api.coingecko.com/api/v3/simple/price?ids=solana%2Cusd-coin&vs_currencies=usd&include_last_updated_at=true&precision=full"
    private const val ROUND_MS = 60_000L
    private const val CURRENT_RULES = 2
    private const val MAX_MARK_AGE_MS = 120_000L
    private const val STARTING_SOL = 4_000_000_000L
    private const val STARTING_USDC = 400_000_000L
    private val supportedAmounts = setOf(10_000_000L, 20_000_000L, 40_000_000L)

    fun create(address: String, dipBps: Long = 50, amountMicros: Long = 20_000_000L): JSONObject {
        require(address.length in 32..44 && decode58(address).size == 32) { "Invalid wallet address." }
        require(dipBps in 1L..9999L && amountMicros in supportedAmounts) { "Invalid first match rules." }
        val row = JSONObject()
            .put("schema", CURRENT_RULES).put("id", UUID.randomUUID().toString()).put("created", System.currentTimeMillis())
            .put("kind", "pocket").put("address", address).put("thresholdB", dipBps)
            .put("orderMicros", amountMicros.toString()).put("phase", "awaiting_open")
            .put("observations", JSONArray()).put("verified", false)
            .put("sourceUrl", "https://www.geckoterminal.com/solana/pools/$POOL")
            .put("referenceUrl", "https://www.coingecko.com/en/api")
            .put("quoteUrl", "https://developers.jup.ag/docs/swap")
        return row.put("message", message(row))
    }

    private fun message(row: JSONObject): String = listOf(
        "Ghost Wallet | Private paper match v${row.getInt("schema")}",
        "A buys ${fixed(row.getString("orderMicros"))} USDC of SOL at open.",
        "B buys once if the closing mark is at least ${fixed(row.getLong("thresholdB").toString(), 2)}% below open.",
        "Each starts with 4 SOL + 400 USDC in practice assets.",
        // Keep the exact original bytes for existing signed v1 receipts.
        if (row.getInt("schema") == 1) "Close at the next fresh observation sampled after 60 seconds."
        else "Wait 60 seconds. Close on the next fresh market observation at least 60 seconds after the opening observation. For a CoinGecko ratio, each USD feed must advance at least 60 seconds.",
        "Use GeckoTerminal SOL/USDC pool trades, or fresh CoinGecko SOL/USD and USDC/USD if the pool is unavailable at open. Keep that price source for both marks. Jupiter exact-input quotes. No funds move.",
        "Solana wallet: ${row.getString("address")}",
        "Local match: ${row.getString("id")}",
        "Created: ${utc(row.getLong("created"))}"
    ).joinToString("\n")

    private fun verify(row: JSONObject, signatureBase64: String) {
        require(row.getInt("schema") in 1..CURRENT_RULES && row.getString("kind") == "pocket")
        require(row.getLong("thresholdB") in 1..9999 && row.getLong("orderMicros") in supportedAmounts)
        val bytes = message(row).toByteArray(Charsets.UTF_8)
        require(row.getString("message") == String(bytes, Charsets.UTF_8)) { "Signed rules do not match." }
        val signature = Base64.getDecoder().decode(signatureBase64)
        val address = row.getString("address")
        require(signature.size == 64 && address.length in 32..44)
        Ed25519Verify(decode58(address)).verify(signature, bytes)
    }

    fun verifyAndSign(challenge: JSONObject, signatureBase64: String): JSONObject {
        val signed = JSONObject(challenge.toString())
        require(signed.getString("phase") == "awaiting_open" && signed.getJSONArray("observations").length() == 0)
        verify(signed, signatureBase64)
        return signed.put("signature", signatureBase64).put("verified", true).put("note", "signed")
            .put("commitment", sha(signed.getString("message")))
    }

    internal data class Trade(val mark: Long, val observed: Long, val id: String)

    internal fun crossCheck(response: JSONObject?, mark: Long?, requested: Long, received: Long): JSONObject {
        val result = JSONObject().put("status", "unavailable").put("sourceUrl", "https://www.coingecko.com/en/api")
            .put("apiUrl", REFERENCE).put("requestedUtc", utc(requested)).put("receivedUtc", utc(received))
        if (response == null) return result
        return runCatching {
            val sol = response.getJSONObject("solana")
            val usdc = response.getJSONObject("usd-coin")
            val solUsd = BigDecimal(sol.get("usd").toString())
            val usdcUsd = BigDecimal(usdc.get("usd").toString())
            require(solUsd.signum() > 0 && usdcUsd.signum() > 0)
            val price = solUsd.movePointRight(6).divide(usdcUsd, 0, RoundingMode.DOWN).longValueExact()
            require(price > 0)
            val solAt = Math.multiplyExact(sol.getLong("last_updated_at"), 1000L)
            val usdcAt = Math.multiplyExact(usdc.getLong("last_updated_at"), 1000L)
            val fresh = listOf(solAt, usdcAt).all { received - it in 0..MAX_MARK_AGE_MS }
            val gap = (price.toBigInteger() - (mark ?: price).toBigInteger()).abs()
            val agreed = gap * 100.toBigInteger() <= price.toBigInteger() * 5.toBigInteger()
            result.put("solUsd", solUsd.toPlainString()).put("usdcUsd", usdcUsd.toPlainString())
                .put("priceMicros", price.toString()).put("observedUtc", utc(minOf(solAt, usdcAt)))
                .put("solObservedUtc", utc(solAt)).put("usdcObservedUtc", utc(usdcAt))
                .put("status", when {
                    !fresh -> "stale"
                    mark == null -> "primary"
                    agreed -> "confirmed"
                    else -> "disagrees"
                })
        }.getOrDefault(result)
    }

    /** Derive a USDC/SOL mark from the same trade that supplies its timestamp. */
    internal fun latestTrade(response: JSONObject): Trade? {
        val trades = response.getJSONArray("data")
        return (0 until trades.length()).mapNotNull { i ->
            val row = trades.optJSONObject(i) ?: return@mapNotNull null
            val a = row.optJSONObject("attributes") ?: return@mapNotNull null
            if (a.optBoolean("is_anomalous", false)) return@mapNotNull null
            val from = a.optString("from_token_address")
            val to = a.optString("to_token_address")
            if (setOf(from, to) != setOf(SOL, USDC)) return@mapNotNull null
            runCatching {
                val sol = BigDecimal(a.get(if (from == SOL) "from_token_amount" else "to_token_amount").toString())
                val cash = BigDecimal(a.get(if (from == USDC) "from_token_amount" else "to_token_amount").toString())
                require(sol.signum() > 0 && cash.signum() > 0)
                val mark = cash.movePointRight(6).divide(sol, 0, RoundingMode.DOWN).longValueExact()
                val id = row.getString("id")
                require(mark > 0 && id.isNotBlank())
                Trade(mark, Instant.parse(a.getString("block_timestamp")).toEpochMilli(), id)
            }.getOrNull()
        }.maxByOrNull { it.observed }
    }

    internal fun exactQuote(response: JSONObject, amount: Long, requested: Long, received: Long): JSONObject? {
        if (response.optString("inputMint") != USDC || response.optString("outputMint") != SOL ||
            response.optString("inAmount") != amount.toString() || response.optString("swapMode") != "ExactIn" ||
            (response.optJSONArray("routePlan")?.length() ?: 0) == 0 ||
            (!response.isNull("transaction") && response.optString("transaction").isNotEmpty())) return null
        val output = response.optString("outAmount").toLongOrNull()?.takeIf { it > 0 } ?: return null
        val expiry = if (response.isNull("expireAt")) requested + 10_000L else {
            val provider = runCatching { Instant.parse(response.getString("expireAt")).toEpochMilli() }.getOrNull() ?: return null
            minOf(requested + 10_000L, provider)
        }
        val id = sequenceOf("quoteId", "requestId").firstOrNull { !response.isNull(it) && response.optString(it).isNotBlank() }
            ?.let { response.getString(it) } ?: sha(response.toString())
        if (received !in requested until expiry) return null
        return JSONObject().put("quoteId", id).put("amountInMicros", amount.toString())
            .put("amountOutLamports", output.toString()).put("requestedUtc", utc(requested))
            .put("receivedUtc", utc(received)).put("expiresUtc", utc(expiry))
    }

    suspend fun advance(row: JSONObject): JSONObject =
        advance(row, System::currentTimeMillis, { url -> request(url) })

    internal suspend fun advance(source: JSONObject, clock: () -> Long, fetch: suspend (String) -> JSONObject): JSONObject {
        val row = JSONObject(source.toString())
        require(row.optBoolean("verified"))
        verify(row, row.getString("signature"))
        val phase = row.getString("phase")
        if (phase == "ended" || clock() < row.optLong("retryAt")) return row
        val opening = phase == "awaiting_open"
        val events = row.getJSONArray("observations")
        require((opening && events.length() == 0) || (phase == "running" && events.length() == 1))
        if (!opening && clock() < row.getLong("nextAt")) return row.put("note", "waiting_minute")
        row.remove("retryAt")
        val requested = clock()
        row.put("attemptUtc", utc(requested))
        val first = if (opening) null else events.getJSONObject(0)
        val pinned = first?.getString("marketSource")
        var marketFailure: Exception? = null
        val poolTrade = if (pinned == "coingecko") null else try {
            latestTrade(fetch(TRADES))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            marketFailure = e
            null
        }
        val poolReceived = clock()
        val freshPool = poolTrade?.takeIf { poolReceived - it.observed in 0..MAX_MARK_AGE_MS }
        if (pinned == "geckoterminal" && freshPool == null) {
            return retry(row, if (marketFailure == null) "market_stale" else "market_unavailable", poolReceived, marketFailure)
        }
        val referenceStart = clock()
        val referenceResponse = try {
            fetch(REFERENCE)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (marketFailure == null) marketFailure = e
            null
        }
        val refReceived = clock()
        val reference = crossCheck(referenceResponse, freshPool?.mark, referenceStart, refReceived)
        row.put("crossCheck", reference)
        if (reference.getString("status") == "disagrees") return retry(row, "market_disagreement", clock())
        val trade = freshPool ?: if (reference.getString("status") == "primary") {
            Trade(reference.getLong("priceMicros"), Instant.parse(reference.getString("observedUtc")).toEpochMilli(),
                "cg:${reference.getString("solObservedUtc")}:${reference.getString("usdcObservedUtc")}")
        } else {
            val missing = poolTrade == null && reference.getString("status") == "unavailable"
            return retry(row, if (missing) "market_unavailable" else "market_stale", refReceived, marketFailure)
        }
        val marketSource = if (freshPool != null) "geckoterminal" else "coingecko"
        val sourceUrl = if (freshPool != null) "https://www.geckoterminal.com/solana/pools/$POOL" else "https://www.coingecko.com/en/api"
        if (first != null) {
            require(pinned == marketSource) { "The price source changed during the match." }
            // The poll clock and the provider clock are independent. A fresh, new
            // trade returned after a minute can still be only 49s past the open.
            val markGap = trade.observed - Instant.parse(first.getString("observedUtc")).toEpochMilli()
            val shortestGap = if (marketSource == "coingecko") {
                val old = first.getJSONObject("crossCheck")
                fun legGap(field: String) = Instant.parse(reference.getString(field)).toEpochMilli() -
                    Instant.parse(old.getString(field)).toEpochMilli()
                minOf(markGap, legGap("solObservedUtc"), legGap("usdcObservedUtc"))
            } else markGap
            if (trade.id == first.getString("observationId") || shortestGap <= 0L)
                return retry(row, "market_unchanged", refReceived)
            if (row.getInt("schema") >= 2 && shortestGap < ROUND_MS)
                return retry(row, "market_too_soon", refReceived)
        }
        val bBuys = first != null && crossed(first.getString("priceMicros").toBigInteger(),
            first.getString("priceMicros").toBigInteger(), trade.mark.toBigInteger(), row.getLong("thresholdB"))
        val amount = row.getLong("orderMicros")
        var quoteFailure: Exception? = null
        val q = if (opening || bBuys) {
            val start = clock()
            try {
                exactQuote(fetch(ORDERS + amount), amount, start, clock())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                quoteFailure = e
                null
            }
        } else null
        val at = clock()
        if (at - trade.observed !in 0..MAX_MARK_AGE_MS) return retry(row, "market_stale", at)
        val quote = q?.takeIf { eligibleQuote(it, amount, utc(at)) }
        if (opening && quote == null) return retry(row, "quote_unavailable", at, quoteFailure)
        val event = JSONObject().put("eventId", "round-${events.length()}").put("utc", utc(at))
            .put("observedUtc", utc(trade.observed)).put("requestedUtc", utc(if (freshPool != null) requested else referenceStart))
            .put("receivedUtc", utc(if (freshPool != null) poolReceived else refReceived)).put("observationId", trade.id)
            .put("marketSource", marketSource).put("sourceUrl", sourceUrl).put("priceMicros", trade.mark.toString())
            .put("crossCheck", reference)
            .put("actionA", if (opening) "BUY" else "HOLD")
            .put("actionB", if (!bBuys) "HOLD" else if (quote == null) "UNFILLED" else "BUY")
        if (quote != null) {
            event.put("quote", quote).put("quoteId", quote.getString("quoteId"))
                .put("amountOutLamports", quote.getString("amountOutLamports")).put("amountInMicros", amount.toString())
        }
        if (marketSource == "geckoterminal") event.put("tradeId", trade.id)
        val aOut = (first ?: event).getLong("amountOutLamports")
        val a = value(trade.mark, amount, aOut)
        val b = if (bBuys && quote != null) value(trade.mark, amount, quote.getLong("amountOutLamports"))
            else value(trade.mark, 0, 0)
        event.put("valueAMicros", a.toString()).put("valueBMicros", b.toString()).put("gapMicros", (a-b).toString())
            .put("valueHoldMicros", value(trade.mark, 0, 0).toString())
        events.put(event)
        return if (opening) row.put("startUtc", utc(at)).put("nextAt", at + ROUND_MS)
            .put("marketSource", marketSource).put("sourceUrl", sourceUrl)
            .put("phase", "running").put("note", "opened")
        else row.put("endUtc", utc(at)).put("phase", "ended")
            .put("note", if (bBuys && quote == null) "finished_no_quote" else "finished")
    }

    private fun value(mark: Long, spent: Long, received: Long): BigInteger =
        (STARTING_USDC - spent).toBigInteger() +
            (STARTING_SOL.toBigInteger() + received.toBigInteger()) * mark.toBigInteger() / 1_000_000_000L.toBigInteger()

    private fun retry(row: JSONObject, note: String, now: Long, cause: Exception? = null): JSONObject {
        val delay = if (cause is ServiceError && cause.status == 429) 60_000L else 15_000L
        return row.put("note", note).put("retryAt", now + delay)
    }

    private fun utc(ms: Long) = Instant.ofEpochMilli(ms).toString()
}
