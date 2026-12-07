package com.longtail_split.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.CallSplit
import androidx.compose.material.icons.filled.Contactless
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.longtail_split.AppViewModel
import com.longtail_split.Screen
import com.longtail_split.core.Fiat
import com.longtail_split.data.HistoryEntry
import com.longtail_split.ui.theme.Amber
import com.longtail_split.ui.theme.Ink
import com.longtail_split.ui.theme.Mint
import com.longtail_split.ui.theme.PanelHigh
import com.longtail_split.ui.theme.TextHi
import com.longtail_split.ui.theme.TextLo
import com.longtail_split.ui.theme.Violet
import com.solanamobile.seekerconnect.compose.SeekerConnectButton
import java.text.DateFormat
import java.util.Date

@Composable
fun HomeScreen(vm: AppViewModel, activity: ComponentActivity) {
    val wallet by vm.wallet.collectAsStateWithLifecycle()
    val config by vm.config.collectAsStateWithLifecycle()
    val prices by vm.prices.collectAsStateWithLifecycle()
    val fiat by vm.fiat.collectAsStateWithLifecycle()
    val history by vm.store.entries.collectAsStateWithLifecycle()

    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Longtail Split", fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    Text("Split the bill. Pay with any token.", color = TextLo, fontSize = 14.sp)
                }
                if (vm.cluster == "devnet") Pill("DEVNET", Amber)
            }
        }

        item {
            if (wallet.address == null) {
                Card {
                    Text("Connect your wallet", fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                    Spacer(Modifier.height(4.dp))
                    Text("Hosts receive USDC here. Friends pay from here with whatever token they hold.", color = TextLo, fontSize = 14.sp)
                    Spacer(Modifier.height(14.dp))
                    SeekerConnectButton(onClick = { vm.connect(activity) }, modifier = Modifier.fillMaxWidth(), darkTheme = true)
                }
            } else {
                WalletCard(vm, activity)
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BigAction("Split a bill", "Create, then tap or show QR", Icons.Filled.CallSplit, Mint, Modifier.weight(1f)) { vm.go(Screen.CreateBill) }
                BigAction("Pay a friend", "Tap their phone or scan", Icons.Filled.Contactless, Violet, Modifier.weight(1f)) { vm.go(Screen.Scan) }
            }
        }

        if (vm.cluster == "devnet") item {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(PanelHigh).clickable { vm.openSampleBill() }.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Only one phone? Pay a sample bill", fontWeight = FontWeight.SemiBold)
                    Text("Walk the friend flow on devnet, then watch the host's screen update.", color = TextLo, fontSize = 12.sp)
                }
                Text("Try →", color = Mint, fontWeight = FontWeight.SemiBold)
            }
        }

        item {
            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SectionLabel("Live prices", Modifier.weight(1f))
                    FiatPicker(fiat, config?.fiats ?: listOf("czk", "eur", "usd", "try")) { vm.setFiat(it) }
                }
                Spacer(Modifier.height(8.dp))
                val tokens = config?.tokens.orEmpty()
                if (tokens.isEmpty() || prices == null) {
                    Box(Modifier.fillMaxWidth().height(60.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp)) }
                }
                tokens.forEach { t ->
                    val p = prices?.tokens?.get(t.symbol) ?: return@forEach
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        TokenIcon(t.symbol, t.image, 30.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(t.symbol, fontWeight = FontWeight.SemiBold)
                            Text(t.name, color = TextLo, fontSize = 12.sp)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(p.fiat?.let { fmtFiatPrice(it, fiat) } ?: "—", fontWeight = FontWeight.Medium)
                            ChangeText(p.change24h, 12)
                        }
                    }
                }
                CoinGeckoAttribution(Modifier.align(Alignment.End))
            }
        }

        if (history.isNotEmpty()) {
            item { SectionLabel("History", Modifier.padding(top = 4.dp)) }
            items(history, key = { it.key }) { e -> HistoryRow(e) { if (e.role == "host") vm.go(Screen.HostBill(e.bill.id)) else vm.go(Screen.Receipt(e.bill.id, e.seat ?: 0)) } }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun WalletCard(vm: AppViewModel, activity: ComponentActivity) {
    val wallet by vm.wallet.collectAsStateWithLifecycle()
    val config by vm.config.collectAsStateWithLifecycle()
    val address = wallet.address ?: return
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                SectionLabel("Wallet")
                Text(shortAddress(address), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            }
            if (wallet.seeker == true) SeekerBadge("Seeker")
            IconButton(onClick = { vm.disconnect() }) { Icon(Icons.AutoMirrored.Filled.Logout, "Disconnect", tint = TextLo) }
        }
        Spacer(Modifier.height(10.dp))
        val held = config?.tokens.orEmpty().filter { (wallet.balances[it.symbol] ?: 0L) > 0 }
        if (held.isEmpty()) {
            Text(if (wallet.balancesLoaded) "No tokens yet." else "Loading balances…", color = TextLo, fontSize = 14.sp)
        } else {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                held.forEach { t ->
                    val amt = (wallet.balances[t.symbol] ?: 0L) / Math.pow(10.0, t.decimals.toDouble())
                    Row(Modifier.clip(RoundedCornerShape(50)).background(PanelHigh).padding(start = 4.dp, end = 12.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        TokenIcon(t.symbol, t.image, 24.dp)
                        Spacer(Modifier.width(6.dp))
                        Text("${fmtToken(amt)} ${t.symbol}", fontSize = 13.sp)
                    }
                }
            }
        }
        if (vm.cluster == "devnet") {
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = { vm.getDemoTokens() }, enabled = !wallet.busy, modifier = Modifier.fillMaxWidth()) {
                if (wallet.busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp) else Icon(Icons.Filled.WaterDrop, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (wallet.busy) "Minting demo tokens…" else "Get devnet demo tokens (USDC, SKR, BONK, JUP)")
            }
            Text("Fees are paid by the Longtail desk; no devnet SOL needed.", color = TextLo, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

@Composable
private fun BigAction(title: String, subtitle: String, icon: ImageVector, color: androidx.compose.ui.graphics.Color, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(20.dp)).background(color).clickable(onClick = onClick).padding(16.dp),
    ) {
        Icon(icon, null, tint = Ink, modifier = Modifier.size(28.dp))
        Spacer(Modifier.height(18.dp))
        Text(title, color = Ink, fontWeight = FontWeight.Bold, fontSize = 17.sp)
        Text(subtitle, color = Ink.copy(alpha = 0.75f), fontSize = 12.sp)
    }
}

@Composable
fun FiatPicker(current: String, options: List<String>, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Text(
            current.uppercase() + " ▾",
            Modifier.clip(RoundedCornerShape(50)).background(PanelHigh).clickable { open = true }.padding(horizontal = 12.dp, vertical = 6.dp),
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp,
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { code ->
                DropdownMenuItem(text = { Text(code.uppercase()) }, onClick = { open = false; onPick(code) })
            }
        }
    }
}

@Composable
private fun HistoryRow(e: HistoryEntry, onClick: () -> Unit) {
    val payable = e.bill.payableSeats.size
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(com.longtail_split.ui.theme.Panel).clickable(onClick = onClick).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(e.bill.title, fontWeight = FontWeight.SemiBold, color = TextHi)
            val sub = if (e.role == "host" && e.bill.host == AppViewModel.SAMPLE_HOST) "Sample host view · ${Fiat.format(e.bill.totalMinor, e.bill.fiat)}" else if (e.role == "host") "You split · ${Fiat.format(e.bill.totalMinor, e.bill.fiat)}" else "You paid · ${Fiat.format(e.bill.seats[e.seat ?: 0].minor, e.bill.fiat)}"
            Text(sub + " · " + DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(e.bill.ts)), color = TextLo, fontSize = 12.sp)
        }
        when {
            e.role == "payer" -> Pill("Paid", Mint)
            e.settled -> Pill("Settled", Mint)
            else -> Pill("${e.paidCount}/$payable paid", Amber)
        }
    }
}
