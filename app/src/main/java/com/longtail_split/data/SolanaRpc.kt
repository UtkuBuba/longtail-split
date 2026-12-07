package com.longtail_split.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put

/** Plain JSON-RPC to a Solana cluster, read straight from the phone. */
class SolanaRpc(private val url: String) {
    class RpcError(message: String) : Exception(message)

    private var id = 0

    private suspend fun call(method: String, params: JsonArray): JsonElement {
        val body = buildJsonObject {
            put("jsonrpc", "2.0"); put("id", ++id); put("method", method); put("params", params)
        }.toString()
        val res = Http.retrying { Json.parseToJsonElement(Http.request(url, "POST", body)).jsonObject }
        res["error"]?.takeIf { it !is JsonNull }?.let { throw RpcError(it.jsonObject["message"]?.jsonPrimitive?.content ?: it.toString()) }
        return res["result"] ?: JsonNull
    }

    private fun cfg(vararg pairs: Pair<String, Any>) = buildJsonObject {
        for ((k, v) in pairs) when (v) {
            is String -> put(k, v)
            is Number -> put(k, v)
            is Boolean -> put(k, v)
            is JsonElement -> put(k, v)
        }
    }

    suspend fun latestBlockhash(): String =
        call("getLatestBlockhash", buildJsonArray { add(cfg("commitment" to "confirmed")) }).jsonObject["value"]!!.jsonObject["blockhash"]!!.jsonPrimitive.content

    suspend fun sendTransaction(base64: String): String =
        call("sendTransaction", buildJsonArray { add(JsonPrimitive(base64)); add(cfg("encoding" to "base64", "preflightCommitment" to "confirmed")) }).jsonPrimitive.content

    /** "confirmed"/"finalized", "failed", or null while unknown. */
    suspend fun signatureStatus(signature: String): String? {
        val v = call("getSignatureStatuses", buildJsonArray { add(buildJsonArray { add(JsonPrimitive(signature)) }); add(cfg("searchTransactionHistory" to true)) })
            .jsonObject["value"]!!.jsonArray.firstOrNull()
        if (v == null || v is JsonNull) return null
        val o = v.jsonObject
        if (o["err"] != null && o["err"] !is JsonNull) return "failed"
        return o["confirmationStatus"]?.jsonPrimitive?.content
    }

    data class SigInfo(val signature: String, val failed: Boolean, val blockTime: Long?)

    suspend fun signaturesForAddress(address: String, limit: Int = 10): List<SigInfo> =
        call("getSignaturesForAddress", buildJsonArray { add(JsonPrimitive(address)); add(cfg("limit" to limit, "commitment" to "confirmed")) })
            .jsonArray.map {
                val o = it.jsonObject
                SigInfo(o["signature"]!!.jsonPrimitive.content, o["err"] != null && o["err"] !is JsonNull, (o["blockTime"] as? JsonPrimitive)?.let { p -> runCatching { p.long }.getOrNull() })
            }

    suspend fun transaction(signature: String): JsonElement =
        call("getTransaction", buildJsonArray { add(JsonPrimitive(signature)); add(cfg("encoding" to "jsonParsed", "commitment" to "confirmed", "maxSupportedTransactionVersion" to 0)) })

    suspend fun solBalanceLamports(owner: String): Long =
        call("getBalance", buildJsonArray { add(JsonPrimitive(owner)); add(cfg("commitment" to "confirmed")) }).jsonObject["value"]!!.jsonPrimitive.long

    /** mint -> raw amount, for classic SPL token accounts owned by [owner]. */
    suspend fun tokenBalances(owner: String): Map<String, Long> {
        val r = call(
            "getTokenAccountsByOwner",
            buildJsonArray {
                add(JsonPrimitive(owner))
                add(cfg("programId" to "TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA"))
                add(cfg("encoding" to "jsonParsed", "commitment" to "confirmed"))
            },
        )
        val out = mutableMapOf<String, Long>()
        for (acc in r.jsonObject["value"]!!.jsonArray) {
            val info = (acc.jsonObject["account"]!!.jsonObject["data"]!!.jsonObject["parsed"] as JsonObject)["info"]!!.jsonObject
            val mint = info["mint"]!!.jsonPrimitive.content
            val amount = info["tokenAmount"]!!.jsonObject["amount"]!!.jsonPrimitive.content.toLong()
            out[mint] = (out[mint] ?: 0) + amount
        }
        return out
    }

    /** Token-2022 accounts (jsonParsed), used for the Seeker Genesis Token check. */
    suspend fun token2022Accounts(owner: String): JsonElement = call(
        "getTokenAccountsByOwner",
        buildJsonArray {
            add(JsonPrimitive(owner))
            add(cfg("programId" to "TokenzQdBNbLqP5VEhdkAS6EPFLC1PHnBqCXEpPxuEb"))
            add(cfg("encoding" to "jsonParsed", "commitment" to "confirmed"))
        },
    )

    suspend fun multipleAccounts(addresses: List<String>): JsonElement = call(
        "getMultipleAccounts",
        buildJsonArray {
            add(buildJsonArray { addresses.forEach { add(JsonPrimitive(it)) } })
            add(cfg("encoding" to "jsonParsed", "commitment" to "confirmed"))
        },
    )

    companion object {
        val MAINNET = SolanaRpc("https://api.mainnet-beta.solana.com")

        fun forCluster(cluster: String) = SolanaRpc(if (cluster == "mainnet") "https://api.mainnet-beta.solana.com" else "https://api.devnet.solana.com")
    }
}
