package com.longtail_split.ui

import android.content.Intent
import android.nfc.NfcAdapter
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Contactless
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.longtail_split.AppViewModel
import com.longtail_split.core.Fiat
import com.longtail_split.core.SettlementParser
import com.longtail_split.nfc.BillHceService
import com.longtail_split.ui.theme.Amber
import com.longtail_split.ui.theme.Mint
import com.longtail_split.ui.theme.PanelHigh
import com.longtail_split.ui.theme.TextLo
import com.longtail_split.ui.theme.Violet

@Composable
fun HostBillScreen(vm: AppViewModel, billId: String) {
    val entries by vm.store.entries.collectAsStateWithLifecycle()
    val prices by vm.prices.collectAsStateWithLifecycle()
    val entry = entries.firstOrNull { it.bill.id == billId && it.role == "host" }
    val context = LocalContext.current
    if (entry == null) {
        Column(Modifier.fillMaxSize()) { TopBar("Bill", onBack = { vm.back() }); Text("Bill not found", Modifier.padding(16.dp)) }
        return
    }
    val bill = entry.bill
    val uri = remember(bill) { bill.toUri() }
    val nfc = remember { NfcAdapter.getDefaultAdapter(context) }

    // Serve the bill over NFC (HCE) only while this screen is open.
    DisposableEffect(uri) {
        BillHceService.publish(uri)
        onDispose { BillHceService.publish(null) }
    }
    LaunchedEffect(billId) { vm.watchHostBill(billId) }

    val payable = bill.payableSeats
    val paid = entry.payments
    val usdcIn = paid.values.sumOf { it.usdcRaw } / 1e6
    val usdcRate = prices?.takeIf { it.fiat == bill.fiat }?.tokens?.get("USDC")?.fiat

    Column(Modifier.fillMaxSize()) {
        if (vm.isSampleHost(bill.host)) Text("Sample host view: this is what the host's phone shows", color = Amber, fontSize = 12.sp, modifier = Modifier.fillMaxWidth().padding(top = 4.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        TopBar(bill.title, onBack = { vm.back() }) {
            IconButton(onClick = {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, "Pay your share of \"${bill.title}\" with any token: $uri")
                context.startActivity(Intent.createChooser(send, "Share bill"))
            }) { Icon(Icons.Filled.Share, "Share link") }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Card {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (entry.settled) {
                        Icon(Icons.Filled.CheckCircle, null, tint = Mint, modifier = Modifier.size(72.dp))
                        Spacer(Modifier.height(8.dp))
                        Text("Everyone paid", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        Text("${String.format("%.2f", usdcIn)} USDC received", color = Mint, fontSize = 16.sp)
                    } else {
                        TapHint(nfc?.isEnabled == true)
                        Spacer(Modifier.height(12.dp))
                        QrCode(uri, Modifier.size(260.dp))
                        Spacer(Modifier.height(10.dp))
                        Text("Friends scan this or tap your phone", color = TextLo, fontSize = 13.sp)
                    }
                }
            }

            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SectionLabel("Seats", Modifier.weight(1f))
                    Text("${paid.size}/${payable.size} paid", color = if (entry.settled) Mint else Amber, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(progress = { if (payable.isEmpty()) 1f else paid.size / payable.size.toFloat() }, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(50)))
                Spacer(Modifier.height(8.dp))
                bill.seats.forEachIndexed { i, seat ->
                    val p = paid[i]
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(enabled = p != null) { p?.let { openUrl(context, vm.explorerTx(it.signature)) } }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        when {
                            i == bill.hostSeat -> Icon(Icons.Filled.CheckCircle, null, tint = TextLo, modifier = Modifier.size(22.dp))
                            p != null -> Icon(Icons.Filled.CheckCircle, null, tint = Mint, modifier = Modifier.size(22.dp))
                            else -> Icon(Icons.Filled.HourglassTop, null, tint = Amber, modifier = Modifier.size(22.dp))
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(seat.name, fontWeight = FontWeight.Medium)
                            val sub = when {
                                i == bill.hostSeat -> "Host"
                                p != null -> buildString {
                                    append("${String.format("%.2f", p.usdcRaw / 1e6)} USDC")
                                    if (p.paidSymbol != null && p.paidSymbol != "USDC") append(" · paid in ${p.paidAmount?.let { fmtToken(it) } ?: ""} ${p.paidSymbol}")
                                    if (usdcRate != null && !SettlementParser.coversSeat(p.usdcRaw, seat.minor, Fiat.decimals(bill.fiat), usdcRate)) append(" · short")
                                }
                                else -> "Waiting…"
                            }
                            Text(sub, color = if (p != null) Mint else TextLo, fontSize = 12.sp)
                        }
                        Text(Fiat.format(seat.minor, bill.fiat), fontWeight = FontWeight.SemiBold)
                    }
                }
                Spacer(Modifier.height(6.dp))
                KeyValue("Total", Fiat.format(bill.totalMinor, bill.fiat))
                KeyValue("Received", "${String.format("%.2f", usdcIn)} USDC" + (usdcRate?.let { " ≈ " + Fiat.format(Fiat.toMinor(java.math.BigDecimal(usdcIn * it), bill.fiat), bill.fiat) } ?: ""), Mint)
                CoinGeckoAttribution(Modifier.align(Alignment.End), "USDC rate provided by")
            }
            Text("Payments are matched on-chain by each seat's Solana Pay reference. Tap a paid seat to open it in Solana Explorer.", color = TextLo, fontSize = 12.sp)
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun TapHint(nfcOn: Boolean) {
    val t = rememberInfiniteTransition(label = "tap")
    val a by t.animateFloat(0.35f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "alpha")
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(if (nfcOn) Violet.copy(alpha = 0.18f) else PanelHigh).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Contactless, null, tint = if (nfcOn) Violet else TextLo, modifier = Modifier.size(20.dp).alpha(if (nfcOn) a else 1f))
        Spacer(Modifier.width(8.dp))
        Text(if (nfcOn) "Ready to tap: hold phones back to back" else "NFC off: friends can scan the QR", color = if (nfcOn) Violet else TextLo, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

