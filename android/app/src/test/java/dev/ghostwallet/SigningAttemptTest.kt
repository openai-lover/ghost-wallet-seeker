package dev.ghostwallet

import org.junit.Assert.*
import org.junit.Test

class SigningAttemptTest {
    @Test fun oneTapOneResult() {
        val gate = SigningAttempt()
        val token = gate.begin()!!
        assertNull(gate.begin())
        assertTrue(gate.finish(token))
        assertFalse(gate.finish(token))
    }
    @Test fun cancelAndRetryIgnoresOldResultAndOldTimer() {
        val gate = SigningAttempt()
        val old = gate.begin()!!
        gate.invalidate()
        val fresh = gate.begin()!!
        assertFalse(gate.finish(old))
        assertNull(gate.begin())
        assertTrue(gate.finish(fresh))
        assertFalse(gate.finish(old))
    }
    @Test fun expiredRequestCannotArchiveOnReturn() {
        val gate = SigningAttempt()
        val old = gate.begin()!!
        assertTrue(gate.finish(old))
        assertFalse(gate.finish(old))
        assertNotNull(gate.begin())
    }
}
