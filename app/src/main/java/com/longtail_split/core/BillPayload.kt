package com.longtail_split.core

import com.funkatronics.encoders.Base58
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * Everything a friend's phone needs to pay a seat, carried in the QR code, the NFC tag and
 * share links. No server keeps bills: the chain is the source of truth for who paid.
 */
@Serializable
data class BillPayload(
    @SerialName("v") val version: Int = 1,
    val id: String,
    val host: String,
    val fiat: String,
    val title: String,
    val seats: List<Seat>,
    @SerialName("hs") val hostSeat: Int? = null,
    val cluster: String,
    val ts: Long,
) {
    @Serializable
    data class Seat(@SerialName("n") val name: String, @SerialName("a") val minor: Long)

    val totalMinor: Long get() = seats.sumOf { it.minor }

    /** Seats friends pay (the host's own seat is settled already). */
    val payableSeats: List<Int> get() = seats.indices.filter { it != hostSeat }

    fun reference(seat: Int): String = SeatReference.derive(id, seat)

    fun toUri(): String = SCHEME_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(json.encodeToString(serializer(), this).toByteArray())

    companion object {
        const val SCHEME = "longtailsplit"
        const val SCHEME_PREFIX = "longtailsplit://bill/"
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

        fun newId(random: SecureRandom = SecureRandom()): String {
            val bytes = ByteArray(12).also(random::nextBytes)
            return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        }

        /** Parses a bill from a QR/NFC/link string. Returns null for anything that is not a valid bill. */
        fun parse(text: String): BillPayload? {
            val trimmed = text.trim()
            val encoded = when {
                trimmed.startsWith(SCHEME_PREFIX) -> trimmed.removePrefix(SCHEME_PREFIX)
                trimmed.contains("/bill/") -> trimmed.substringAfter("/bill/")
                else -> return null
            }.substringBefore('?').substringBefore('#')
            val bill = runCatching {
                json.decodeFromString(serializer(), String(Base64.getUrlDecoder().decode(encoded)))
            }.getOrNull() ?: return null
            return bill.takeIf { it.isValid() }
        }
    }

    fun isValid(): Boolean =
        version == 1 &&
            Regex("^[A-Za-z0-9_-]{8,32}$").matches(id) &&
            runCatching { Base58.decode(host).size == 32 }.getOrDefault(false) &&
            fiat.length in 3..4 &&
            title.length <= 60 &&
            seats.size in 1..Split.MAX_SEATS &&
            seats.all { it.minor > 0 && it.name.length <= 24 } &&
            (hostSeat == null || hostSeat in seats.indices) &&
            payableSeats.isNotEmpty() &&
            cluster in setOf("devnet", "mainnet")
}

/**
 * Solana Pay reference for a seat: sha256("longtail-split" | billId | seatIndex). Derived on
 * both phones so the QR stays small; the proxy puts it on the payment transfer and the host
 * finds the payment with getSignaturesForAddress(reference).
 */
object SeatReference {
    fun derive(billId: String, seat: Int): String {
        require(seat in 0..255)
        val md = MessageDigest.getInstance("SHA-256")
        md.update("longtail-split".toByteArray())
        md.update(billId.toByteArray())
        md.update(byteArrayOf(seat.toByte()))
        return Base58.encodeToString(md.digest())
    }
}
