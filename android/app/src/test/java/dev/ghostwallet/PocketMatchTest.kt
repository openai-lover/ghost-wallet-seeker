package dev.ghostwallet

import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.Signature
import java.time.Instant
import java.util.Base64

class PocketMatchTest {
    private val wallet = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
    private val address = base58(wallet.public.encoded.takeLast(32).toByteArray())
    private val start = Instant.parse("2026-12-05T12:00:00Z").toEpochMilli()

    private fun sign(row: JSONObject): String {
        val sig = Signature.getInstance("Ed25519")
        sig.initSign(wallet.private)
        sig.update(row.getString("message").toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(sig.sign())
    }

    private fun signed(): JSONObject {
        val row = PocketMatch.create(address)
        return PocketMatch.verifyAndSign(row, sign(row))
    }

    private fun response(at: Long, price: String): JSONObject {
        val trade = JSONObject().put("id", "trade-$at").put("attributes", JSONObject()
            .put("from_token_address", PocketMatch.SOL).put("to_token_address", PocketMatch.USDC)
            .put("from_token_amount", "1").put("to_token_amount", price)
            .put("block_timestamp", Instant.ofEpochMilli(at).toString()))
        return JSONObject().put("data", JSONArray().put(trade))
    }

    private fun quote(out: String) = JSONObject()
        .put("inputMint", PocketMatch.USDC).put("outputMint", PocketMatch.SOL)
        .put("inAmount", "20000000").put("outAmount", out).put("swapMode", "ExactIn")
        .put("requestId", "live-quote-id").put("routePlan", JSONArray().put(JSONObject()))

    private fun reference(solAt: Long, usdcAt: Long, solPrice: String = "50", usdcPrice: String = "1") =
        JSONObject().put("solana", JSONObject().put("usd", solPrice).put("last_updated_at", solAt/1000))
            .put("usd-coin", JSONObject().put("usd", usdcPrice).put("last_updated_at", usdcAt/1000))

    private fun open() = runBlocking {
        PocketMatch.advance(signed(), { start }) { url ->
            when {
                url.contains("geckoterminal") -> response(start - 5_000L, "50")
                url.contains("coingecko") -> reference(start - 1_000L, start - 1_000L)
                else -> quote("400000000")
            }
        }
    }

    @Test fun checksRealDetachedSignatureAndEverySignedRule() {
        val draft = PocketMatch.create(address)
        assertEquals(2, draft.getInt("schema"))
        assertTrue(draft.getString("message").startsWith("Ghost Wallet | Private paper match v2\n"))
        assertTrue(draft.getString("message").contains("at least 60 seconds after the opening observation"))
        val signature = sign(draft)
        val checked = PocketMatch.verifyAndSign(draft, signature)
        assertTrue(checked.getBoolean("verified"))
        assertFalse(draft.getBoolean("verified"))
        assertEquals(sha(draft.getString("message")), checked.getString("commitment"))
        assertThrows(Exception::class.java) { PocketMatch.verifyAndSign(draft, Base64.getEncoder().encodeToString(ByteArray(64))) }
        for ((field, value) in mapOf("thresholdB" to 500, "orderMicros" to "10000000", "id" to "changed", "schema" to 1)) {
            val tampered = JSONObject(draft.toString()).put(field, value)
            assertThrows(Exception::class.java) { PocketMatch.verifyAndSign(tampered, signature) }
        }
        assertThrows(Exception::class.java) { PocketMatch.verifyAndSign(PocketMatch.create(address), signature) }
    }

    @Test fun archivedV1SignatureKeepsItsOriginalTerms() = runBlocking {
        val draft = PocketMatch.create(address).put("schema", 1)
        val original = listOf(
            "Ghost Wallet | Private paper match v1",
            "A buys 20 USDC of SOL at open.",
            "B buys once if the closing mark is at least 0.5% below open.",
            "Each starts with 4 SOL + 400 USDC in practice assets.",
            "Close at the next fresh observation sampled after 60 seconds.",
            "Use GeckoTerminal SOL/USDC pool trades, or fresh CoinGecko SOL/USD and USDC/USD if the pool is unavailable at open. Keep that price source for both marks. Jupiter exact-input quotes. No funds move.",
            "Solana wallet: $address",
            "Local match: ${draft.getString("id")}",
            "Created: ${Instant.ofEpochMilli(draft.getLong("created"))}"
        ).joinToString("\n")
        draft.put("message", original)
        val v1 = PocketMatch.verifyAndSign(draft, sign(draft))
        val first = PocketMatch.advance(v1, { start }) { url ->
            when {
                url.contains("geckoterminal") -> response(start, "57.739766")
                url.contains("coingecko") -> reference(start, start, "57.727432")
                else -> quote("346371120")
            }
        }
        val last = PocketMatch.advance(first, { start + 60_000L }) { url ->
            if (url.contains("geckoterminal")) response(start + 49_000L, "57.757737")
            else reference(start + 49_000L, start + 49_000L, "57.737254")
        }
        assertEquals("ended", last.getString("phase"))
        assertEquals("5612", last.getJSONArray("observations").getJSONObject(1).getString("gapMicros"))
        assertEquals(original, last.getString("message"))
        assertEquals(last.toString(), PocketMatch.advance(last, { start + 180_000L }) { error("Archived") }.toString())
    }

    @Test fun poolRequiresBothLocalWaitAndMarketMinuteBeforeSettlement() = runBlocking {
        val first = open()
        val openAt = start - 5_000L
        var networkCalls = 0
        PocketMatch.advance(first, { start + 59_999L }) { networkCalls++; error("Too soon") }
        assertEquals(0, networkCalls)
        for (seconds in listOf(0, 49, 59, 60, 61)) {
            val observed = openAt + seconds * 1_000L
            var quotes = 0
            val result = PocketMatch.advance(first, { start + 60_000L }) { url ->
                when {
                    url.contains("geckoterminal") -> response(observed, "48")
                    url.contains("coingecko") -> reference(observed, observed, "48")
                    else -> { quotes++; quote("410000000") }
                }
            }
            if (seconds < 60) {
                assertEquals("running", result.getString("phase"))
                assertEquals(if (seconds == 0) "market_unchanged" else "market_too_soon", result.getString("note"))
                assertEquals(first.getJSONArray("observations").toString(), result.getJSONArray("observations").toString())
                assertEquals(0, quotes)
            } else {
                assertEquals("ended", result.getString("phase"))
                assertEquals(2, result.getJSONArray("observations").length())
                assertEquals(1, quotes)
            }
        }
    }

    @Test fun bothCoinGeckoLegsMustAdvanceByOneMinuteIndividually() = runBlocking {
        // Each newer leg can fall short while the minimum of the two timestamps
        // still advances a whole minute. Exercise both orderings.
        for (solIsNewer in listOf(false, true)) {
            fun pair(a: Long, b: Long) = if (solIsNewer) reference(b, a) else reference(a, b)
            val first = PocketMatch.advance(signed(), { start }) { url ->
                when {
                    url.contains("geckoterminal") -> throw ServiceError(429, "busy")
                    url.contains("coingecko") -> pair(start - 15_000L, start)
                    else -> quote("400000000")
                }
            }
            for (seconds in listOf(49, 59, 60)) {
                val result = PocketMatch.advance(first, { start + 60_000L }) { url ->
                    assertTrue(url.contains("coingecko"))
                    pair(start + 45_000L, start + seconds * 1_000L)
                }
                assertEquals(if (seconds < 60) "market_too_soon" else "finished", result.getString("note"))
            }
        }
    }

    @Test fun retryResumesOnceAtItsDeadlineWithoutSigningAgain() = runBlocking {
        val first = open()
        for ((status, pause) in listOf(503 to 15_000L, 429 to 60_000L)) {
            val attempt = start + 60_000L
            val failed = PocketMatch.advance(first, { attempt }) { throw ServiceError(status, "unavailable") }
            assertEquals(attempt + pause, failed.getLong("retryAt"))
            var calls = 0
            PocketMatch.advance(failed, { attempt + pause - 1 }) { calls++; error("Early") }
            assertEquals(0, calls)
            val end = PocketMatch.advance(failed, { attempt + pause }) { url ->
                calls++
                if (url.contains("geckoterminal")) response(attempt, "50") else reference(attempt, attempt)
            }
            assertEquals(2, calls)
            assertEquals("ended", end.getString("phase"))
            assertEquals(first.getString("signature"), end.getString("signature"))
            assertEquals(first.getString("id"), end.getString("id"))
        }
    }

    @Test fun buysAtOpeningAndComparesLaterMarkWithoutCallingRouterAgain() = runBlocking {
        val first = open()
        assertEquals("opened", first.getString("note"))
        val opening = first.getJSONArray("observations").getJSONObject(0)
        assertEquals("BUY", opening.getString("actionA"))
        assertEquals("600000000", opening.getString("valueAMicros"))
        val waiting = PocketMatch.advance(first, { start + 59_999L }) { error("Too early for network") }
        assertEquals("waiting_minute", waiting.getString("note"))
        val end = PocketMatch.advance(waiting, { start + 60_001L }) { url ->
            when {
                url.contains("geckoterminal") -> response(start + 59_000L, "51")
                url.contains("coingecko") -> reference(start + 59_000L, start + 58_000L, "51")
                else -> error("No router quote for HOLD")
            }
        }
        val last = end.getJSONArray("observations").getJSONObject(1)
        assertEquals("ended", end.getString("phase"))
        assertEquals("HOLD", last.getString("actionB"))
        assertEquals("400000", last.getString("gapMicros"))
        assertEquals(end.toString(), PocketMatch.advance(end, { start + 120_000L }) { error("Ended") }.toString())
    }

    @Test fun crossingCallsExactRouterAndMissingRouterLeavesCashIntact() = runBlocking {
        val first = open()
        for (available in listOf(true, false)) {
            val end = PocketMatch.advance(first, { start + 60_001L }) { url ->
                if (url.contains("geckoterminal")) response(start + 58_000L, "45")
                else if (available) quote("440000000") else throw ServiceError(429, "busy")
            }
            val last = end.getJSONArray("observations").getJSONObject(1)
            assertEquals(if (available) "BUY" else "UNFILLED", last.getString("actionB"))
            assertEquals(if (available) "579800000" else "580000000", last.getString("valueBMicros"))
            assertEquals(if (available) "finished" else "finished_no_quote", end.getString("note"))
        }
    }

    @Test fun staleDuplicateOrUnavailableSourceNeverCreatesAClosingPrice() = runBlocking {
        val first = open()
        for ((mode, expected) in mapOf("old" to "market_stale", "future" to "market_stale",
            "reused" to "market_unchanged", "offline" to "market_unavailable")) {
            val end = PocketMatch.advance(first, { start + 60_001L }) {
                when (mode) {
                    "old" -> response(start - 90_000L, "45")
                    "future" -> response(start + 90_000L, "45")
                    "reused" -> response(start - 5_000L, "50")
                    else -> throw ServiceError(429, "busy")
                }
            }
            assertEquals(expected, end.getString("note"))
            assertEquals(1, end.getJSONArray("observations").length())
            assertEquals("running", end.getString("phase"))
            val backedOff = PocketMatch.advance(end, { start + 60_002L }) { error("Must not retry immediately") }
            assertEquals(expected, backedOff.getString("note"))
        }
    }

    @Test fun invalidExpiredOrExecutableQuotesNeverProduceAnOpeningFill() = runBlocking {
        val signed = signed()
        val unsupported = listOf(quote("0"), quote("400000000").put("transaction", "unsigned"),
            quote("400000000").put("inAmount", "1000"), quote("400000000").put("outputMint", PocketMatch.USDC),
            quote("400000000").put("expireAt", Instant.ofEpochMilli(start).toString()))
        for (bad in unsupported) {
            val attempted = PocketMatch.advance(signed, { start }) { url ->
                if (url.contains("geckoterminal")) response(start - 5_000L, "50") else bad
            }
            assertEquals("quote_unavailable", attempted.getString("note"))
            assertEquals("awaiting_open", attempted.getString("phase"))
            assertEquals(0, attempted.getJSONArray("observations").length())
        }
    }

    @Test fun independentReferenceRejectsDivergenceAndChecksBothProviderTimestamps() {
        assertEquals("disagrees", PocketMatch.crossCheck(reference(start, start, "50"), 55_000_000, start, start).getString("status"))
        assertEquals("confirmed", PocketMatch.crossCheck(reference(start, start, "50"), 52_500_000, start, start).getString("status"))
        for (times in listOf(start - 130_000 to start, start to start - 130_000, start to start + 1000)) {
            assertEquals("stale", PocketMatch.crossCheck(reference(times.first, times.second), 50_000_000, start, start).getString("status"))
        }
        val ratio = PocketMatch.crossCheck(reference(start, start, "50", "0.8"), null, start, start)
        assertEquals("primary", ratio.getString("status"))
        assertEquals("62500000", ratio.getString("priceMicros"))
    }

    @Test fun disagreementBlocksOpeningBeforeAnyRouterCall() = runBlocking {
        val blocked = PocketMatch.advance(signed(), { start }) { url ->
            when {
                url.contains("geckoterminal") -> response(start - 4000, "50")
                url.contains("coingecko") -> reference(start, start, "60")
                else -> error("No fill on disagreement")
            }
        }
        assertEquals("market_disagreement", blocked.getString("note"))
        assertEquals("awaiting_open", blocked.getString("phase"))
        assertEquals(0, blocked.getJSONArray("observations").length())
    }

    @Test fun publicReferenceCanOpenWhenPoolRateLimitsAndPinsTheSourceThroughClose() = runBlocking {
        val first = PocketMatch.advance(signed(), { start }) { url ->
            when {
                url.contains("geckoterminal") -> throw ServiceError(429, "busy")
                url.contains("coingecko") -> reference(start - 6000, start - 3000)
                else -> quote("400000000")
            }
        }
        assertEquals("coingecko", first.getString("marketSource"))
        assertEquals("primary", first.getJSONObject("crossCheck").getString("status"))
        assertFalse(first.getJSONArray("observations").getJSONObject(0).has("tradeId"))
        val reused = PocketMatch.advance(first, { start + 60_001L }) { url ->
            assertTrue(url.contains("coingecko"))
            reference(start + 59_000L, start - 3000)
        }
        assertEquals("market_unchanged", reused.getString("note"))
        val last = PocketMatch.advance(reused, { start + 78_000L }) { url ->
            assertTrue(url.contains("coingecko"))
            reference(start + 59_000L, start + 58_000L, "51")
        }
        assertEquals("ended", last.getString("phase"))
        assertEquals("400000", last.getJSONArray("observations").getJSONObject(1).getString("gapMicros"))
    }
}
