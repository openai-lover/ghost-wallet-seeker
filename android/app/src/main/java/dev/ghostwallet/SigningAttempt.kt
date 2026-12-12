package dev.ghostwallet

/** Used on the main thread. A delayed result must never consume a newer request. */
internal class SigningAttempt {
    private var current: Any? = null
    fun begin(): Any? {
        if (current != null) return null
        return Any().also { current = it }
    }
    fun finish(token: Any): Boolean {
        if (current !== token) return false
        current = null
        return true
    }
    fun invalidate() { current = null }
}
