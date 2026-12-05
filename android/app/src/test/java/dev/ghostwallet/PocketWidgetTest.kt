package dev.ghostwallet

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class PocketWidgetTest {
    @Test fun openingIsNeverPresentedAsAClosingResult() {
        val opening = JSONObject().put("gapMicros", "12000")
        val active = JSONObject().put("phase", "running").put("observations", JSONArray().put(opening))
        assertEquals("Your signed match" to "Open for the next valuation", widgetText(active, false))
    }

    @Test fun finalWidgetShowsTheCorrectLeaderAndExactAmount() {
        val close = JSONObject().put("gapMicros", "-10050")
        val ended = JSONObject().put("phase", "ended").put("observations", JSONArray().put(close))
        assertEquals("Last result" to "Ghost B led by 0.01005 USDC", widgetText(ended, false))
        close.put("gapMicros", "0")
        assertEquals("최근 경기 결과" to "무승부", widgetText(ended, true))
    }
}
