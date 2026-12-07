package com.longtail_split.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SeekerGenesisTest {
    private fun res(name: String) = Json.parseToJsonElement(javaClass.classLoader!!.getResource(name)!!.readText()).jsonObject["result"]!!

    // Fixtures: a real mainnet SGT holder (public chain data captured 07.12.2026).
    @Test fun recognisesARealSeekerGenesisToken() {
        val mints = SeekerGenesis.candidateMints(res("sgt_owner_token_accounts.json"))
        assertEquals(1, mints.size)
        val account = res("sgt_owner_mints.json").jsonObject["value"]!!.jsonArray[0]
        assertTrue(SeekerGenesis.isSgtMint(account))
    }

    @Test fun rejectsLookalikes() {
        val account = res("sgt_owner_mints.json").jsonObject["value"]!!.jsonArray[0]
        val text = account.toString()
        // Same extensions but pointing at another group: not an SGT.
        assertFalse(SeekerGenesis.isSgtMint(Json.parseToJsonElement(text.replace("\"group\":\"${SeekerGenesis.GROUP}\"", "\"group\":\"FakeGroup1111111111111111111111111111111111\""))))
        // Metadata pointer elsewhere: not an SGT.
        assertFalse(SeekerGenesis.isSgtMint(Json.parseToJsonElement(text.replace("\"metadataAddress\":\"${SeekerGenesis.GROUP}\"", "\"metadataAddress\":\"FakeMeta11111111111111111111111111111111111\""))))
        // Owned by the classic token program: not an SGT.
        val wrongOwner = JsonObject(account.jsonObject + ("owner" to JsonPrimitive("TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA")))
        assertFalse(SeekerGenesis.isSgtMint(wrongOwner))
        assertFalse(SeekerGenesis.isSgtMint(null))
    }

    @Test fun ignoresEmptyAccounts() {
        val text = res("sgt_owner_token_accounts.json").toString().replace("\"amount\":\"1\"", "\"amount\":\"0\"")
        assertTrue(SeekerGenesis.candidateMints(Json.parseToJsonElement(text)).isEmpty())
    }
}
