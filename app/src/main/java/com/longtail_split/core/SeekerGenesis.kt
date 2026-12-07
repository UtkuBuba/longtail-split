package com.longtail_split.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Seeker Genesis Token check, done on the payer's phone against mainnet: does the address a
 * payment goes to hold an SGT? Same rule as @solana-mobile/skr-genesis-token: a Token-2022 mint
 * is an SGT only if its TokenGroupMember group AND its MetadataPointer both point at the SGT
 * group mint. Zero balances don't count; frozen accounts do (SGTs are held frozen).
 */
object SeekerGenesis {
    const val GROUP = "GT22s89nU4iWFkNXj1Bw6uYhJJWDRPpShHt4Bk8f99Te"
    const val TOKEN_2022 = "TokenzQdBNbLqP5VEhdkAS6EPFLC1PHnBqCXEpPxuEb"

    /** Mints of non-empty, 0-decimal Token-2022 accounts from a getTokenAccountsByOwner(jsonParsed) result. */
    fun candidateMints(tokenAccounts: JsonElement): List<String> =
        (tokenAccounts.jsonObject["value"] as? JsonArray).orEmpty().mapNotNull { a ->
            val info = parsedInfo(a.jsonObject["account"]) ?: return@mapNotNull null
            val amount = info["tokenAmount"]?.jsonObject ?: return@mapNotNull null
            val raw = amount["amount"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0
            val decimals = amount["decimals"]?.jsonPrimitive?.content?.toIntOrNull() ?: -1
            if (raw > 0 && decimals == 0) info["mint"]?.jsonPrimitive?.content else null
        }.distinct()

    /** True if a mint account from getMultipleAccounts(jsonParsed) is a Seeker Genesis Token. */
    fun isSgtMint(account: JsonElement?): Boolean {
        if (account == null || account is JsonNull) return false
        if (account.jsonObject["owner"]?.jsonPrimitive?.content != TOKEN_2022) return false
        val info = parsedInfo(account) ?: return false
        val ext = (info["extensions"] as? JsonArray).orEmpty().associate { e ->
            val o = e.jsonObject
            o["extension"]?.jsonPrimitive?.content to (o["state"] as? JsonObject)
        }
        val group = ext["tokenGroupMember"]?.get("group")?.jsonPrimitive?.content
        val member = ext["tokenGroupMember"]?.get("memberNumber")
        val metadata = ext["metadataPointer"]?.get("metadataAddress")?.jsonPrimitive?.content
        return group == GROUP && metadata == GROUP && member != null && member !is JsonNull
    }

    private fun parsedInfo(account: JsonElement?): JsonObject? {
        val data = (account as? JsonObject)?.get("data") as? JsonObject ?: return null
        return (data["parsed"] as? JsonObject)?.get("info") as? JsonObject
    }
}
