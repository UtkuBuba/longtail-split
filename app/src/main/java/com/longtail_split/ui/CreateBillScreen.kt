package com.longtail_split.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.longtail_split.AppViewModel
import com.longtail_split.core.Fiat
import com.longtail_split.core.Split
import com.longtail_split.ui.theme.Danger
import com.longtail_split.ui.theme.Mint
import com.longtail_split.ui.theme.TextLo
import com.solanamobile.seekerconnect.compose.SeekerConnectButton

@Composable
fun CreateBillScreen(vm: AppViewModel, activity: ComponentActivity) {
    val wallet by vm.wallet.collectAsStateWithLifecycle()
    val config by vm.config.collectAsStateWithLifecycle()
    val homeFiat by vm.fiat.collectAsStateWithLifecycle()

    var title by rememberSaveable { mutableStateOf("Dinner") }
    var fiat by rememberSaveable { mutableStateOf(homeFiat) }
    var amountText by rememberSaveable { mutableStateOf("") }
    var tip by rememberSaveable { mutableIntStateOf(0) }
    var includeMe by rememberSaveable { mutableStateOf(true) }
    var custom by rememberSaveable { mutableStateOf(false) }
    val names = remember { mutableStateListOf("Ana", "Ben", "Cem") }
    val orders = remember { mutableStateListOf("", "", "", "") } // index 0 = me

    val seatNames = (if (includeMe) listOf("You") else emptyList()) + names
    val orderMinor = seatNames.indices.map { i -> Fiat.parse(orders.getOrElse(if (includeMe) i else i + 1) { "" }, fiat) ?: 0L }
    val subtotal: Long? = if (custom) orderMinor.sum().takeIf { it > 0 } else Fiat.parse(amountText, fiat)
    val preview = runCatching {
        val total = Split.withTip(subtotal!!, tip)
        if (custom) Split.weighted(total, seatNames, orderMinor) else Split.equal(total, seatNames)
    }.getOrNull()
    val valid = preview != null && names.isNotEmpty() && names.all { it.isNotBlank() } && preview.all { it.minor > 0 }

    Column(Modifier.fillMaxSize().imePadding()) {
        TopBar("Split a bill", onBack = { vm.back() })
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Card {
                OutlinedTextField(title, { title = it.take(40) }, label = { Text("What's it for?") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(12.dp))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    SegmentedButton(!custom, { custom = false }, SegmentedButtonDefaults.itemShape(0, 2)) { Text("Split equally") }
                    SegmentedButton(custom, { custom = true }, SegmentedButtonDefaults.itemShape(1, 2)) { Text("By what each had") }
                }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!custom) {
                        OutlinedTextField(
                            amountText, { amountText = it.filter { c -> c.isDigit() || c == '.' || c == ',' }.take(12) },
                            label = { Text("Total amount") }, singleLine = true, modifier = Modifier.weight(1f),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        )
                    } else {
                        Text("Enter each person's order below.", color = TextLo, modifier = Modifier.weight(1f))
                    }
                    Spacer(Modifier.width(12.dp))
                    FiatPicker(fiat, config?.fiats ?: listOf("czk", "eur", "usd", "try")) { fiat = it }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Tip", color = TextLo)
                    listOf(0, 5, 10, 15).forEach { p -> FilterChip(tip == p, { tip = p }, label = { Text(if (p == 0) "None" else "$p%") }) }
                }
            }

            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SectionLabel("People", Modifier.weight(1f))
                    Text("Include me", color = TextLo, fontSize = 13.sp)
                    Spacer(Modifier.width(8.dp))
                    Switch(includeMe, { includeMe = it })
                }
                if (includeMe) SeatRow("You (already paid)", null, null, custom, orders[0], { orders[0] = it }, preview?.getOrNull(0)?.minor, fiat)
                names.forEachIndexed { i, n ->
                    val seatIndex = if (includeMe) i + 1 else i
                    SeatRow(
                        n, { v -> names[i] = v.take(24) }, if (names.size > 1) ({ names.removeAt(i); orders.removeAt(i + 1) }) else null,
                        custom, orders[i + 1], { orders[i + 1] = it }, preview?.getOrNull(seatIndex)?.minor, fiat,
                    )
                }
                if (seatNames.size < Split.MAX_SEATS) {
                    TextButton(onClick = { names.add("Friend ${names.size + 1}"); orders.add("") }) {
                        Icon(Icons.Filled.Add, null); Spacer(Modifier.width(6.dp)); Text("Add person")
                    }
                }
            }

            if (preview != null) {
                Card {
                    KeyValue("Total" + if (tip > 0) " incl. $tip% tip" else "", Fiat.format(preview.sumOf { it.minor }, fiat))
                    KeyValue("Friends pay", Fiat.format(preview.drop(if (includeMe) 1 else 0).sumOf { it.minor }, fiat), Mint)
                    Text("You receive USDC. Each friend pays with whatever token they hold, priced live by CoinGecko.", color = TextLo, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        Column(Modifier.padding(16.dp).navigationBarsPadding()) {
            if (wallet.address == null) {
                Text("Connect the wallet that should receive the money.", color = TextLo, fontSize = 13.sp, modifier = Modifier.padding(bottom = 8.dp))
                SeekerConnectButton(onClick = { vm.connect(activity) }, modifier = Modifier.fillMaxWidth(), darkTheme = true)
            } else {
                Button(
                    onClick = { vm.createBill(title, fiat, subtotal!!, tip, names.toList(), includeMe, if (custom) orderMinor else null) },
                    enabled = valid, modifier = Modifier.fillMaxWidth().height(56.dp),
                ) { Text("Create bill", fontSize = 17.sp, fontWeight = FontWeight.SemiBold) }
            }
        }
    }
}

@Composable
private fun SeatRow(
    name: String,
    onName: ((String) -> Unit)?,
    onRemove: (() -> Unit)?,
    custom: Boolean,
    order: String,
    onOrder: (String) -> Unit,
    shareMinor: Long?,
    fiat: String,
) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onName != null) {
            OutlinedTextField(name, onName, singleLine = true, modifier = Modifier.weight(1f), isError = name.isBlank())
        } else {
            Text(name, modifier = Modifier.weight(1f), color = TextLo)
        }
        if (custom) {
            Spacer(Modifier.width(8.dp))
            OutlinedTextField(
                order, { onOrder(it.filter { c -> c.isDigit() || c == '.' || c == ',' }.take(10)) },
                singleLine = true, modifier = Modifier.width(110.dp), placeholder = { Text("0") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(shareMinor?.let { Fiat.format(it, fiat) } ?: "—", fontWeight = FontWeight.SemiBold, modifier = Modifier.width(96.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End)
        if (onRemove != null) IconButton(onClick = onRemove) { Icon(Icons.Filled.Close, "Remove", tint = Danger.copy(alpha = 0.8f)) }
        else if (onName != null) Spacer(Modifier.width(48.dp))
    }
}
