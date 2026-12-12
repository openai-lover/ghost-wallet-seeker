package dev.ghostwallet

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DecisionLensTest {
    private fun receipt(
        open: Long = 50_000_000L,
        close: Long = 50_000_000L,
        bought: Long = 400_000_000L,
        action: String = "HOLD",
        gap: Long = 0L
    ): JSONObject {
        val first = JSONObject().put("priceMicros", open.toString())
            .put("actionA", "BUY").put("actionB", "HOLD")
            .put("amountInMicros", "20000000").put("amountOutLamports", bought.toString())
        val last = JSONObject().put("priceMicros", close.toString())
            .put("actionA", "HOLD").put("actionB", action).put("gapMicros", gap.toString())
        if (action == "BUY") last.put("amountInMicros", "20000000").put("amountOutLamports", "402001000")
        return JSONObject().put("phase", "ended").put("verified", true)
            .put("orderMicros", "20000000").put("thresholdB", 50)
            .put("observations", JSONArray().put(first).put(last))
    }

    @Test fun publishedMatchReproducesExactGapAndTwoEntryLevels() {
        val signed = receipt(54_040_342, 54_044_917, 370_227_743, gap = 8_927)
        val original = signed.toString()
        val lens = requireNotNull(DecisionLens.from(signed))
        assertEquals("54020804", lens.breakEven.toString())
        assertEquals("53770140", lens.trigger(50).toString())
        assertEquals("+0.0084%", lens.move)
        assertEquals("8927", lens.replay(50)?.gap.toString())
        assertEquals(DecisionLens.Action.HOLD, lens.replay(1)?.action)
        assertEquals(original, signed.toString())
    }

    @Test fun archivedLossIsReproducibleWithoutAFreshQuote() {
        val lens = requireNotNull(DecisionLens.from(receipt(54_622_590, 54_577_116, 366_131_104, gap = -17_621)))
        assertEquals("54625242", lens.breakEven.toString())
        assertEquals("-17621", lens.replay(50)?.gap.toString())
        assertEquals(DecisionLens.Action.NO_QUOTE_RECORDED, lens.replay(1)?.action)
        assertNull(lens.replay(1)?.gap)
        assertTrue(lens.choices().containsAll(listOf(8L, 9L)))
    }

    @Test fun exactCutoffReusesOnlyTheActualClosingQuote() {
        val lens = requireNotNull(DecisionLens.from(receipt(close = 49_750_000, action = "BUY", gap = -99_549)))
        assertEquals(DecisionLens.Action.BUY, lens.replay(50)?.action)
        assertEquals("-99549", lens.replay(1)?.gap.toString())
        assertEquals(DecisionLens.Action.HOLD, lens.replay(51)?.action)
        assertEquals("-100000", lens.replay(51)?.gap.toString())
    }

    @Test fun failedQuoteAndUnrequestedQuoteAreDistinct() {
        val failed = requireNotNull(DecisionLens.from(receipt(close = 49_750_000, action = "UNFILLED", gap = -100_000)))
        assertEquals(DecisionLens.Action.UNFILLED, failed.replay(50)?.action)
        assertEquals("-100000", failed.replay(50)?.gap.toString())
        val neverRequested = requireNotNull(DecisionLens.from(receipt(close = 49_750_001, gap = -100_000)))
        assertEquals("−0.4999%", neverRequested.move)
        assertEquals(DecisionLens.Action.HOLD, neverRequested.replay(50)?.action)
        assertNull(neverRequested.replay(49)?.gap)
    }

    @Test fun oneLamportCanMoveTheMinimumBreakEvenByAMicro() {
        val lens = requireNotNull(DecisionLens.from(receipt(bought = 399_999_999, gap = -1)))
        assertEquals("50000001", lens.breakEven.toString())
        assertEquals("0%", lens.move)
        assertEquals("-1", lens.replay(50)?.gap.toString())
        assertEquals("0", DecisionLens.from(receipt())?.replay(50)?.gap.toString())
    }

    @Test fun openingAloneNeverProducesAResultOrAlternateFill() {
        val row = receipt().put("phase", "running")
        row.getJSONArray("observations").remove(1)
        val lens = requireNotNull(DecisionLens.from(row))
        assertNull(lens.move)
        assertNull(lens.replay(50))
        assertTrue(lens.choices().isEmpty())
        assertEquals("49750000", lens.trigger(50).toString())
        assertThrows(IllegalArgumentException::class.java) { lens.trigger(0) }
        assertThrows(IllegalArgumentException::class.java) { lens.trigger(10000) }
    }

    @Test fun unverifiableOrInconsistentMatchesCannotGenerateAnExplanation() {
        assertNull(DecisionLens.from(JSONObject()))
        assertNull(DecisionLens.from(receipt().put("verified", false)))
        assertNull(DecisionLens.from(receipt(gap = 1)))
        assertNull(DecisionLens.from(receipt(bought = 0)))
        assertNull(DecisionLens.from(receipt().put("orderMicros", "40000000")))
        assertNull(DecisionLens.from(receipt(close = 49_750_000, action = "HOLD", gap = -100_000)))
        val wrongSize = receipt(close = 49_750_000, action = "BUY", gap = -99_549)
        wrongSize.getJSONArray("observations").getJSONObject(1).put("amountInMicros", "10000000")
        assertNull(DecisionLens.from(wrongSize))
    }
}
