package dev.ghostwallet

import android.net.Uri
import android.util.Base64
import com.solana.mobilewalletadapter.clientlib.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigInteger
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

val DEFAULT_SERVICE: String = BuildConfig.JUDGE_SERVICE
private const val DEVNET = "https://api.devnet.solana.com"
private const val MEMO = "MemoSq4gqABAXKb96qnH8TysNcWxMyWCqXgDLGmfcHr"
private const val ABC = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"

fun base58(bytes: ByteArray): String {
    var n = BigInteger(1, bytes)
    val digits = StringBuilder()
    while (n.signum() > 0) {
        val (q, r) = n.divideAndRemainder(BigInteger.valueOf(58))
        digits.append(ABC[r.toInt()])
        n = q
    }
    return "1".repeat(bytes.takeWhile { it == 0.toByte() }.size) + digits.reverse()
}

internal fun decode58(text: String): ByteArray {
    var n = BigInteger.ZERO
    for (c in text) {
        val digit = ABC.indexOf(c)
        require(digit >= 0)
        n = n * BigInteger.valueOf(58) + BigInteger.valueOf(digit.toLong())
    }
    val bytes = n.toByteArray().dropWhile { it == 0.toByte() }.toByteArray()
    return ByteArray(text.takeWhile { it == '1' }.length) + bytes
}

fun serviceUrl(value: String): String {
    val uri = URI(value.trim().trimEnd('/'))
    require(uri.host != null && uri.userInfo == null && uri.query == null && uri.fragment == null)
    require(uri.scheme == "https" || uri.scheme == "http" && uri.host in setOf("localhost","127.0.0.1","10.0.2.2"))
    return uri.toString()
}

internal class ServiceError(val status:Int, val code:String):java.io.IOException("HTTP $status")

suspend fun request(url: String, body: JSONObject? = null, bearer: String? = null, recoverySignature:String?=null): JSONObject = withContext(Dispatchers.IO) {
    val c = URL(url).openConnection() as HttpURLConnection
    try {
        c.connectTimeout = 9000
        c.readTimeout = 12000
        c.instanceFollowRedirects = false
        if (bearer != null) c.setRequestProperty("Authorization","Bearer $bearer")
        if (recoverySignature != null) c.setRequestProperty("Authorization","Signature $recoverySignature")
        if (body != null) {
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        }
        val status = c.responseCode
        if(status !in 200..299) {
            val code=runCatching { c.errorStream?.bufferedReader()?.use { reader ->
                val buffer=CharArray(1024)
                var length=0
                while(length<buffer.size) {
                    val n=reader.read(buffer,length,buffer.size-length)
                    if(n<0) break
                    length+=n
                }
                if(length>0) JSONObject(String(buffer,0,length)).optString("error") else ""
            } }.getOrNull().orEmpty()
            throw ServiceError(status,code)
        }
        JSONObject(c.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
    } finally { c.disconnect() }
}

private suspend fun rpc(endpoint: String, method: String, args: JSONArray): JSONObject {
    val json = request(endpoint, JSONObject().put("jsonrpc","2.0").put("id",1).put("method",method).put("params",args))
    check(!json.has("error")) { json.optJSONObject("error")?.optString("message") ?: "RPC error" }
    return json.getJSONObject("result")
}

class Wallet(private val sender: ActivityResultSender) {
    private val identity = ConnectionIdentity(
        identityUri = Uri.parse("https://"+BuildConfig.LINK_HOST), iconUri = Uri.parse("icon.png"), identityName = "Ghost Wallet"
    )
    private val adapter = MobileWalletAdapter(connectionIdentity = identity).apply { blockchain = Solana.Devnet }
    private val privateAdapter = MobileWalletAdapter(connectionIdentity = identity).apply { blockchain = Solana.Mainnet }

    suspend fun connect(): String = when(val result = adapter.connect(sender)) {
        is TransactionResult.Success -> base58(result.authResult.accounts.first().publicKey)
        is TransactionResult.NoWalletFound -> error("Install an MWA-compatible wallet on this device.")
        is TransactionResult.Failure -> error("Wallet cancelled or unavailable. Your draft is saved.")
    }

    suspend fun disconnect() { adapter.disconnect(sender); adapter.authToken = null }

    /** Authorize and sign in one wallet session, including the account selected in the wallet. */
    suspend fun signPocketMatch(dipBps: Long): JSONObject {
        val result = privateAdapter.transact(sender) { authorization ->
            val key = authorization.accounts.first().publicKey
            val challenge = PocketMatch.create(base58(key), dipBps)
            val bytes = challenge.getString("message").toByteArray(Charsets.UTF_8)
            val signed = signMessagesDetached(arrayOf(bytes), arrayOf(key)).messages.single()
            val signature = Base64.encodeToString(signed.signatures.single(), Base64.NO_WRAP)
            PocketMatch.verifyAndSign(challenge, signature)
        }
        return when (result) {
            is TransactionResult.Success -> requireNotNull(result.successPayload)
            is TransactionResult.NoWalletFound -> throw PocketWalletException(true)
            is TransactionResult.Failure -> throw PocketWalletException(false)
        }
    }

    suspend fun sign(address: String, message: String): String {
        val bytes = message.toByteArray(Charsets.UTF_8)
        val result = adapter.transact(sender) { auth ->
            val key = auth.accounts.first().publicKey
            check(base58(key) == address) { "Wallet account changed" }
            signMessagesDetached(arrayOf(bytes), arrayOf(key)).messages.single().signatures.single()
        }
        return when(result) {
            is TransactionResult.Success -> Base64.encodeToString(requireNotNull(result.successPayload), Base64.NO_WRAP)
            is TransactionResult.NoWalletFound -> error("Install an MWA-compatible wallet.")
            is TransactionResult.Failure -> error("Signature cancelled or unavailable. Your rules are saved.")
        }
    }

    suspend fun submitMemo(address: String, hash: String): String {
        require(hash.matches(Regex("[0-9a-fA-F]{64}")))
        val block = rpc(DEVNET, "getLatestBlockhash", JSONArray().put(JSONObject().put("commitment","confirmed")))
            .getJSONObject("value").getString("blockhash")
        val result = adapter.transact(sender) { auth ->
            val payer = auth.accounts.first().publicKey
            check(base58(payer) == address)
            val data = "ghost-v1:$hash".toByteArray(Charsets.US_ASCII)
            // Legacy transaction: fee payer, Memo program, one instruction, no transfer.
            val message = byteArrayOf(1,0,1,2) + payer + decode58(MEMO) + decode58(block) +
                byteArrayOf(1,1,0,data.size.toByte()) + data
            val unsigned = byteArrayOf(1) + ByteArray(64) + message
            signAndSendTransactions(arrayOf(unsigned)).signatures.single()
        }
        return when(result) {
            is TransactionResult.Success -> base58(requireNotNull(result.successPayload))
            else -> error("Devnet proof cancelled or unavailable. Check your wallet's Devnet SOL.")
        }
    }
}

class PocketWalletException(val missingWallet: Boolean) : Exception()

suspend fun memoStatus(signature: String): String {
    val entries = rpc(DEVNET, "getSignatureStatuses", JSONArray().put(JSONArray().put(signature))
        .put(JSONObject().put("searchTransactionHistory", true))).getJSONArray("value")
    val status = entries.optJSONObject(0) ?: return "pending"
    if (!status.isNull("err")) return "failed"
    return status.optString("confirmationStatus", "pending")
}
