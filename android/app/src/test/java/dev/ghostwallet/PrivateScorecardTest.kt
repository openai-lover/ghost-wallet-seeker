package dev.ghostwallet

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PrivateScorecardTest {
    private fun finish(id: String, price: Long, difference: Long, action: String = "HOLD"): JSONObject {
        val a = JSONObject().put("priceMicros", "50000000").put("actionA","BUY").put("actionB","HOLD")
          .put("amountInMicros","20000000").put("amountOutLamports","400000000")
        val b = JSONObject().put("priceMicros",price.toString()).put("actionA","HOLD")
          .put("actionB",action).put("gapMicros",difference.toString())
        return JSONObject().put("id",id).put("verified",true).put("signature","fixture")
          .put("kind","pocket").put("thresholdB",50L).put("phase","ended")
          .put("orderMicros","20000000").put("observations",JSONArray().put(a).put(b))
    }

    @Test fun winsTiesAndUnfilledAreSeparate() {
        val matches = listOf(finish("a",50_010_000,4000),finish("b",49_990_000,-4000),
            finish("t",50_000_000,0),finish("u",49_750_000,-100000,"UNFILLED"))
        val summary = privateFinishes(matches)
        assertEquals(listOf(1,-1,0,-1),summary.map { it.lead })
        assertEquals(listOf("u"),summary.filter { it.missed }.map { it.id })
        assertFalse(summary.any { it.filled })
    }

    @Test fun ignoreReplaysUnverifiedMalformedAndUnfinishedRaces() {
        val rows = listOf(finish("r",50_000_000,0).put("kind","replay"),
            finish("f",50_000_000,0).put("verified",false),
            finish("s",50_000_000,0).put("signature",""),
            finish("x",50_000_000,1200), finish("y",50_000_000,0).put("phase","running"),
            JSONObject())
        assertTrue(privateFinishes(rows).isEmpty())
    }

    @Test fun oneIdCountsOnceAndKeepsArchiveOrder() {
        val a=finish("new",50_000_000,0)
        val b=finish("old",50_010_000,4000)
        assertEquals(listOf("new","old"),privateFinishes(listOf(a,b,a)).map { it.id })
    }
}
