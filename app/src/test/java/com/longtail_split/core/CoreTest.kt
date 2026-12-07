package com.longtail_split.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.util.Locale

class SplitTest {
    @Test fun equalSplitSumsExactlyAndSpreadsRemainder() {
        val s = Split.equal(100_00, listOf("A", "B", "C"))
        assertEquals(listOf(33_34L, 33_33L, 33_33L), s.map { it.minor })
        assertEquals(100_00L, s.sumOf { it.minor })
    }

    @Test fun equalSplitManyRemainders() {
        for (total in listOf(1L, 7L, 99_999L, 1_234_567L)) for (n in 1..12) {
            val s = Split.equal(total.coerceAtLeast(n.toLong()), (1..n).map { "P$it" })
            assertEquals(total.coerceAtLeast(n.toLong()), s.sumOf { it.minor })
            assertTrue(s.maxOf { it.minor } - s.minOf { it.minor } <= 1)
        }
    }

    @Test fun tipRoundsHalfUp() {
        assertEquals(1_320_00L, Split.withTip(1_200_00, 10))
        assertEquals(1_15L, Split.withTip(1_00, 15))
        assertEquals(10_01L, Split.withTip(9_53, 5)) // 10.0065 -> 10.01
    }

    @Test fun weightedSplitUsesLargestRemainder() {
        val s = Split.weighted(100_00, listOf("A", "B", "C"), listOf(1, 1, 1))
        assertEquals(100_00L, s.sumOf { it.minor })
        val w = Split.weighted(1_000_00, listOf("Steak", "Salad", "Soup"), listOf(450, 220, 130))
        assertEquals(listOf(562_50L, 275_00L, 162_50L), w.map { it.minor })
        val odd = Split.weighted(10, listOf("A", "B", "C"), listOf(1, 1, 1))
        assertEquals(10L, odd.sumOf { it.minor })
    }

    @Test(expected = IllegalArgumentException::class) fun rejectsTooManySeats() {
        Split.equal(100, (1..13).map { "P$it" })
    }
}

class FiatTest {
    @Test fun parsesCommaAndDotAndRejectsGarbage() {
        assertEquals(1_250_50L, Fiat.parse("1250,50", "czk"))
        assertEquals(1_250_50L, Fiat.parse(" 1 250.50 ", "eur"))
        assertEquals(1500L, Fiat.parse("1500", "jpy"))
        assertEquals(1501L, Fiat.parse("1500.5", "jpy"))
        assertNull(Fiat.parse("", "czk"))
        assertNull(Fiat.parse("-5", "czk"))
        assertNull(Fiat.parse("1.2.3", "czk"))
        assertNull(Fiat.parse("abc", "czk"))
    }

    @Test fun formatsWithCurrency() {
        val s = Fiat.format(1_250_50, "czk", Locale.forLanguageTag("cs-CZ"))
        assertTrue(s, s.contains("1") && s.contains("250,50") && s.contains("Kč"))
        assertEquals("€12.30", Fiat.format(12_30, "eur", Locale.US))
        assertEquals(BigDecimal("12.30"), Fiat.toMajor(12_30, "eur"))
    }
}

class BillPayloadTest {
    private val host = "3aSAgMe8JgyQrWxE5jKtq5m3TtXzCcQWZFQpDv9wL2LR"
    private val bill = BillPayload(
        id = "testBill1234", host = host, fiat = "czk", title = "Lokál dinner",
        seats = listOf(BillPayload.Seat("You", 300_00), BillPayload.Seat("Ana", 300_00), BillPayload.Seat("Ben", 300_00), BillPayload.Seat("Cem", 300_00)),
        hostSeat = 0, cluster = "devnet", ts = 1_796_600_000_000,
    )

    @Test fun roundTripsThroughUri() {
        val uri = bill.toUri()
        assertTrue(uri.startsWith("longtailsplit://bill/"))
        assertEquals(bill, BillPayload.parse(uri))
        assertEquals(bill, BillPayload.parse("https://example.org/bill/${uri.removePrefix("longtailsplit://bill/")}"))
        assertTrue("QR stays small: ${uri.length}", uri.length < 400)
        assertEquals(1_200_00L, BillPayload.parse(uri)!!.totalMinor)
        assertEquals(listOf(1, 2, 3), bill.payableSeats)
    }

    @Test fun rejectsInvalidBills() {
        assertNull(BillPayload.parse("https://example.org"))
        assertNull(BillPayload.parse("longtailsplit://bill/!!!"))
        assertNull(BillPayload.parse(bill.copy(host = "not-a-key").toUri()))
        assertNull(BillPayload.parse(bill.copy(seats = listOf(BillPayload.Seat("X", 0))).toUri()))
        assertNull(BillPayload.parse(bill.copy(seats = listOf(BillPayload.Seat("Me", 10)), hostSeat = 0).toUri()))
        assertNull(BillPayload.parse(bill.copy(cluster = "testnet").toUri()))
    }

    @Test fun newIdsMatchProxyFormat() {
        val id = BillPayload.newId()
        assertTrue(Regex("^[A-Za-z0-9_-]{8,32}$").matches(id))
    }

    @Test fun seatReferenceMatchesProxyDerivation() {
        // Vectors computed with the proxy's TypeScript (node:crypto + @solana/kit).
        assertEquals("DdPexcixs2faeM8Ht1LQfTJ1HvzaAqSdnZS7ezC3sx9s", SeatReference.derive("testBill1234", 0))
        assertEquals("55NXKFWU6k6JBb2bhUDYTLhUu1qwdx5MxmQSoNpTdmr6", SeatReference.derive("testBill1234", 2))
        assertEquals("G6bUxZRfRDCkhQLzQFrKiSnXgy6JpNLmjcs9GTExXqPo", bill.copy(id = "e2emxcsr26z").reference(1))
    }
}

class SettlementTest {
    private val txJson = Json.parseToJsonElement(javaClass.classLoader!!.getResource("skr_payment_tx.json")!!.readText()).jsonObject["result"]
    private val usdc = "9i1u5Pmhiuk4FZUah3vusxXwsLJkZJVQrGhQnKbn7bep"
    private val host = "3aSAgMe8JgyQrWxE5jKtq5m3TtXzCcQWZFQpDv9wL2LR"

    @Test fun parsesRealDevnetDeskPayment() {
        val s = SettlementParser.parse("sig", txJson, host, usdc)
        assertNotNull(s)
        s!!
        assertEquals(13_303_770L, s.usdcRaw)
        assertEquals("H2axDY9B8MENNYjvAu8J4fGEiW6NqoqTb8xfDQXT4NXU", s.payer)
        assertEquals("3B795xUCUAPviJxrsgmxeNisgaVBSTNtxpi9bJLyCEPe", s.paidMint) // devnet SKR
        assertEquals(1_640_093_588L, s.paidRaw)
    }

    @Test fun ignoresTransactionsThatDidNotPayTheHost() {
        assertNull(SettlementParser.parse("sig", txJson, "AYRVKEizDNqKRPrC7NTKgDX8fH5EGmPB3nbYqsLfAWQg", usdc))
        assertNull(SettlementParser.parse("sig", txJson, host, "OtherMint111111111111111111111111111111111"))
        assertNull(SettlementParser.parse("sig", null, host, usdc))
    }

    @Test fun coverageCheckUsesCurrentRateWithTolerance() {
        // 300 CZK seat, received 13.30377 USDC, 1 USDC = 22.55 CZK -> 300.00 CZK
        assertTrue(SettlementParser.coversSeat(13_303_770, 300_00, 2, 22.55))
        // Rate moved 1.5% against the host: still fine
        assertTrue(SettlementParser.coversSeat(13_303_770, 300_00, 2, 22.55 * 0.985))
        // Paid only half
        assertFalse(SettlementParser.coversSeat(6_650_000, 300_00, 2, 22.55))
    }
}

class Type4TagTest {
    private fun hex(s: String) = Type4Tag.hex(s.replace(" ", ""))
    private val uri = BillPayload(
        id = "testBill1234", host = "3aSAgMe8JgyQrWxE5jKtq5m3TtXzCcQWZFQpDv9wL2LR", fiat = "czk", title = "Dinner",
        seats = (1..8).map { BillPayload.Seat("Person $it", 150_00) }, hostSeat = 0, cluster = "devnet", ts = 1,
    ).toUri()

    @Test fun ndefUriRecordRoundTrips() {
        assertEquals(uri, Ndef.parseUri(Ndef.uriRecord(uri)))
        assertEquals("longtailsplit://bill/x", Ndef.parseUri(Ndef.uriRecord("longtailsplit://bill/x")))
        assertTrue(uri.length > 255) // exercises the long-record form
    }

    @Test fun servesNdefLikeAType4Tag() {
        val message = Ndef.uriRecord(uri)
        val tag = Type4Tag(message)
        // A reader must select the NDEF application first.
        assertTrue(tag.process(hex("00A4000C02E103")).contentEquals(Type4Tag.SW_FILE_NOT_FOUND))
        assertTrue(tag.process(hex("00A4040007D276000085010100")).contentEquals(Type4Tag.SW_OK))
        assertTrue(tag.process(hex("00A4000C02E103")).contentEquals(Type4Tag.SW_OK))
        val cc = tag.process(hex("00B000000F"))
        assertTrue(cc.copyOfRange(0, 15).contentEquals(Type4Tag.CC))
        assertTrue(tag.process(hex("00A4000C02E104")).contentEquals(Type4Tag.SW_OK))
        val nlen = tag.process(hex("00B0000002"))
        val len = ((nlen[0].toInt() and 0xff) shl 8) or (nlen[1].toInt() and 0xff)
        assertEquals(message.size, len)
        // Read the message in chunks like Android's reader does.
        val out = java.io.ByteArrayOutputStream()
        var off = 2
        while (off < len + 2) {
            val chunk = minOf(0xFB, len + 2 - off)
            val r = tag.process(byteArrayOf(0x00, 0xB0.toByte(), (off shr 8).toByte(), off.toByte(), chunk.toByte()))
            assertTrue(r.copyOfRange(r.size - 2, r.size).contentEquals(Type4Tag.SW_OK))
            out.write(r, 0, r.size - 2)
            off += chunk
        }
        assertEquals(uri, Ndef.parseUri(out.toByteArray()))
        assertTrue(tag.process(hex("00D6000001FF")).contentEquals(Type4Tag.SW_INS_NOT_SUPPORTED)) // writes refused
    }
}
