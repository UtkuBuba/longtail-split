package com.longtail_split

import android.content.Intent
import android.nfc.NdefMessage
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.Ndef
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.longtail_split.core.BillPayload
import com.longtail_split.ui.CreateBillScreen
import com.longtail_split.ui.HomeScreen
import com.longtail_split.ui.HostBillScreen
import com.longtail_split.ui.PayScreen
import com.longtail_split.ui.ReceiptScreen
import com.longtail_split.ui.ScanScreen
import com.longtail_split.ui.theme.LongtailSplitTheme
import com.solanamobile.seekerconnect.compose.SeekerConnectDialogs

class MainActivity : ComponentActivity(), NfcAdapter.ReaderCallback {

    private val viewModel: AppViewModel by viewModels()
    private var nfc: NfcAdapter? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        nfc = NfcAdapter.getDefaultAdapter(this)
        if (savedInstanceState == null) handleIntent(intent)
        setContent {
            LongtailSplitTheme {
                val snackbar = remember { SnackbarHostState() }
                LaunchedEffect(Unit) { viewModel.messages.collect { snackbar.showSnackbar(it) } }
                LaunchedEffect(viewModel.screen) { updateReaderMode() }
                BackHandler(enabled = viewModel.screens.size > 1) { viewModel.back() }
                androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { Box(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize().let { if (viewModel.screen is Screen.Home) it else it.statusBarsPadding() }) {
                        when (val s = viewModel.screen) {
                            Screen.Home -> HomeScreen(viewModel, this@MainActivity)
                            Screen.CreateBill -> CreateBillScreen(viewModel, this@MainActivity)
                            is Screen.HostBill -> HostBillScreen(viewModel, s.billId)
                            Screen.Scan -> ScanScreen(viewModel)
                            is Screen.Pay -> PayScreen(viewModel, this@MainActivity)
                            is Screen.Receipt -> ReceiptScreen(viewModel, s.billId, s.seat)
                        }
                    }
                    SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 80.dp))
                    SeekerConnectDialogs(viewModel.dialogs)
                } }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    /** Bill links arrive from NFC (NDEF_DISCOVERED), QR apps and shared links (VIEW). */
    private fun handleIntent(intent: Intent?) {
        intent ?: return
        val uri = when (intent.action) {
            NfcAdapter.ACTION_NDEF_DISCOVERED -> {
                @Suppress("DEPRECATION")
                val msgs = intent.getParcelableArrayExtra(NfcAdapter.EXTRA_NDEF_MESSAGES)
                (msgs?.firstOrNull() as? NdefMessage)?.records?.firstOrNull()?.toUri()?.toString() ?: intent.dataString
            }
            Intent.ACTION_VIEW -> intent.dataString
            else -> null
        }
        if (uri != null && uri.startsWith(BillPayload.SCHEME + "://")) viewModel.openLink(uri)
    }

    override fun onResume() {
        super.onResume()
        updateReaderMode()
    }

    override fun onPause() {
        super.onPause()
        runCatching { nfc?.disableReaderMode(this) }
    }

    /**
     * On the pay-a-friend screen we read tags ourselves (no system chooser). Everywhere else
     * reader mode stays off: on the host's bill screen the phone must act as a card (HCE), and
     * on other screens Android's own dispatch delivers the bill via NDEF_DISCOVERED.
     */
    private fun updateReaderMode() {
        val adapter = nfc ?: return
        if (!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) return
        runCatching {
            if (viewModel.screen is Screen.Scan) adapter.enableReaderMode(this, this, NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B, null)
            else adapter.disableReaderMode(this)
        }
    }

    override fun onTagDiscovered(tag: Tag) {
        val ndef = Ndef.get(tag) ?: return
        val uri = runCatching {
            ndef.connect()
            ndef.ndefMessage?.records?.firstOrNull()?.toUri()?.toString()
        }.getOrNull()
        runCatching { ndef.close() }
        if (uri != null && uri.startsWith(BillPayload.SCHEME + "://")) runOnUiThread { viewModel.openLink(uri) }
    }
}
