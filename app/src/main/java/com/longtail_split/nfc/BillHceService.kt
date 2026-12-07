package com.longtail_split.nfc

import android.nfc.cardemulation.HostApduService
import android.os.Bundle
import com.longtail_split.core.Ndef
import com.longtail_split.core.Type4Tag

/**
 * Host Card Emulation: while the host's bill screen is open, the phone behaves like an NFC
 * sticker holding the bill link. A friend's phone reads it with the system NFC reader and
 * Android opens Longtail Split on the pay screen.
 */
class BillHceService : HostApduService() {
    override fun processCommandApdu(commandApdu: ByteArray, extras: Bundle?): ByteArray {
        val uri = published ?: return Type4Tag.SW_FILE_NOT_FOUND
        // A new reader session always starts with SELECT AID; give it a fresh tag state.
        if (session == null || isSelectAid(commandApdu)) session = Type4Tag(Ndef.uriRecord(uri))
        return session!!.process(commandApdu)
    }

    override fun onDeactivated(reason: Int) {
        session = null
    }

    companion object {
        @Volatile private var published: String? = null
        @Volatile private var session: Type4Tag? = null

        /** Start (uri) or stop (null) serving a bill over NFC. */
        fun publish(uri: String?) {
            published = uri
            session = null
        }

        private fun isSelectAid(apdu: ByteArray) = apdu.size > 4 && apdu[1] == 0xA4.toByte() && apdu[2] == 0x04.toByte()
    }
}
