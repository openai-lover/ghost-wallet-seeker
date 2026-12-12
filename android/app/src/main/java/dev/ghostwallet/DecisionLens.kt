package dev.ghostwallet

import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode
import org.json.JSONObject

/**
 * Read-only explanation of the two prices in a private match. All decisions and
 * valuation use whole micro-USDC and lamports, just like PocketMatch. The common
 * basket cancels exactly because the two ghosts start with a whole number of SOL.
 */
internal class DecisionLens private constructor(
    val open: BigInteger,
    val close: BigInteger?,
    val dipBps: Long,
    private val spent: BigInteger,
    private val boughtA: BigInteger,
    private val boughtB: BigInteger?,
    private val triedToBuy: Boolean
) {
    enum class Action { HOLD, BUY, UNFILLED, NO_QUOTE_RECORDED }
    data class Replay(val action: Action, val gap: BigInteger?)

    /** Lowest six-decimal mark that values the opening fill at its cost or above. */
    val breakEven: BigInteger = (spent * SOL + boughtA - BigInteger.ONE) / boughtA

    /** Highest six-decimal closing price which satisfies the signed dip rule. */
    fun trigger(bps: Long): BigInteger {
        require(bps in 1L..9999L)
        return open * (10000L - bps).toBigInteger() / SCALE
    }

    /** Round toward zero so a move of 0.499999% never looks like a 0.50% dip. */
    val move: String? = close?.let { mark ->
        val delta = mark - open
        val percent = BigDecimal(delta.abs()).movePointRight(2)
            .divide(BigDecimal(open), 4, RoundingMode.DOWN)
        when {
            delta.signum() == 0 -> "0%"
            percent.signum() == 0 -> if (delta.signum() > 0) "↑ <0.0001%" else "↓ <0.0001%"
            else -> (if (delta.signum() > 0) "+" else "−") + percent.stripTrailingZeros().toPlainString() + "%"
        }
    }

    // Only the threshold changes. A missing closing quote cannot be reconstructed
    // from a pool price or a newly fetched quote, even for a what-if comparison.
    fun replay(bps: Long): Replay? {
        val mark = close ?: return null
        val a = boughtA * mark / SOL - spent
        return when {
            mark > trigger(bps) -> Replay(Action.HOLD, a)
            boughtB != null -> Replay(Action.BUY, a - (boughtB * mark / SOL - spent))
            triedToBuy -> Replay(Action.UNFILLED, a)
            else -> Replay(Action.NO_QUOTE_RECORDED, null)
        }
    }

    /** Offer the actual boundary, rather than an arbitrary 'better' strategy. */
    fun choices(): List<Long> {
        val mark = close ?: return emptyList()
        val cutoff = ((open - mark).max(BigInteger.ZERO) * SCALE / open).toLong()
        return listOf(1L, dipBps, cutoff, cutoff + 1L, 100L, 500L)
            .filter { it in 1L..9999L }.distinct().sorted()
    }

    companion object {
        private val SOL = 1_000_000_000L.toBigInteger()
        private val SCALE = 10_000L.toBigInteger()

        /** Incomplete or inconsistent receipts keep the original ledger UI. */
        fun from(row: JSONObject): DecisionLens? = runCatching {
            require(row.optBoolean("verified"))
            val ended = row.getString("phase") == "ended"
            require(ended || row.getString("phase") == "running")
            val events = row.getJSONArray("observations")
            require(events.length() == if (ended) 2 else 1)
            val first = events.getJSONObject(0)
            val last = events.optJSONObject(1)
            val order = row.getString("orderMicros").toBigInteger()
            val bps = row.getLong("thresholdB")
            require(order.signum() > 0 && bps in 1L..9999L)
            fun JSONObject.positive(key: String) = getString(key).toBigInteger().also { require(it.signum() > 0) }
            fun JSONObject.fill(): BigInteger {
                require(positive("amountInMicros") == order)
                return positive("amountOutLamports")
            }
            require(first.getString("actionA") == "BUY" && first.getString("actionB") == "HOLD")
            val b = last?.getString("actionB")
            val lens = DecisionLens(
                first.positive("priceMicros"), last?.positive("priceMicros"), bps, order,
                first.fill(), if (b == "BUY") requireNotNull(last).fill() else null, b == "UNFILLED"
            )
            if (last != null) {
                require(last.getString("actionA") == "HOLD")
                val actual = requireNotNull(lens.replay(bps))
                require(actual.action.name == b && actual.gap == last.getString("gapMicros").toBigInteger())
            }
            lens
        }.getOrNull()
    }
}
