package com.longtail_split.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Client for our Cloudflare Worker. The CoinGecko API key stays on the Worker. */
class ProxyApi(private val baseUrl: String) {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    @Serializable data class Attribution(val text: String, val url: String)

    @Serializable data class TokenConfig(
        val symbol: String,
        val name: String,
        val decimals: Int,
        val coingeckoId: String,
        val mint: String? = null,
        val mainnetMint: String,
        val native: Boolean = false,
        val image: String? = null,
        val faucetAmount: Double = 0.0,
    )

    @Serializable data class Config(val cluster: String, val usdcMint: String, val fiats: List<String>, val tokens: List<TokenConfig>, val attribution: Attribution)

    @Serializable data class Price(val fiat: Double? = null, val usd: Double? = null, val change24h: Double? = null, val updatedAt: Long? = null)
    @Serializable data class Prices(val fiat: String, val tokens: Map<String, Price>)

    @Serializable data class Liquidity(val totalReserveUsd: Double, val topPoolReserveUsd: Double, val topPoolName: String? = null, val volume24hUsd: Double, val poolCount: Int)
    @Serializable data class Warning(val code: String, val severity: String, val message: String)

    @Serializable data class Quote(
        val fiat: String,
        val fiatAmount: Double,
        val symbol: String,
        val usdcAmount: Double,
        val usdcRaw: String,
        val valueUsd: Double,
        val tokenAmountMid: Double,
        val tokenAmount: Double,
        val tokenRaw: String,
        val priceImpactPct: Double,
        val slippageBps: Int,
        val fiatPerToken: Double,
        val usdcPriceInFiat: Double,
        val tokenPriceUsd: Double,
        val change24hPct: Double? = null,
        val liquidity: Liquidity? = null,
        val warnings: List<Warning> = emptyList(),
        val blocked: Boolean = false,
        val expiresAt: Long,
        val settlement: String,
    )

    @Serializable data class QuoteResponse(val quote: Quote, val quoteToken: String? = null)
    @Serializable data class PayTx(val transaction: String, val message: String, val feePayer: String? = null)
    @Serializable data class FaucetResponse(val signature: String, val transaction: String? = null)
    @Serializable data class Chart(val points: List<List<Double>>)
    @Serializable data class SeekerStatus(val address: String, val seeker: Boolean)
    @Serializable private data class Error(val error: String)

    class ApiError(message: String, val status: Int) : Exception(message)

    private suspend fun get(path: String): String = call { Http.retrying { Http.request(baseUrl + path) } }
    private suspend fun post(path: String, body: String): String = call { Http.request(baseUrl + path, "POST", body) }

    private suspend fun call(block: suspend () -> String): String = try {
        block()
    } catch (e: HttpException) {
        val msg = runCatching { json.decodeFromString(Error.serializer(), e.message.orEmpty()).error }.getOrNull()
        throw ApiError(msg ?: "Server error (${e.status})", e.status)
    }

    suspend fun config(): Config = json.decodeFromString(Config.serializer(), get("/v1/config"))
    suspend fun prices(fiat: String): Prices = json.decodeFromString(Prices.serializer(), get("/v1/prices?fiat=$fiat"))
    suspend fun chart(symbol: String, fiat: String, days: Int = 1): Chart = json.decodeFromString(Chart.serializer(), get("/v1/chart?symbol=$symbol&fiat=$fiat&days=$days"))
    suspend fun seeker(address: String): SeekerStatus = json.decodeFromString(SeekerStatus.serializer(), get("/v1/seeker/$address"))

    suspend fun quote(fiat: String, fiatAmount: Double, token: String, payer: String, host: String, reference: String, billId: String, seat: Int): QuoteResponse {
        val body = buildJsonObject {
            put("fiat", fiat); put("fiatAmount", fiatAmount); put("token", token); put("payer", payer)
            put("host", host); put("reference", reference); put("billId", billId); put("seat", seat)
        }
        return json.decodeFromString(QuoteResponse.serializer(), post("/v1/quote", body.toString()))
    }

    suspend fun payTx(account: String, quoteToken: String, blockhash: String): PayTx {
        val body = buildJsonObject { put("account", account); put("quoteToken", quoteToken); put("blockhash", blockhash) }
        return json.decodeFromString(PayTx.serializer(), post("/v1/pay-tx", body.toString()))
    }

    suspend fun faucet(account: String, blockhash: String): FaucetResponse {
        val body = buildJsonObject { put("account", account); put("blockhash", blockhash) }
        return json.decodeFromString(FaucetResponse.serializer(), post("/v1/faucet", body.toString()))
    }
}
