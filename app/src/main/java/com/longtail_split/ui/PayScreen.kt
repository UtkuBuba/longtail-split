package com.longtail_split.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.longtail_split.AppViewModel
import com.longtail_split.core.Fiat
import com.longtail_split.ui.theme.Amber
import com.longtail_split.ui.theme.Danger
import com.longtail_split.ui.theme.Line
import com.longtail_split.ui.theme.Mint
import com.longtail_split.ui.theme.PanelHigh
import com.longtail_split.ui.theme.TextLo
import com.solanamobile.seekerconnect.compose.SeekerConnectButton
import kotlinx.coroutines.delay

@Composable
fun PayScreen(vm: AppViewModel, activity: ComponentActivity) {
    val st by vm.pay.collectAsStateWithLifecycle()
    val wallet by vm.wallet.collectAsStateWithLifecycle()
    val config by vm.config.collectAsStateWithLifecycle()
    val prices by vm.prices.collectAsStateWithLifecycle()
    val s = st ?: return
    val bill = s.bill

    // Re-quote once the wallet connects or balances arrive.
    LaunchedEffect(wallet.address) { if (wallet.address != null && s.quote == null) vm.requestQuote() }

    Column(Modifier.fillMaxSize()) {
        TopBar("Pay your share", onBack = { vm.back() })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            // Bill header
            Card {
                Text(bill.title, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Host ${shortAddress(bill.host)}", color = TextLo, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    when (s.hostSeeker) {
                        true -> SeekerBadge("Seeker verified host")
                        else -> {}
                    }
                }
                if (s.hostSeeker == true) {
                    Text("This address holds a Seeker Genesis Token on mainnet: payments go to a verified Seeker owner.", color = TextLo, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
                }
                Spacer(Modifier.height(8.dp))
                KeyValue("Bill total", Fiat.format(bill.totalMinor, bill.fiat))
            }

            // Seat picker
            Card {
                SectionLabel("Which one is you?")
                Spacer(Modifier.height(8.dp))
                if (!s.seatsLoaded) Text("Checking who already paid…", color = TextLo, fontSize = 13.sp)
                bill.seats.forEachIndexed { i, seat ->
                    if (i == bill.hostSeat) return@forEachIndexed
                    val paid = s.paidSeats[i] != null
                    val selected = s.seat == i
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(14.dp))
                            .border(1.5.dp, if (selected) Mint else Line, RoundedCornerShape(14.dp))
                            .background(if (selected) Mint.copy(alpha = 0.08f) else PanelHigh)
                            .clickable(enabled = !paid && !s.paying) { vm.selectSeat(i) }.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(seat.name, modifier = Modifier.weight(1f), fontWeight = FontWeight.Medium, color = if (paid) TextLo else androidx.compose.ui.graphics.Color.Unspecified)
                        if (paid) {
                            Icon(Icons.Filled.CheckCircle, null, tint = Mint, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(4.dp))
                            Text("Paid", color = Mint, fontSize = 13.sp); Spacer(Modifier.width(10.dp))
                        }
                        Text(Fiat.format(seat.minor, bill.fiat), fontWeight = FontWeight.SemiBold, color = if (paid) TextLo else androidx.compose.ui.graphics.Color.Unspecified)
                    }
                }
            }

            if (wallet.address == null) {
                Card {
                    Text("Connect the wallet you want to pay from.", color = TextLo)
                    Spacer(Modifier.height(10.dp))
                    SeekerConnectButton(onClick = { vm.connect(activity) }, modifier = Modifier.fillMaxWidth(), darkTheme = true)
                }
            } else {
                // Token picker
                Card {
                    SectionLabel("Pay with")
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        config?.tokens.orEmpty().forEach { t ->
                            val bal = (wallet.balances[t.symbol] ?: 0L) / Math.pow(10.0, t.decimals.toDouble())
                            val selected = s.symbol == t.symbol
                            val fiatVal = (s.prices ?: prices?.takeIf { it.fiat == bill.fiat })?.tokens?.get(t.symbol)?.fiat?.let { it * bal }
                            Column(
                                Modifier.clip(RoundedCornerShape(16.dp)).border(1.5.dp, if (selected) Mint else Line, RoundedCornerShape(16.dp))
                                    .background(if (selected) Mint.copy(alpha = 0.08f) else PanelHigh)
                                    .clickable(enabled = !s.paying) { vm.selectToken(t.symbol) }.padding(12.dp).width(104.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TokenIcon(t.symbol, t.image, 26.dp); Spacer(Modifier.width(6.dp)); Text(t.symbol, fontWeight = FontWeight.SemiBold)
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(fmtToken(bal), fontSize = 13.sp, color = if (bal > 0) androidx.compose.ui.graphics.Color.Unspecified else TextLo)
                                Text(fiatVal?.let { Fiat.format(Fiat.toMinor(java.math.BigDecimal(it), bill.fiat), bill.fiat) } ?: " ", color = TextLo, fontSize = 11.sp)
                            }
                        }
                    }
                }
                QuoteCard(vm)
            }
            Spacer(Modifier.height(8.dp))
        }
        PayButton(vm, activity)
    }
}

@Composable
private fun QuoteCard(vm: AppViewModel) {
    val st by vm.pay.collectAsStateWithLifecycle()
    val config by vm.config.collectAsStateWithLifecycle()
    val s = st ?: return
    val seat = s.seat ?: return
    val bill = s.bill
    val resp = s.quote
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionLabel("Live quote", Modifier.weight(1f))
            if (s.quoteLoading) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
            else if (resp != null) ExpiryText(resp.quote.expiresAt)
        }
        if (resp == null) {
            Spacer(Modifier.height(10.dp))
            Text(s.quoteError ?: "Getting the live price from CoinGecko…", color = if (s.quoteError != null) Danger else TextLo)
            return@Card
        }
        val q = resp.quote
        val t = config?.tokens?.firstOrNull { it.symbol == q.symbol }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            TokenIcon(q.symbol, t?.image, 40.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("${fmtToken(q.tokenAmount)} ${q.symbol}", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Text("= ${Fiat.format(bill.seats[seat].minor, bill.fiat)} → host gets ${String.format("%.2f", q.usdcAmount)} USDC", color = TextLo, fontSize = 13.sp)
            }
        }
        if (s.chart.size > 2) {
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    Text("1 ${q.symbol} = ${fmtFiatPrice(q.fiatPerToken, bill.fiat)}", fontWeight = FontWeight.Medium)
                    ChangeText(q.change24hPct)
                }
                Sparkline(s.chart, Modifier.width(140.dp).height(44.dp))
            }
            Text("24h", color = TextLo, fontSize = 10.sp, modifier = Modifier.align(Alignment.End))
        } else {
            Spacer(Modifier.height(8.dp))
            KeyValue("Rate", "1 ${q.symbol} = ${fmtFiatPrice(q.fiatPerToken, bill.fiat)}")
        }
        Spacer(Modifier.height(8.dp))
        if (q.symbol != "USDC") {
            q.liquidity?.let { l ->
                KeyValue("DEX liquidity", "${fmtUsd(l.totalReserveUsd)} in ${l.poolCount} pools")
                l.topPoolName?.let { KeyValue("Deepest pool", "$it · ${fmtUsd(l.topPoolReserveUsd)}") }
                KeyValue("24h volume", fmtUsd(l.volume24hUsd))
            }
            KeyValue("Est. price impact", String.format("%.3f%%", q.priceImpactPct), if (q.priceImpactPct >= 1) Amber else Mint)
        }
        KeyValue("Settlement", if (q.settlement == "devnet-desk") "Devnet desk → USDC" else "Jupiter → USDC (max slippage ${q.slippageBps / 100.0}%)")
        if (q.warnings.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { q.warnings.forEach { WarningRow(it.severity, it.message) } }
        }
        Spacer(Modifier.height(6.dp))
        CoinGeckoAttribution(Modifier.align(Alignment.End), "Prices & liquidity provided by")
    }
}

@Composable
private fun ExpiryText(expiresAt: Long) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(expiresAt) {
        while (true) { now = System.currentTimeMillis(); delay(1000) }
    }
    val left = ((expiresAt - now) / 1000).coerceAtLeast(0)
    Text("refreshes in ${left}s", color = TextLo, fontSize = 11.sp)
}

@Composable
private fun PayButton(vm: AppViewModel, activity: ComponentActivity) {
    val st by vm.pay.collectAsStateWithLifecycle()
    val wallet by vm.wallet.collectAsStateWithLifecycle()
    val config by vm.config.collectAsStateWithLifecycle()
    val s = st ?: return
    if (wallet.address == null) return
    val q = s.quote?.quote
    val t = config?.tokens?.firstOrNull { it.symbol == s.symbol }
    val balance = s.symbol?.let { wallet.balances[it] } ?: 0L
    val enough = q != null && balance >= (q.tokenRaw.toLongOrNull() ?: Long.MAX_VALUE)
    val allPaid = s.seatsLoaded && s.bill.payableSeats.all { it in s.paidSeats }
    Column(Modifier.padding(16.dp).navigationBarsPadding()) {
        s.payError?.let { Text(it, color = Danger, fontSize = 13.sp, modifier = Modifier.padding(bottom = 8.dp)) }
        if (q != null && !enough && !s.paying) {
            Text(
                if (balance == 0L) "You have no ${s.symbol}." + if (vm.cluster == "devnet") " Get demo tokens on the home screen." else ""
                else "Not enough ${s.symbol}: you have ${fmtToken(balance / Math.pow(10.0, (t?.decimals ?: 0).toDouble()))}.",
                color = Amber, fontSize = 13.sp, modifier = Modifier.padding(bottom = 8.dp),
            )
        }
        when {
            allPaid -> Button(onClick = { vm.back() }, modifier = Modifier.fillMaxWidth().height(56.dp)) { Text("Everyone has paid") }
            else -> Button(
                onClick = { vm.payNow(activity) },
                enabled = q != null && enough && !q.blocked && !s.paying && s.quote?.quoteToken != null,
                modifier = Modifier.fillMaxWidth().height(56.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Mint),
            ) {
                if (s.paying) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = androidx.compose.ui.graphics.Color.Black)
                    Spacer(Modifier.width(10.dp))
                    Text(s.payStep ?: "Paying…", fontSize = 16.sp)
                } else {
                    Text(if (q != null) "Pay ${fmtToken(q.tokenAmount)} ${q.symbol}" else "Pay", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

