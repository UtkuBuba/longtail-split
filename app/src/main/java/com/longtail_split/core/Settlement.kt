package com.longtail_split.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.math.BigDecimal
import java.math.RoundingMode

/** What the host's phone reads from a confirmed payment transaction. */
data class Settlement(
    val signature: String,
    val usdcRaw: Long,
    val payer: String?,
    // Mint the payer spent (null = SOL, or unknown), and how much.
    val paidMint: String?,
    val paidRaw: Long?,
    val blockTime: Long?,
)

object SettlementParser {
    /**
     * Parses a `getTransaction(jsonParsed)` result. Returns null if the transaction failed or did
     * not credit the host's USDC account.
     */
    fun parse(signature: String, tx: JsonElement?, host: String, usdcMint: String, deskOrFeePayer: String? = null): Settlement? {
        if (tx == null || tx is JsonNull) return null
        val obj = tx.jsonObject
        val meta = obj["meta"]?.takeIf { it !is JsonNull }?.jsonObject ?: return null
        if (meta["err"] != null && meta["err"] !is JsonNull) return null

        fun balances(key: String): List<Triple<String, String, Long>> =
            (meta[key] as? JsonArray).orEmpty().map {
                val b = it.jsonObject
                Triple(
                    b["owner"]?.jsonPrimitive?.content.orEmpty(),
                    b["mint"]?.jsonPrimitive?.content.orEmpty(),
                    b["uiTokenAmount"]!!.jsonObject["amount"]!!.jsonPrimitive.content.toLong(),
                )
            }

        val pre = balances("preTokenBalances")
        val post = balances("postTokenBalances")
        fun amount(list: List<Triple<String, String, Long>>, owner: String, mint: String) =
            list.filter { it.first == owner && it.second == mint }.sumOf { it.third }

        val credited = amount(post, host, usdcMint) - amount(pre, host, usdcMint)
        if (credited <= 0) return null

        val keys = obj["transaction"]?.jsonObject?.get("message")?.jsonObject?.get("accountKeys")?.jsonArray.orEmpty()
        val signers = keys.mapNotNull { k ->
            val o = k as? JsonObject ?: return@mapNotNull null
            if (o["signer"]?.jsonPrimitive?.content == "true") o["pubkey"]?.jsonPrimitive?.content else null
        }
        val feePayer = signers.firstOrNull()
        val payer = signers.firstOrNull { it != host && it != deskOrFeePayer && it != feePayer } ?: signers.firstOrNull { it != host }

        // The token the payer spent: their largest negative balance change.
        var paidMint: String? = null
        var paidRaw: Long? = null
        if (payer != null) {
            val mints = (pre + post).filter { it.first == payer }.map { it.second }.toSet()
            val spent = mints.map { m -> m to (amount(pre, payer, m) - amount(post, payer, m)) }.filter { it.second > 0 }.maxByOrNull { it.second }
            if (spent != null) {
                paidMint = spent.first
                paidRaw = spent.second
            }
        }
        val blockTime = obj["blockTime"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.longOrNull
        return Settlement(signature, credited, payer, paidMint, paidRaw, blockTime)
    }

    /**
     * Whether the USDC received covers the seat, valued at the current CoinGecko rate.
     * Tolerance absorbs the rate moving between the friend's quote and now.
     */
    fun coversSeat(usdcRaw: Long, seatMinor: Long, fiatDecimals: Int, usdcPriceInFiat: Double, tolerancePct: Double = 2.0): Boolean {
        if (usdcPriceInFiat <= 0) return true
        val receivedFiat = BigDecimal.valueOf(usdcRaw).movePointLeft(6).multiply(BigDecimal.valueOf(usdcPriceInFiat))
        val owed = BigDecimal.valueOf(seatMinor).movePointLeft(fiatDecimals)
        val floor = owed.multiply(BigDecimal.valueOf(100.0 - tolerancePct)).divide(BigDecimal.valueOf(100), 8, RoundingMode.HALF_UP)
        return receivedFiat >= floor
    }
}
