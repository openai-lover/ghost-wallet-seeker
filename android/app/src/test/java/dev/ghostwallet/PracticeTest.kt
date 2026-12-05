package dev.ghostwallet

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class PracticeTest {
    private val fixture=File("src/main/assets/engine-golden.json")
    private fun tick(index:Int,price:String,quote:JSONObject?=null)=JSONObject().put("eventId","r$index")
        .put("utc","2026-01-01T00:00:0${index}Z").put("priceMicros",price).apply { if(quote!=null) put("availableQuote",quote) }
    private fun replay(ticks:List<JSONObject>) = JSONObject().put("source","Fixed arithmetic test")
        .put("sourceUrl","https://example.invalid").put("startUtc","test0").put("endUtc","test1")
        .put("observations",JSONArray(ticks))
    @Test fun appUsesServerAccountingVectors() {
        val vectors=JSONObject(fixture.readText()).getJSONArray("ledger")
        for(i in 0 until vectors.length()){
            val v=vectors.getJSONObject(i)
            val q=JSONObject().put("quoteId","fixture").put("amountInMicros",v.getString("input")).put("amountOutLamports",v.getString("output"))
                .put("requestedUtc","2026-01-01T00:00:00.500Z").put("receivedUtc","2026-01-01T00:00:00.800Z").put("expiresUtc","2026-01-01T00:00:02Z")
            val tape=replay(listOf(tick(0,"125000000"),tick(1,"100000000",q),tick(2,v.getString("mark"))))
            val result=practice(tape,2000,4000,v.getLong("input"),v.getLong("sol")+v.getLong("locked"),v.getLong("cash"),"","fixture")
            val rows=result.getJSONArray("observations")
            assertEquals("BUY",rows.getJSONObject(1).getString("actionA"))
            assertEquals(v.getString("valueAfter"),rows.getJSONObject(2).getString("valueAMicros"))
        }
    }
    @Test fun oneAttemptEvenWhenFirstQuoteIsMissing() {
        val q=JSONObject().put("quoteId","late").put("amountInMicros","20000000").put("amountOutLamports","220000000")
        val source=replay(listOf(tick(0,"100000000"),tick(1,"95000000"),tick(2,"100000000"),tick(3,"94990000",q)))
        val events=practice(source,500,1000,20000000,0,400000000,"","test").getJSONArray("observations")
        assertTrue(events.getJSONObject(1).getString("actionA").startsWith("UNFILLED"))
        assertEquals("HOLD",events.getJSONObject(3).getString("actionA"))
        assertEquals("400000000",events.getJSONObject(3).getString("valueAMicros"))
    }
    @Test fun rejectsNegativeAndExcessPrecisionAndSameThreshold() {
        for(triple in listOf(Triple("-2","10","20"), Triple("5","5","20"),Triple("5","10","0.0000001"))) {
            assertTrue(runCatching{checkRules(triple.first,triple.second,triple.third)}.isFailure)
        }
    }
    @Test fun signedComparisonCanonicalizesAcrossSlashes() {
        val x=JSONObject().put("s","a/b").put("z",JSONArray().put(2).put(JSONObject().put("b",3).put("a",1)))
        assertEquals("""{"s":"a/b","z":[2,{"a":1,"b":3}]}""",canonical(x))
    }
    @Test fun sharedThresholdVectors() {
        val vec=JSONObject(fixture.readText()).getJSONArray("crossings")
        for(i in 0 until vec.length()){
            val v=vec.getJSONObject(i)
            assertEquals(v.getBoolean("expected"),crossed(v.getString("open").toBigInteger(),v.getString("previous").toBigInteger(),v.getString("price").toBigInteger(),v.getLong("bps")))
        }
    }
    @Test fun expiredQuoteHasNoFill() {
        val q=JSONObject().put("quoteId","exp").put("amountInMicros","20000000").put("amountOutLamports","100000000")
            .put("requestedUtc","2026-01-01T00:00:00Z").put("receivedUtc","2026-01-01T00:00:01Z").put("expiresUtc","2026-01-01T00:00:02Z")
        assertFalse(eligibleQuote(q,20000000,"2026-01-01T00:00:02Z"))
    }
    @Test fun savedRematchKeepsItsSnapshotAndPeriod() {
        val old=replay(listOf(tick(0,"100000000"),tick(1,"96000000")))
        val newer=JSONObject(old.toString()).put("startUtc","different-recording")
        val match=practice(old,500,1000,20000000,123456789,8000000,"","previous snapshot")
        assertEquals(123456789L to 8000000L,originalBasket(match))
        assertEquals(old.getString("startUtc"),originalTape(match,newer).getString("startUtc"))
        match.remove("sourceTape")
        assertTrue(runCatching{originalTape(match,newer)}.isFailure)
        assertEquals(old,originalTape(match,old))
    }
    @Test fun liveCashUsesAvailableBasketAndPreservesUnknown(){
        fun response(cash:Any?) = JSONObject().put("state",JSONObject().put("ai",JSONObject().put("cash","990000000")
            .put("basket",JSONObject().put("cash",cash))))
        assertEquals("380.250001",aiCash(response("380250001")))
        assertEquals("0",aiCash(response("0")))
        for(unavailable in listOf(null, JSONObject.NULL, "unknown", "-1", "0.2")) assertNull(aiCash(response(unavailable)))
        assertNull(aiCash(null));assertNull(aiCash(JSONObject()))
    }
    @Test fun onlyFinalizedDecisionConflictsSkipTheirRound(){
        assertTrue(skippedRound(ServiceError(409,"late_or_stale_context")))
        assertTrue(skippedRound(ServiceError(409,"decision_already_locked")))
        assertFalse(skippedRound(ServiceError(403,"invalid_ai_token")))
        assertFalse(skippedRound(ServiceError(409,"unknown_error")))
        assertFalse(skippedRound(ServiceError(503,"late_or_stale_context")))
    }
}
