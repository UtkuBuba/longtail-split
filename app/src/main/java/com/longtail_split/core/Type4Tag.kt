package com.longtail_split.core

/**
 * NFC Forum Type 4 Tag emulation (read-only) serving one NDEF URI record. The host phone runs
 * this behind Android Host Card Emulation, so a friend's phone reads the bill link just like
 * a sticker tag, and Android opens Longtail Split on it directly (NDEF_DISCOVERED).
 */
class Type4Tag(ndefMessage: ByteArray) {
    private val ndefFile: ByteArray = byteArrayOf((ndefMessage.size shr 8).toByte(), ndefMessage.size.toByte()) + ndefMessage
    private var selected: ByteArray? = null
    private var appSelected = false

    init {
        require(ndefMessage.size <= MAX_NDEF) { "NDEF message too large" }
    }

    fun process(apdu: ByteArray): ByteArray {
        if (apdu.size < 4) return SW_WRONG_LENGTH
        val ins = apdu[1]
        val p1 = apdu[2].toInt() and 0xff
        val p2 = apdu[3].toInt() and 0xff
        return when (ins) {
            INS_SELECT -> select(apdu, p1)
            INS_READ_BINARY -> read(apdu, (p1 shl 8) or p2)
            else -> SW_INS_NOT_SUPPORTED
        }
    }

    private fun select(apdu: ByteArray, p1: Int): ByteArray {
        if (apdu.size < 5) return SW_WRONG_LENGTH
        val lc = apdu[4].toInt() and 0xff
        if (apdu.size < 5 + lc) return SW_WRONG_LENGTH
        val data = apdu.copyOfRange(5, 5 + lc)
        return when {
            p1 == 0x04 && data.contentEquals(NDEF_AID) -> {
                appSelected = true
                selected = null
                SW_OK
            }
            p1 == 0x00 && appSelected && data.contentEquals(CC_FILE_ID) -> { selected = CC; SW_OK }
            p1 == 0x00 && appSelected && data.contentEquals(NDEF_FILE_ID) -> { selected = ndefFile; SW_OK }
            else -> SW_FILE_NOT_FOUND
        }
    }

    private fun read(apdu: ByteArray, offset: Int): ByteArray {
        val file = selected ?: return SW_FILE_NOT_FOUND
        val le = if (apdu.size >= 5) (apdu[4].toInt() and 0xff).let { if (it == 0) 256 else it } else 256
        if (offset > file.size) return SW_WRONG_P1P2
        val end = minOf(file.size, offset + le)
        return file.copyOfRange(offset, end) + SW_OK
    }

    companion object {
        const val MAX_NDEF = 0x0FFE
        private const val INS_SELECT: Byte = 0xA4.toByte()
        private const val INS_READ_BINARY: Byte = 0xB0.toByte()
        val NDEF_AID = hex("D2760000850101")
        private val CC_FILE_ID = hex("E103")
        private val NDEF_FILE_ID = hex("E104")
        // Capability container: v2.0, MLe 0x00FF, MLc 0x00FF, NDEF file E104 of MAX_NDEF+2 bytes, read-only.
        val CC: ByteArray = hex("000F20" + "00FF" + "00FF" + "0406" + "E104" + "1000" + "00" + "FF")
        val SW_OK = hex("9000")
        val SW_FILE_NOT_FOUND = hex("6A82")
        val SW_WRONG_LENGTH = hex("6700")
        val SW_WRONG_P1P2 = hex("6B00")
        val SW_INS_NOT_SUPPORTED = hex("6D00")

        fun hex(s: String): ByteArray = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }
}

/** Minimal NDEF encoding for a single URI record (no Android classes, so it is unit-tested). */
object Ndef {
    fun uriRecord(uri: String): ByteArray {
        val payload = byteArrayOf(0x00) + uri.toByteArray(Charsets.UTF_8) // 0x00 = no URI prefix abbreviation
        val type = byteArrayOf('U'.code.toByte())
        val short = payload.size < 256
        // MB | ME | (SR) | TNF=0x01 (well-known)
        val header = (0x80 or 0x40 or (if (short) 0x10 else 0) or 0x01).toByte()
        val length = if (short) byteArrayOf(payload.size.toByte()) else byteArrayOf(
            (payload.size ushr 24).toByte(), (payload.size ushr 16).toByte(), (payload.size ushr 8).toByte(), payload.size.toByte(),
        )
        return byteArrayOf(header, type.size.toByte()) + length + type + payload
    }

    /** Parses the URI back out of a single-record message (used by tests and the reader). */
    fun parseUri(message: ByteArray): String? {
        if (message.size < 4) return null
        val header = message[0].toInt()
        if (header and 0x07 != 0x01) return null
        val short = header and 0x10 != 0
        val typeLen = message[1].toInt() and 0xff
        var i = 2
        val payloadLen = if (short) (message[i++].toInt() and 0xff) else {
            val l = ((message[i].toInt() and 0xff) shl 24) or ((message[i + 1].toInt() and 0xff) shl 16) or ((message[i + 2].toInt() and 0xff) shl 8) or (message[i + 3].toInt() and 0xff)
            i += 4
            l
        }
        val idLen = if (header and 0x08 != 0) message[i++].toInt() and 0xff else 0
        val type = message.copyOfRange(i, i + typeLen)
        i += typeLen + idLen
        if (!type.contentEquals(byteArrayOf('U'.code.toByte())) || i + payloadLen > message.size) return null
        val payload = message.copyOfRange(i, i + payloadLen)
        val prefix = URI_PREFIXES.getOrElse(payload[0].toInt() and 0xff) { "" }
        return prefix + String(payload, 1, payload.size - 1, Charsets.UTF_8)
    }

    private val URI_PREFIXES = listOf("", "http://www.", "https://www.", "http://", "https://")
}
