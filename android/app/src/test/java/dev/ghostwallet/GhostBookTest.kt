package dev.ghostwallet

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class GhostBookTest {
    @Test fun checkedLongAcceptsBothEndpointsAndRejectsOverflow() {
        val high = Long.MAX_VALUE.toBigInteger()
        val low = Long.MIN_VALUE.toBigInteger()
        assertEquals(Long.MAX_VALUE, high.checkedLong())
        assertEquals(Long.MIN_VALUE, low.checkedLong())
        assertThrows(ArithmeticException::class.java) { (high + java.math.BigInteger.ONE).checkedLong() }
        assertThrows(ArithmeticException::class.java) { (low - java.math.BigInteger.ONE).checkedLong() }
    }

    private val day = 86_400_000L
    private val start = 1_725_200_000_000L
    private fun mark(offset: Long, price: Long) = GhostMark(start + offset, price * 1_000_000L)

    @Test fun startsEqualAndReplaysOnlyPricesThatWereActuallySampled() {
        val initial = GhostBook.start(mark(0, 100))
        val small = initial.step(mark(day, 99), start + day)
        assertTrue(small.lines.all { it.dipBps == null || it.boughtAt == null })
        val drop = small.step(mark(2*day, 80), start + 2*day)
        val recovery = drop.step(mark(3*day, 100), start + 3*day)
        val late = recovery.add("Patient", 2000)
        assertEquals(1, initial.marks.size)
        assertEquals(4, initial.lines.size)
        assertEquals(1_000_000_000L, late.mine.valueMicros)
        for (ghost in late.lines.filter { it.dipBps != null }) {
            // Both thresholds first qualified at 80. Neither gets a fictional limit price.
            assertEquals(start + 2*day, ghost.boughtAt)
            assertEquals(12_500_000_000L, ghost.solLamports)
            assertEquals(250_000_000L, ghost.deltaMicros)
        }
        val renamed = late.rename("dip-2000", "New label")
        assertEquals("New label", renamed.lines.last().name)
        assertEquals(recovery.lines, renamed.remove("dip-2000").lines)
        assertThrows(IllegalArgumentException::class.java) { late.add("Duplicate", 300) }
        assertThrows(IllegalArgumentException::class.java) { late.remove("mine") }
    }

    @Test fun tradeNeverRewindsAndSurvivesRoundTripWithoutRoundingLoss() {
        val a = GhostBook.start(GhostMark(start, 57_739_766L))
        assertTrue(a.lines.all { it.valueMicros == a.budgetMicros })
        val b = a.trade(true, start + 119_999L)
        assertEquals(a.budgetMicros, b.mine.valueMicros)
        assertThrows(IllegalArgumentException::class.java) { b.trade(false, start + 120_000L) }
        assertThrows(IllegalArgumentException::class.java) { a.trade(true, start + 120_001L) }
        assertThrows(IllegalArgumentException::class.java) { a.trade(true, start - 1L) }
        assertSame(a, a.step(a.latest, start))
        assertThrows(IllegalArgumentException::class.java) { a.step(mark(0, 1), start) }
        assertThrows(IllegalArgumentException::class.java) { a.step(mark(-1, 50), start) }
        assertThrows(IllegalArgumentException::class.java) { a.step(mark(1, 50), start + 120_002L) }
        val c = b.step(mark(day, 90), start + day).trade(false, start + day)
        val d = GhostBook.decode(c.encode()).step(mark(2*day, 40), start + 2*day)
        assertEquals(0L, d.mine.solLamports)
        assertEquals(c.mine.valueMicros, d.mine.valueMicros)
        assertTrue(d.mine.valueMicros > a.budgetMicros)
        assertTrue(d.lines.first { it.id == "hold" }.deltaMicros < 0)
    }

    @Test fun weeklyStatsRequireAnObservedBaselineAndRespectTheUsersTradeHistory() {
        val a = GhostBook.start(mark(0, 50)).trade(true, start)
        val b = a.step(mark(day, 60), start + day).trade(false, start + day)
        val c = b.step(mark(7*day, 75), start + 7*day)
        assertNull(b.weekDeltaMicros)
        assertEquals(mark(0, 50), c.weekStart)
        assertEquals(200_000_000L, c.weekDeltaMicros)
        assertEquals("hold", c.weekBest?.id)
        assertEquals(500_000_000L, c.weekGain(c.best))
        val gap = GhostBook.fromHistory(listOf(mark(0, 50), mark(9*day, 75)))
        assertNull(gap.weekStart)
        assertNull(gap.weekBest)
    }

    @Test fun salePreservesOriginalQuantityNotAReconstructedPrice() {
        val original = 7_123_456_789L
        val a = GhostBook.fromSale(original, 475_300_000L, start)
        assertTrue(a.lines.all { it.valueMicros == 475_300_000L })
        val b = GhostBook.decode(a.encode()).step(mark(day, 80), start + day)
        val held = b.lines.first { it.id == "hold" }
        assertEquals(original, held.solLamports)
        assertEquals(569_876_543L, held.valueMicros)
        assertEquals(94_576_543L, held.deltaMicros)
        assertEquals(1_000_000_000_000L, GhostBook.valueMicros(1_000_000_000_000L, 1_000_000_000L))
    }

    @Test fun importsOnlyCompletedSamplesAndNoPrivatePayload() {
        val rows = JSONArray()
        for (t in 0L..1L) rows.put(JSONObject()
            .put("marketSource", "geckoterminal").put("priceMicros", 100_000_000L - t)
            .put("observedUtc", Instant.ofEpochMilli(start + t * 60_000).toString()))
        val source = JSONObject().put("verified", true).put("kind", "pocket").put("phase", "ended")
            .put("address", "private-address").put("signature", "private-signature").put("observations", rows)
        val imported = GhostBook.fromMatch(source)
        assertEquals("GeckoTerminal", imported.latest.source)
        assertFalse(imported.encode().contains("private-"))
        assertThrows(IllegalArgumentException::class.java) { GhostBook.fromMatch(source.put("phase", "running")) }
    }

    @Test fun pricingUsesTwoFreshLegsThenAFreshPoolAndPropagatesCancellation() {
        val ratio = JSONObject()
            .put("solana", JSONObject().put("usd", 50).put("last_updated_at", start/1000))
            .put("usd-coin", JSONObject().put("usd", 0.8).put("last_updated_at", start/1000 - 3))
        val quote = runBlocking { GhostBook.fetchSpot({ start }) { ratio } }
        assertEquals(start - 3_000L, quote.at)
        assertEquals(62_500_000L, quote.priceMicros)
        val pool = JSONObject().put("data", JSONArray().put(JSONObject().put("id", "trade")
            .put("attributes", JSONObject().put("block_timestamp", Instant.ofEpochMilli(start).toString())
                .put("from_token_address", PocketMatch.SOL).put("to_token_address", PocketMatch.USDC)
                .put("from_token_amount", 2).put("to_token_amount", 130))))
        val fallback = runBlocking { GhostBook.fetchSpot({ start + 120_000L }) { if ("geckoterminal" in it) pool else ratio } }
        assertEquals(GhostMark(start, 65_000_000L, "GeckoTerminal"), fallback)
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { GhostBook.fetchSpot({ start + 120_001L }) { if ("geckoterminal" in it) pool else ratio } }
        }
        var calls = 0
        assertThrows(CancellationException::class.java) {
            runBlocking { GhostBook.fetchSpot({ start }) { calls++; throw CancellationException() } }
        }
        assertEquals(1, calls)
    }
}
