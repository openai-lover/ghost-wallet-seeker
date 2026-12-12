package dev.ghostwallet

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class GhostSocialTest {
    private val host = "ghost-wallet-seeker.vercel.app"

    @Test fun dipLinksContainThresholdOnlyAndRejectUnexpectedFields() {
        for (dip in listOf(1, 50, 300, 9999)) {
            val link = GhostSocial.ruleLink(dip, host)
            assertEquals("https://$host/share/ghost?dip=$dip", link)
            assertEquals(dip, GhostSocial.dipFromUrl(link, host))
        }
        assertNull(GhostSocial.ruleLink(1, "ghost-wallet.invalid"))
        val base = "https://$host/share/ghost?dip="
        for (end in listOf("0","-1","+5","001","10000","1&dip=1","1#extra","%35","50&name=test","", "1.0")) {
            assertNull(GhostSocial.dipFromUrl(base+end,host))
        }
        assertNull(GhostSocial.dipFromUrl(base.replace("https:","http:")+"30",host))
        assertNull(GhostSocial.dipFromUrl(base.replace(host,"$host.test")+"30",host))
        assertNull(GhostSocial.dipFromUrl(null,host))
    }

    @Test fun imageDataDoesNotExposePrivateLabelsOrPersonalPosition() {
        val a = GhostBook.start(GhostMark(1000,100_000_000),1_000_000_000,300)
            .add("do-not-export", 500)
            .step(GhostMark(2000,94_000_000),2000)
            .step(GhostMark(3000,103_400_000),3000)
        val b = a.trade(true,3000)
        val card = publicGhost(a,500)
        assertEquals(card,publicGhost(b,500))
        assertFalse(card.toString().contains("do-not-export"))
        assertTrue(card.entered)
        assertEquals("+10.00%",card.result)
        assertEquals("+3.40%",card.hold)
        assertFalse(bookWidgetText(a,false).toString().contains("do-not-export"))
        assertTrue(bookWidgetText(a,false).first.contains("+10.00%"))
        assertEquals("0.00%", ghostReturn(999999,1000000))
    }

    @Test fun activeMatchWinsAndWeeklyReminderIsNotImmediate() {
        fun row(id: String, phase: String) = JSONObject().put("kind","pocket").put("verified",true).put("id",id).put("phase",phase)
        val ended = row("new", "ended")
        val older = row("old","running").put("nextAt",1000L)
        val invalid = row("ignore","running").put("verified",false)
        assertSame(older,preferredMatch(listOf(invalid,ended,older)))
        assertSame(ended,preferredMatch(listOf(invalid,ended)))
        assertNull(preferredMatch(listOf(invalid)))
        assertTrue(widgetText(older,false).second.startsWith("Check from"))
        assertFalse(weeklyDue(0L, Long.MAX_VALUE))
        assertFalse(weeklyDue(1000L, 1000L))
        assertFalse(weeklyDue(1000L, 1000L + 86400000L))
        assertTrue(weeklyDue(1000L, 1000L + 7L * 86400000))
    }
}
