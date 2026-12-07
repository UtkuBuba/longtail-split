package com.longtail_split

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.longtail_split.core.BillPayload
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.TimeUnit

/** The QR the host shows must decode, with the scanner the payer uses, back to the same bill. */
@RunWith(AndroidJUnit4::class)
class QrRoundTripTest {
    @Test
    fun hostQrDecodesToTheSameBillOnThePayerScanner() {
        val bill = BillPayload(
            id = BillPayload.newId(), host = "3aSAgMe8JgyQrWxE5jKtq5m3TtXzCcQWZFQpDv9wL2LR", fiat = "czk", title = "Lokál dinner",
            seats = (0 until 12).map { BillPayload.Seat("Person number $it", 125_00) }, hostSeat = 0, cluster = "devnet", ts = System.currentTimeMillis(),
        )
        val uri = bill.toUri()
        // Same parameters as ui/Components.kt QrCode()
        val m = QRCodeWriter().encode(uri, BarcodeFormat.QR_CODE, 720, 720, mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 1))
        val bmp = Bitmap.createBitmap(m.width, m.height, Bitmap.Config.ARGB_8888)
        for (x in 0 until m.width) for (y in 0 until m.height) bmp.setPixel(x, y, if (m[x, y]) Color.BLACK else Color.WHITE)

        val scanner = BarcodeScanning.getClient(BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build())
        val codes = Tasks.await(scanner.process(InputImage.fromBitmap(bmp, 0)), 20, TimeUnit.SECONDS)
        assertEquals(1, codes.size)
        assertEquals(bill, BillPayload.parse(codes[0].rawValue!!))
    }
}
