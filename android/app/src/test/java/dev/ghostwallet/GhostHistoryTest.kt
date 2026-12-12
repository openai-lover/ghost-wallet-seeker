package dev.ghostwallet

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class GhostHistoryTest {
    private val id = base58(ByteArray(64) { (it + 1).toByte() })
    private val now = 1_780_000_000_000L
    private fun token(i: Int, mint: String, amount: Long, owner: String = "payer") =
        JSONObject().put("accountIndex", i).put("owner", owner).put("mint", mint)
            .put("uiTokenAmount", JSONObject().put("amount", amount.toString())
                .put("decimals", if (mint == PocketMatch.SOL) 9 else 6))

    // Swap 1 SOL for 75 USDC with 5,000 lamports of network fees and a new token account.
    private fun sale(): JSONObject {
        val keys = JSONArray()
        for (n in 0..3) keys.put(JSONObject().put("pubkey", if (n == 0) "payer" else "account$n").put("signer", n == 0))
        val msg = JSONObject().put("accountKeys", keys)
            .put("instructions", JSONArray().put(JSONObject().put("programId", SaleReplay.JUPITER)))
        val tx = JSONObject().put("signatures", JSONArray().put(id)).put("message", msg)
        val meta = JSONObject().put("err", JSONObject.NULL).put("fee", 5000)
            .put("preBalances", JSONArray().put(2_000_000_000L).put(0).put(0).put(0))
            .put("postBalances", JSONArray().put(997_995_000L).put(2_000_000).put(0).put(0))
            .put("preTokenBalances", JSONArray())
            .put("postTokenBalances", JSONArray().put(token(1, PocketMatch.USDC, 75_000_000L)))
        return JSONObject().put("transaction", tx).put("meta", meta).put("blockTime", now / 1000L)
    }

    @Test fun permitsOnlyPublicMainnetExplorerLinks() {
        assertEquals(id, SaleReplay.txId(" https://solscan.io/tx/$id "))
        assertEquals(id, SaleReplay.txId("https://explorer.solana.com/tx/$id?cluster=mainnet-beta"))
        assertNull(SaleReplay.txId(id))
        assertNull(SaleReplay.txId("https://solscan.io.evil.example/tx/$id"))
        assertNull(SaleReplay.txId("https://solscan.io/tx/$id?cluster=devnet"))
        assertNull(SaleReplay.txId("https://solscan.io/tx/" + base58(ByteArray(32){ 1 })))
    }

    @Test fun excludesFeesAndRentAndSavesOnlyComparisonData() {
        val choice = requireNotNull(SaleReplay.parse(sale(), id, now))
        assertEquals(1_000_000_000L, choice.lamports)
        assertEquals(75_000_000L, choice.cash)
        assertEquals(5000L, choice.fee!!)
        val saved = choice.json().toString()
        assertFalse(saved.contains(id))
        assertFalse(saved.contains("payer"))
        val book = choice.book().step(GhostMark(now + 3000, 80_000_000), now + 3000)
        assertEquals(5_000_000L, book.lines.single { it.id == "hold" }.deltaMicros)
    }

    @Test fun wrappedSolIsCountedOnlyOnce() {
        val tx = sale()
        val meta = tx.getJSONObject("meta")
        meta.getJSONArray("preBalances").put(2, 1_002_000_000L)
        meta.getJSONArray("postBalances").put(2, 2_000_000L).put(0, 1_997_995_000L)
        meta.getJSONArray("preTokenBalances").put(token(2, PocketMatch.SOL, 1_000_000_000L))
        meta.getJSONArray("postTokenBalances").put(token(2, PocketMatch.SOL, 0))
        assertEquals(1_000_000_000L, requireNotNull(SaleReplay.parse(tx, id, now)).lamports)
    }

    @Test fun rejectsFailedMismatchedOrAmbiguousActivity() {
        assertNull(SaleReplay.parse(sale(), "other", now))
        assertNull(SaleReplay.parse(sale(), id, now - 1))
        fun invalid(mutate: (JSONObject) -> Unit) {
            val row = sale()
            mutate(row.getJSONObject("meta"))
            assertNull(SaleReplay.parse(row, id, now))
        }
        invalid { it.put("err", "failed") }
        invalid { it.put("preBalances", JSONArray()) }
        invalid { it.getJSONArray("postTokenBalances").put(token(3, "other", 123L)) }
        invalid { it.getJSONArray("postTokenBalances").getJSONObject(0).put("owner", "other") }
        invalid { it.getJSONArray("postBalances").put(0, 3_000_000_000L) }
        invalid { it.getJSONArray("postTokenBalances").getJSONObject(0).getJSONObject("uiTokenAmount").put("decimals", 8) }
        val tx = sale()
        tx.getJSONObject("transaction").getJSONObject("message").put("instructions", JSONArray())
        assertNull(SaleReplay.parse(tx, id, now))
    }

    @Test fun bundledExampleIsLabelledAndUsesARealQuoteAndLaterMark() {
        val row = JSONObject(File("src/main/assets/market-replay.json").readText())
        val choice = requireNotNull(SaleReplay.fromRecord(row, true))
        val close = requireNotNull(SaleReplay.recordedClose(row, true))
        assertEquals("sample", choice.kind)
        assertEquals(357_318_655L, choice.lamports)
        assertEquals(20_000_000L, choice.cash)
        assertTrue(close.at > choice.at)
        assertNull(SaleReplay.fromRecord(row, false))
        row.getJSONArray("observations").getJSONObject(0).put("amountOutLamports", "1")
        assertNull(SaleReplay.fromRecord(row, true))
    }
}
