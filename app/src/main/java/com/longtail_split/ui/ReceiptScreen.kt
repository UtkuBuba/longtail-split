package com.longtail_split.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.longtail_split.AppViewModel
import com.longtail_split.Screen
import com.longtail_split.core.Fiat
import com.longtail_split.ui.theme.Mint
import com.longtail_split.ui.theme.TextLo

@Composable
fun ReceiptScreen(vm: AppViewModel, billId: String, seat: Int) {
    val entries by vm.store.entries.collectAsStateWithLifecycle()
    val e = entries.firstOrNull { it.bill.id == billId && it.role == "payer" }
    val context = LocalContext.current
    Column(Modifier.fillMaxSize()) {
        TopBar("Receipt", onBack = { vm.go(Screen.Home) })
        if (e == null) {
            Text("Receipt not found", Modifier.padding(16.dp)); return
        }
        val p = e.payments[seat]
        Column(Modifier.weight(1f).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Spacer(Modifier.height(24.dp))
            Icon(Icons.Filled.CheckCircle, null, tint = Mint, modifier = Modifier.size(96.dp))
            Text("Paid", fontSize = 30.sp, fontWeight = FontWeight.Bold)
            Text("${e.bill.seats[seat].name} · ${e.bill.title}", color = TextLo)
            Card {
                KeyValue("Your share", Fiat.format(e.bill.seats[seat].minor, e.bill.fiat))
                if (p != null) {
                    if (p.paidSymbol != null && p.paidAmount != null) KeyValue("You paid", "${fmtToken(p.paidAmount)} ${p.paidSymbol}")
                    KeyValue("Host received", String.format("%.2f USDC", p.usdcRaw / 1e6), Mint)
                    KeyValue("Host", shortAddress(e.bill.host))
                    KeyValue("Transaction", shortAddress(p.signature))
                }
                CoinGeckoAttribution(Modifier.align(Alignment.End))
            }
        }
        Column(Modifier.padding(16.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (vm.isSampleHost(e.bill.host)) OutlinedButton(onClick = { vm.go(Screen.HostBill(e.bill.id)) }, modifier = Modifier.fillMaxWidth()) { Text("See the host's screen") }
            if (p != null) OutlinedButton(onClick = { openUrl(context, vm.explorerTx(p.signature)) }, modifier = Modifier.fillMaxWidth()) { Text("View on Solana Explorer") }
            Button(onClick = { vm.go(Screen.Home) }, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Done", fontWeight = FontWeight.SemiBold) }
        }
    }
}
