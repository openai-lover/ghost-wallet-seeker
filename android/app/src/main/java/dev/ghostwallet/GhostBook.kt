package dev.ghostwallet

import android.content.Context
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigInteger
import java.time.Instant
import java.util.Collections

// BigInteger.longValueExact() is only available on Android 12 and later.
internal fun BigInteger.checkedLong(): Long {
    if (bitLength() > 63) throw ArithmeticException("Integer does not fit in a Long")
    return toLong()
}

/** Provider observation time, not local refresh time. Prices are USDC micros per SOL. */
data class GhostMark(val at: Long, val priceMicros: Long, val source: String = "CoinGecko") {
    init {
        require(at > 0 && priceMicros in 1L..1_000_000_000_000L)
        require(source.isNotBlank() && source.length <= 48 && source.none { it.isISOControl() })
    }
    fun freshAt(now: Long): Boolean = at <= now && now - at <= 120_000L
}

/** deltaMicros compares the alternative with the user's paper position at the same mark. */
data class GhostLine(
    val id: String, val name: String, val dipBps: Int?, val valueMicros: Long,
    val deltaMicros: Long, val solLamports: Long, val boughtAt: Long?
)

/**
 * One equal-budget experiment on this device. Dip rules replay the exact samples
 * saved from the start. There is no interpolation or assertion of a real fill.
 * A personal trade always uses the latest fresh observation, never an earlier one.
 */
class GhostBook private constructor(
    samples: List<GhostMark>,
    val budgetMicros: Long,
    private val dips: List<Dip>,
    private val personal: List<Decision>,
    private val soldLamports: Long? = null
) {
    private data class Dip(val name: String, val bps: Int) {
        val id get() = "dip-$bps"
        init {
            require(bps in 1..9999)
            require(name.isNotBlank() && name.length <= 24 && name.none { it.isISOControl() })
        }
    }
    private data class Decision(val index: Int, val buy: Boolean, val chosenAt: Long)

    val marks: List<GhostMark> = Collections.unmodifiableList(ArrayList(samples))
    val open get() = marks.first()
    val latest get() = marks.last()
    val fresh get() = latest.freshAt(System.currentTimeMillis())
    val canTrade get() = fresh && personal.lastOrNull()?.index != marks.lastIndex
    val importedSale get() = soldLamports != null

    init {
        require(marks.isNotEmpty() && budgetMicros in 1_000_000L..1_000_000_000_000L)
        require(dips.size <= 8 && dips.distinctBy { it.bps }.size == dips.size)
        for (i in 1..marks.lastIndex) require(marks[i].at > marks[i-1].at)
        personal.forEachIndexed { i, d ->
            require(d.index in marks.indices && d.buy == (i % 2 == 0))
            require(marks[d.index].freshAt(d.chosenAt))
            if (i > 0) require(d.index > personal[i-1].index && d.chosenAt >= personal[i-1].chosenAt)
        }
        if (soldLamports != null) {
            require(soldLamports > 0 && salePrice(soldLamports, budgetMicros) == open.priceMicros)
        }
    }

    // Carry the unspent fraction after rounding a purchase down to lamports.
    // Marking a new position at its own entry price must not make it lose a micro-USDC.
    private data class Position(
        val lamports: Long, val remainder: BigInteger, val entered: Long?
    ) {
        fun value(mark: GhostMark): Long =
            ((lamports.toBigInteger() * mark.priceMicros.toBigInteger() + remainder) / SCALE).checkedLong()
    }

    private fun cash(amount: Long) = Position(0, amount.toBigInteger() * SCALE, null)
    private fun buy(amount: Long, mark: GhostMark): Position {
        val (units, dust) = (amount.toBigInteger() * SCALE).divideAndRemainder(mark.priceMicros.toBigInteger())
        val sol = units.checkedLong()
        require(sol > 0)
        return Position(sol, dust, mark.at)
    }

    private fun positions(last: Int): List<GhostLine> {
        val mark = marks[last]
        var me = cash(budgetMicros)
        for (decision in personal) {
            if (decision.index > last) break
            val observation = marks[decision.index]
            val amount = me.value(observation)
            me = if (decision.buy) buy(amount, observation) else cash(amount)
        }
        val baseline = me.value(mark)
        fun line(id: String, name: String, p: Position, bps: Int? = null): GhostLine {
            val v = if (id == "hold" && importedSale && last == 0) budgetMicros else p.value(mark)
            return GhostLine(id, name, bps, v, v - baseline, p.lamports, p.entered)
        }
        val hold = soldLamports?.let { Position(it, BigInteger.ZERO, open.at) } ?: buy(budgetMicros, open)
        return buildList {
            add(line("mine", "You", me))
            add(line("hold", if (importedSale) "Never sold" else "Buy & hold", hold))
            add(line("cash", "Stay cash", cash(budgetMicros)))
            for (dip in dips) {
                val threshold = open.priceMicros * (10_000 - dip.bps) / 10_000L
                val hit = (1..last).firstOrNull { marks[it].priceMicros <= threshold }
                val p = if (hit == null) cash(budgetMicros) else buy(budgetMicros, marks[hit])
                add(line(dip.id, dip.name, p, dip.bps))
            }
        }
    }

    val lines: List<GhostLine> = positions(marks.lastIndex)
    val mine: GhostLine get() = lines.first()
    val best: GhostLine = lines.drop(1).maxBy { it.valueMicros }

    // Only use a saved observation at or before the cutoff. A long gap is not a weekly baseline.
    private val weekIndex = marks.indexOfLast { latest.at - it.at >= 7 * DAY }
    val weekStart: GhostMark? = marks.getOrNull(weekIndex)?.takeIf { latest.at - it.at <= 8 * DAY }
    private val previous by lazy { weekStart?.let { positions(weekIndex).associateBy { it.id } } }
    fun weekGain(line: GhostLine): Long? = previous?.get(line.id)?.let { line.valueMicros - it.valueMicros }
    val weekDeltaMicros get() = weekGain(mine)
    val weekBest: GhostLine? get() = if (weekStart == null) null
        else lines.drop(1).maxBy { requireNotNull(weekGain(it)) }

    fun step(mark: GhostMark, now: Long = System.currentTimeMillis()): GhostBook {
        require(mark.at >= latest.at && mark.freshAt(now)) { "Waiting for a newer price" }
        if (mark.at == latest.at) {
            require(mark.priceMicros == latest.priceMicros) { "Conflicting market data" }
            return this
        }
        return GhostBook(marks + mark, budgetMicros, dips, personal, soldLamports)
    }

    fun add(name: String, dipBps: Int): GhostBook {
        require(dips.none { it.bps == dipBps } && dips.size < 8) { "Choose a different dip or remove a ghost" }
        return GhostBook(marks, budgetMicros, dips + Dip(name.trim(), dipBps), personal, soldLamports)
    }

    fun rename(id: String, name: String): GhostBook {
        require(dips.any { it.id == id })
        val changed = dips.map { if (it.id == id) it.copy(name = name.trim()) else it }
        return GhostBook(marks, budgetMicros, changed, personal, soldLamports)
    }

    fun remove(id: String): GhostBook {
        require(dips.any { it.id == id })
        return GhostBook(marks, budgetMicros, dips.filterNot { it.id == id }, personal, soldLamports)
    }

    fun trade(buy: Boolean, now: Long = System.currentTimeMillis()): GhostBook {
        require(latest.freshAt(now) && personal.lastOrNull()?.index != marks.lastIndex) { "Refresh the price first" }
        require(buy == (mine.solLamports == 0L)) { "This choice is already active" }
        val decision = Decision(marks.lastIndex, buy, now)
        return GhostBook(marks, budgetMicros, dips, personal + decision, soldLamports)
    }

    internal fun encode(): String {
        val quotes = JSONArray()
        val rules = JSONArray()
        val orders = JSONArray()
        for (m in marks) quotes.put(JSONArray().put(m.at).put(m.priceMicros).put(m.source))
        for (d in dips) rules.put(JSONArray().put(d.bps).put(d.name))
        for (d in personal) orders.put(JSONArray().put(d.index).put(d.buy).put(d.chosenAt))
        return JSONObject().put("v", 1).put("budget", budgetMicros).put("marks", quotes)
            .put("dips", rules).put("choices", orders).apply {
                if (soldLamports != null) put("sold", soldLamports.toString())
            }.toString()
    }

    fun save(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        synchronized(lock) {
            val saved = prefs.getString(KEY, null)?.let { decode(it) }
            if (saved != null && saved.open == open && saved.budgetMicros == budgetMicros) {
                require(marks.take(saved.marks.size) == saved.marks && personal.take(saved.personal.size) == saved.personal) {
                    "This portfolio has newer choices. Reopen to refresh."
                }
            }
            prefs.edit().putString(KEY, encode()).apply()
        }
        runCatching { PocketWidget.refresh(context) }
    }

    companion object {
        private val SCALE = 1_000_000_000L.toBigInteger()
        private const val DAY = 86_400_000L
        private const val PREFS = "ghost_portfolio"
        private const val KEY = "book_v1"
        private val lock = Any()
        private const val CG = "https://api.coingecko.com/api/v3/simple/price?ids=solana%2Cusd-coin&vs_currencies=usd&include_last_updated_at=true&precision=full"
        private const val POOL = "https://api.geckoterminal.com/api/v2/networks/solana/pools/Czfq3xZZDmsdGdUyrNLtRhGc47cXcZtLG4crryfu44zE/trades?trade_volume_in_usd_greater_than=10"

        fun start(mark: GhostMark, budgetMicros: Long = 1_000_000_000L, dipBps: Int = 300): GhostBook =
            fromHistory(listOf(mark), budgetMicros, dipBps)

        fun fromHistory(marks: List<GhostMark>, budgetMicros: Long = 1_000_000_000L, dipBps: Int = 300): GhostBook {
            require(marks.isNotEmpty() && marks.last().at <= System.currentTimeMillis())
            return GhostBook(marks, budgetMicros, listOf(Dip("Dip hunter", dipBps)), emptyList())
        }

        /** Import only market observations. No signature, wallet details or personal decisions are copied. */
        fun fromMatch(match: JSONObject, budgetMicros: Long = 1_000_000_000L, dipBps: Int = 300): GhostBook {
            require(match.getString("kind") == "pocket" && match.getBoolean("verified") && match.getString("phase") == "ended")
            val rows = match.getJSONArray("observations")
            require(rows.length() == 2)
            val samples = List(2) { i ->
                val row = rows.getJSONObject(i)
                val source = when (row.getString("marketSource")) {
                    "coingecko" -> "CoinGecko"
                    "geckoterminal" -> "GeckoTerminal"
                    else -> throw IllegalArgumentException("Unknown market source")
                }
                GhostMark(Instant.parse(row.getString("observedUtc")).toEpochMilli(), row.getLong("priceMicros"), source)
            }
            require(samples[0].source == samples[1].source)
            return fromHistory(samples, budgetMicros, dipBps)
        }

        private fun salePrice(sol: Long, cash: Long): Long =
            (cash.toBigInteger() * SCALE / sol.toBigInteger()).checkedLong()

        fun fromSale(solLamports: Long, receivedMicros: Long, at: Long, dipBps: Int = 300, source: String = "Solana sale"): GhostBook {
            require(solLamports > 0 && at <= System.currentTimeMillis())
            val mark = GhostMark(at, salePrice(solLamports, receivedMicros), source)
            return GhostBook(listOf(mark), receivedMicros, listOf(Dip("Dip hunter", dipBps)), emptyList(), solLamports)
        }

        fun valueMicros(solLamports: Long, priceMicros: Long): Long {
            require(solLamports >= 0 && priceMicros > 0)
            return (solLamports.toBigInteger() * priceMicros.toBigInteger() / SCALE).checkedLong()
        }

        fun load(context: Context): GhostBook? {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            return prefs.getString(KEY, null)?.let { runCatching { decode(it) }.getOrNull() }
        }

        internal fun decode(raw: String): GhostBook {
            val state = JSONObject(raw)
            require(state.getInt("v") == 1)
            val quotes = state.getJSONArray("marks")
            val rules = state.getJSONArray("dips")
            val orders = state.getJSONArray("choices")
            val marks = List(quotes.length()) { i ->
                val row = quotes.getJSONArray(i)
                GhostMark(row.getLong(0), row.getLong(1), row.getString(2))
            }
            val dips = List(rules.length()) { i ->
                val row = rules.getJSONArray(i)
                Dip(row.getString(1), row.getInt(0))
            }
            val decisions = List(orders.length()) { i ->
                val row = orders.getJSONArray(i)
                Decision(row.getInt(0), row.getBoolean(1), row.getLong(2))
            }
            return GhostBook(marks, state.getLong("budget"), dips, decisions,
                if (state.has("sold")) state.getString("sold").toLong() else null)
        }

        suspend fun spot(): GhostMark = fetchSpot(System::currentTimeMillis) { request(it) }

        internal suspend fun fetchSpot(now: () -> Long, fetch: suspend (String) -> JSONObject): GhostMark {
            val started = now()
            try {
                val data = fetch(CG)
                val received = now()
                val ratio = PocketMatch.crossCheck(data, null, started, received)
                if (ratio.optString("status") == "primary") {
                    val observed = Instant.parse(ratio.getString("observedUtc")).toEpochMilli()
                    return GhostMark(observed, ratio.getLong("priceMicros"))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // A public CoinGecko rate limit can still leave a fresh pool trade available.
            }
            val trade = PocketMatch.latestTrade(fetch(POOL)) ?: error("No recent SOL/USDC trade")
            return GhostMark(trade.observed, trade.mark, "GeckoTerminal").also {
                require(it.freshAt(now())) { "Waiting for a newer price" }
            }
        }
    }
}
