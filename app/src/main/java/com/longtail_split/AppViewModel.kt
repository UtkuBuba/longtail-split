package com.longtail_split

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateListOf
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
import com.funkatronics.encoders.Base58
import com.longtail_split.core.BillPayload
import com.longtail_split.core.Fiat
import com.longtail_split.core.SeekerGenesis
import com.longtail_split.core.SettlementParser
import com.longtail_split.core.Split
import com.longtail_split.data.BillStore
import com.longtail_split.data.HistoryEntry
import com.longtail_split.data.PaymentRecord
import com.longtail_split.data.ProxyApi
import com.longtail_split.data.SolanaRpc
import com.solanamobile.seekerconnect.DappIdentity
import com.solanamobile.seekerconnect.SeekerConnect
import com.solanamobile.seekerconnect.SeekerConnectConfig
import com.solanamobile.seekerconnect.SeekerConnectException
import com.solanamobile.seekerconnect.android.MwaSeekerLink
import com.solanamobile.seekerconnect.android.SharedPreferencesAuthorizationCache
import com.solanamobile.seekerconnect.compose.SeekerConnectDialogState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.jsonObject
import java.util.Base64
import java.util.Currency
import java.util.Locale

sealed interface Screen {
    data object Home : Screen
    data object CreateBill : Screen
    data class HostBill(val billId: String) : Screen
    data object Scan : Screen
    data class Pay(val bill: BillPayload) : Screen
    data class Receipt(val billId: String, val seat: Int) : Screen
}

data class Wallet(
    val address: String? = null,
    val seeker: Boolean? = null,
    val balances: Map<String, Long> = emptyMap(), // symbol -> raw
    val balancesLoaded: Boolean = false,
    val busy: Boolean = false,
)

data class PayState(
    val bill: BillPayload,
    val hostSeeker: Boolean? = null,
    val paidSeats: Map<Int, PaymentRecord> = emptyMap(),
    val seatsLoaded: Boolean = false,
    val seat: Int? = null,
    val symbol: String? = null,
    val quote: ProxyApi.QuoteResponse? = null,
    val quoteLoading: Boolean = false,
    val quoteError: String? = null,
    val chart: List<Double> = emptyList(),
    // CoinGecko prices in the bill's currency, for the token picker.
    val prices: ProxyApi.Prices? = null,
    val paying: Boolean = false,
    val payStep: String? = null,
    val payError: String? = null,
)

class AppViewModel(application: Application) : AndroidViewModel(application) {
    val cluster: String = BuildConfig.CLUSTER
    val dialogs = SeekerConnectDialogState()

    private val seekerConnect = SeekerConnect(
        SeekerConnectConfig(
            identity = DappIdentity("Longtail Split", BuildConfig.IDENTITY_URI, "favicon.ico"),
            chain = "solana:$cluster",
        ),
        MwaSeekerLink(application),
        SharedPreferencesAuthorizationCache(application),
        dialogs,
    )

    val api = ProxyApi(BuildConfig.PROXY_URL)
    private val rpc = SolanaRpc.forCluster(cluster)
    val store = BillStore(application.filesDir)
    private val prefs = application.getSharedPreferences("settings", Context.MODE_PRIVATE)

    val screens = mutableStateListOf<Screen>(Screen.Home)

    private val _wallet = MutableStateFlow(Wallet())
    val wallet: StateFlow<Wallet> = _wallet.asStateFlow()

    private val _config = MutableStateFlow<ProxyApi.Config?>(null)
    val config: StateFlow<ProxyApi.Config?> = _config.asStateFlow()

    private val _fiat = MutableStateFlow(prefs.getString("fiat", null) ?: defaultFiat())
    val fiat: StateFlow<String> = _fiat.asStateFlow()

    private val _prices = MutableStateFlow<ProxyApi.Prices?>(null)
    val prices: StateFlow<ProxyApi.Prices?> = _prices.asStateFlow()

    private val _pay = MutableStateFlow<PayState?>(null)
    val pay: StateFlow<PayState?> = _pay.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private var quoteJob: Job? = null

    init {
        seekerConnect.authorization
            .onEach { auth ->
                val address = auth?.accounts?.firstOrNull()?.address
                val changed = address != _wallet.value.address
                _wallet.update { if (changed) Wallet(address = address) else it.copy(address = address) }
                if (changed && address != null) {
                    refreshBalances()
                    checkMySeeker(address)
                }
            }
            .launchIn(viewModelScope)
        viewModelScope.launch { runCatching { seekerConnect.restore() } }
        viewModelScope.launch { store.load() }
        viewModelScope.launch { loadConfig() }
        viewModelScope.launch {
            while (isActive) {
                refreshPrices()
                delay(30_000)
            }
        }
    }

    // ---------- navigation ----------

    val screen: Screen get() = screens.last()

    fun go(s: Screen) {
        if (s is Screen.Home) {
            screens.clear(); screens.add(Screen.Home)
        } else {
            screens.add(s)
        }
    }

    fun back(): Boolean {
        if (screens.size <= 1) return false
        val left = screens.removeAt(screens.lastIndex)
        if (left is Screen.Pay) {
            quoteJob?.cancel(); _pay.value = null
        }
        return true
    }

    private fun toast(msg: String) {
        _messages.tryEmit(msg)
    }

    // ---------- wallet ----------

    fun connect(host: ComponentActivity) = host.lifecycleScope.launch {
        try {
            seekerConnect.connect(host)
        } catch (e: SeekerConnectException) {
            Log.w(TAG, "connect failed: ${e.code}")
        }
    }

    fun disconnect() = viewModelScope.launch {
        runCatching { seekerConnect.disconnect() }
        _wallet.value = Wallet()
    }

    /**
     * Seeker Genesis Token check against mainnet, run on this phone (SGTs only exist on
     * mainnet, whatever cluster payments use). Falls back to the proxy's check.
     */
    suspend fun isSeeker(address: String): Boolean? = try {
        val mints = SeekerGenesis.candidateMints(SolanaRpc.MAINNET.token2022Accounts(address))
        if (mints.isEmpty()) false
        else (SolanaRpc.MAINNET.multipleAccounts(mints.take(50)).jsonObject["value"] as? kotlinx.serialization.json.JsonArray).orEmpty().any { SeekerGenesis.isSgtMint(it) }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        Log.w(TAG, "on-device SGT check failed, asking the proxy", e)
        runCatching { api.seeker(address).seeker }.getOrNull()
    }

    private fun checkMySeeker(address: String) = viewModelScope.launch {
        val s = isSeeker(address)
        _wallet.update { if (it.address == address) it.copy(seeker = s) else it }
    }

    fun refreshBalances() = viewModelScope.launch {
        val address = _wallet.value.address ?: return@launch
        val cfg = _config.value ?: loadConfig() ?: return@launch
        try {
            val byMint = rpc.tokenBalances(address)
            val sol = rpc.solBalanceLamports(address)
            val bySymbol = cfg.tokens.associate { t -> t.symbol to if (t.native) sol else (t.mint?.let { byMint[it] } ?: 0L) }
            _wallet.update { if (it.address == address) it.copy(balances = bySymbol, balancesLoaded = true) else it }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "balances", e)
        }
    }

    /** Devnet only: the desk mints demo tokens to this wallet and pays the fees. */
    fun getDemoTokens() = viewModelScope.launch {
        val address = _wallet.value.address ?: return@launch toast("Connect a wallet first")
        _wallet.update { it.copy(busy = true) }
        try {
            val r = api.faucet(address, rpc.latestBlockhash())
            r.transaction?.let { rpc.sendTransaction(it) }
            awaitConfirmed(r.signature)
            refreshBalances().join()
            toast("Demo tokens received")
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            toast(e.message ?: "Faucet failed")
        } finally {
            _wallet.update { it.copy(busy = false) }
        }
    }

    // ---------- prices & config ----------

    private suspend fun loadConfig(): ProxyApi.Config? {
        _config.value?.let { return it }
        return try {
            api.config().also { _config.value = it }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "config", e)
            null
        }
    }

    fun setFiat(code: String) {
        _fiat.value = code
        prefs.edit().putString("fiat", code).apply()
        viewModelScope.launch { refreshPrices() }
    }

    private suspend fun refreshPrices() {
        try {
            _prices.value = api.prices(_fiat.value)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "prices", e)
        }
    }

    fun token(symbol: String) = _config.value?.tokens?.firstOrNull { it.symbol == symbol }
    fun tokenByMint(mint: String?) = _config.value?.tokens?.firstOrNull { it.mint == mint }

    // ---------- host ----------

    fun createBill(title: String, fiat: String, subtotalMinor: Long, tipPercent: Int, names: List<String>, includeMe: Boolean, custom: List<Long>?): String? {
        val host = _wallet.value.address ?: run { toast("Connect a wallet first: payments go to it"); return null }
        val total = Split.withTip(subtotalMinor, tipPercent)
        val seatNames = (if (includeMe) listOf("You") else emptyList()) + names
        val shares = when {
            custom != null -> Split.weighted(total, seatNames, custom)
            else -> Split.equal(total, seatNames)
        }
        val bill = BillPayload(
            id = BillPayload.newId(),
            host = host,
            fiat = fiat,
            title = title.ifBlank { "Bill" }.take(60),
            seats = shares.map { BillPayload.Seat(it.name.take(24), it.minor) },
            hostSeat = if (includeMe) 0 else null,
            cluster = cluster,
            ts = System.currentTimeMillis(),
        )
        if (!bill.isValid()) {
            toast("Check the amounts: every seat needs a positive share")
            return null
        }
        viewModelScope.launch { store.upsert(HistoryEntry(bill, "host", updatedAt = System.currentTimeMillis())) }
        setFiat(fiat)
        if (screen is Screen.CreateBill) screens.removeAt(screens.lastIndex)
        go(Screen.HostBill(bill.id))
        return bill.id
    }

    /** Watches the chain for each unpaid seat's reference while the host screen is open. */
    suspend fun watchHostBill(billId: String) {
        while (true) {
            val entry = store.get(billId, "host") ?: return
            val usdc = loadConfig()?.usdcMint ?: run { delay(3000); continue }
            for (seat in entry.bill.payableSeats) {
                if (seat in (store.get(billId, "host")?.payments ?: emptyMap())) continue
                val found = runCatching { findSeatPayment(entry.bill, seat, usdc) }.getOrNull() ?: continue
                store.recordPayment(billId, "host", seat, found)
                toast("${entry.bill.seats[seat].name} paid ✓")
            }
            if (store.get(billId, "host")?.settled == true) return
            delay(4000)
        }
    }

    private suspend fun findSeatPayment(bill: BillPayload, seat: Int, usdcMint: String): PaymentRecord? {
        val sigs = rpc.signaturesForAddress(bill.reference(seat), 5).filter { !it.failed }
        for (s in sigs) {
            val parsed = SettlementParser.parse(s.signature, rpc.transaction(s.signature), bill.host, usdcMint) ?: continue
            val t = tokenByMint(parsed.paidMint)
            return PaymentRecord(
                signature = parsed.signature,
                usdcRaw = parsed.usdcRaw,
                payer = parsed.payer,
                paidSymbol = t?.symbol ?: if (parsed.paidMint == null) null else "token",
                paidAmount = if (t != null && parsed.paidRaw != null) parsed.paidRaw / Math.pow(10.0, t.decimals.toDouble()) else null,
                at = (parsed.blockTime ?: (System.currentTimeMillis() / 1000)) * 1000,
            )
        }
        return null
    }

    // ---------- sample bill (one-device demo) ----------

    /**
     * Devnet only: a fresh sample bill hosted by a demo address, so anyone with one phone can
     * walk the whole friend flow (and then watch the host's live screen for that bill).
     */
    fun openSampleBill() {
        val names = listOf("Host", "You", "Ben", "Cem")
        val bill = BillPayload(
            id = BillPayload.newId(),
            host = SAMPLE_HOST,
            fiat = _fiat.value.takeIf { it in setOf("czk", "eur", "usd", "try", "gbp", "pln") } ?: "czk",
            title = "Sample: team dinner",
            seats = Split.equal(Fiat.toMinor(java.math.BigDecimal(if (_fiat.value in setOf("czk", "try")) 1200 else 60), _fiat.value.takeIf { it in setOf("czk", "eur", "usd", "try", "gbp", "pln") } ?: "czk"), names)
                .map { BillPayload.Seat(it.name, it.minor) },
            hostSeat = 0,
            cluster = cluster,
            ts = System.currentTimeMillis(),
        )
        // Keep a host-side entry too, so "See the host's screen" works on this phone.
        viewModelScope.launch { store.upsert(HistoryEntry(bill, "host", updatedAt = System.currentTimeMillis())) }
        openLink(bill.toUri())
    }

    fun isSampleHost(host: String) = host == SAMPLE_HOST

    // ---------- payer ----------

    fun openLink(text: String): Boolean {
        val bill = BillPayload.parse(text) ?: run { toast("That code is not a Longtail Split bill"); return false }
        if (bill.cluster != cluster) {
            toast("This bill is on ${bill.cluster}; this app is on $cluster")
            return false
        }
        if (bill.host == _wallet.value.address) {
            viewModelScope.launch {
                if (store.get(bill.id, "host") == null) store.upsert(HistoryEntry(bill, "host", updatedAt = System.currentTimeMillis()))
            }
            go(Screen.HostBill(bill.id))
            return true
        }
        quoteJob?.cancel()
        _pay.value = PayState(bill)
        // Replace a scanner screen with the pay screen.
        if (screen is Screen.Scan) screens.removeAt(screens.lastIndex)
        go(Screen.Pay(bill))
        viewModelScope.launch { loadPayContext(bill) }
        return true
    }

    private suspend fun loadPayContext(bill: BillPayload) {
        viewModelScope.launch {
            val s = isSeeker(bill.host)
            _pay.update { if (it?.bill?.id == bill.id) it.copy(hostSeeker = s) else it }
        }
        viewModelScope.launch {
            val p = runCatching { api.prices(bill.fiat) }.getOrNull()
            _pay.update { if (it?.bill?.id == bill.id) it.copy(prices = p) else it }
        }
        val usdc = loadConfig()?.usdcMint
        val paid = mutableMapOf<Int, PaymentRecord>()
        if (usdc != null) for (seat in bill.payableSeats) {
            runCatching { findSeatPayment(bill, seat, usdc) }.getOrNull()?.let { paid[seat] = it }
        }
        val firstOpen = bill.payableSeats.firstOrNull { it !in paid }
        val best = bestToken()
        _pay.update {
            if (it?.bill?.id != bill.id) it else it.copy(paidSeats = paid, seatsLoaded = true, seat = it.seat ?: firstOpen, symbol = it.symbol ?: best)
        }
        requestQuote()
    }

    /** Default to the token the payer holds the most of, by value. */
    private fun bestToken(): String? {
        val w = _wallet.value
        val p = _prices.value?.tokens ?: return null
        val cfg = _config.value ?: return null
        return cfg.tokens.maxByOrNull { t -> (w.balances[t.symbol] ?: 0L) / Math.pow(10.0, t.decimals.toDouble()) * (p[t.symbol]?.usd ?: 0.0) }
            ?.takeIf { (w.balances[it.symbol] ?: 0L) > 0 }?.symbol ?: "USDC"
    }

    fun selectSeat(seat: Int) {
        _pay.update { it?.copy(seat = seat, quote = null, payError = null) }
        requestQuote()
    }

    fun selectToken(symbol: String) {
        _pay.update { it?.copy(symbol = symbol, quote = null, chart = emptyList(), payError = null) }
        requestQuote()
    }

    fun requestQuote() {
        quoteJob?.cancel()
        quoteJob = viewModelScope.launch {
            while (isActive) {
                val st = _pay.value ?: return@launch
                val payer = _wallet.value.address
                val seat = st.seat
                val symbol = st.symbol
                if (payer == null || seat == null || symbol == null || st.paying) return@launch
                _pay.update { it?.copy(quoteLoading = true, quoteError = null) }
                try {
                    val bill = st.bill
                    val amount = Fiat.toMajor(bill.seats[seat].minor, bill.fiat).toDouble()
                    val q = api.quote(bill.fiat, amount, symbol, payer, bill.host, bill.reference(seat), bill.id, seat)
                    _pay.update { if (it?.symbol == symbol && it.seat == seat) it.copy(quote = q, quoteLoading = false) else it }
                    if (st.chart.isEmpty()) {
                        val pts = runCatching { api.chart(symbol, bill.fiat).points.map { p -> p[1] } }.getOrDefault(emptyList())
                        _pay.update { if (it?.symbol == symbol) it.copy(chart = pts) else it }
                    }
                    // Refresh shortly before the signed quote expires.
                    delay((q.quote.expiresAt - System.currentTimeMillis() - 8_000).coerceIn(5_000, 40_000))
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    _pay.update { it?.copy(quoteLoading = false, quoteError = e.message ?: "Could not get a price") }
                    delay(10_000)
                }
            }
        }
    }

    fun payNow(host: ComponentActivity) = host.lifecycleScope.launch {
        val st = _pay.value ?: return@launch
        val payer = _wallet.value.address ?: return@launch toast("Connect a wallet first")
        val seat = st.seat ?: return@launch
        val q = st.quote?.takeIf { it.quoteToken != null } ?: return@launch
        quoteJob?.cancel()
        _pay.update { it?.copy(paying = true, payStep = "Preparing transaction…", payError = null) }
        try {
            var token = q.quoteToken!!
            if (q.quote.expiresAt - System.currentTimeMillis() < 15_000) {
                val bill = st.bill
                val fresh = api.quote(bill.fiat, Fiat.toMajor(bill.seats[seat].minor, bill.fiat).toDouble(), q.quote.symbol, payer, bill.host, bill.reference(seat), bill.id, seat)
                token = fresh.quoteToken ?: error("Price no longer valid")
                _pay.update { it?.copy(quote = fresh) }
            }
            val tx = api.payTx(payer, token, rpc.latestBlockhash())
            val bytes = Base64.getDecoder().decode(tx.transaction)
            _pay.update { it?.copy(payStep = "Approve in your wallet…") }
            val signature = signAndSend(host, bytes)
            _pay.update { it?.copy(payStep = "Confirming on Solana…") }
            awaitConfirmed(signature)
            val qq = _pay.value?.quote?.quote ?: q.quote
            val record = PaymentRecord(signature, qq.usdcRaw.toLong(), payer, qq.symbol, qq.tokenAmount, System.currentTimeMillis())
            store.upsert(HistoryEntry(st.bill, "payer", seat = seat, payments = mapOf(seat to record), updatedAt = System.currentTimeMillis()))
            _pay.update { it?.copy(paying = false, payStep = null) }
            refreshBalances()
            go(Screen.Receipt(st.bill.id, seat))
        } catch (e: SeekerConnectException) {
            _pay.update { it?.copy(paying = false, payStep = null, payError = if (e.code.name == "CANCELLED") null else "Wallet: ${e.code}") }
            requestQuote()
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "pay", e)
            _pay.update { it?.copy(paying = false, payStep = null, payError = e.message ?: "Payment failed") }
            requestQuote()
        }
    }

    /**
     * The wallet signs (one approval); the app submits to the same RPC it took the blockhash
     * from and tracks confirmation itself. Wallets without sign_transactions fall back to
     * sign_and_send_transactions.
     */
    private suspend fun signAndSend(host: ComponentActivity, tx: ByteArray): String = try {
        val signed = seekerConnect.signTransactions(host, listOf(tx)).single()
        rpc.sendTransaction(Base64.getEncoder().encodeToString(signed))
    } catch (e: SeekerConnectException) {
        if (e.code.name != "WALLET_ERROR") throw e
        Log.w(TAG, "signTransactions unsupported, falling back to signAndSend", e)
        Base58.encodeToString(seekerConnect.signAndSendTransactions(host, listOf(tx)).single())
    }

    private suspend fun awaitConfirmed(signature: String) {
        repeat(45) {
            when (runCatching { rpc.signatureStatus(signature) }.getOrNull()) {
                "confirmed", "finalized" -> return
                "failed" -> error("Transaction failed on-chain")
            }
            delay(1500)
        }
        error("Not confirmed yet. Check the explorer in a minute.")
    }

    fun explorerTx(sig: String) = "https://explorer.solana.com/tx/$sig" + if (cluster == "devnet") "?cluster=devnet" else ""

    private fun defaultFiat(): String {
        val code = runCatching { Currency.getInstance(Locale.getDefault()).currencyCode.lowercase() }.getOrNull()
        return if (code != null && code in setOf("czk", "eur", "usd", "try", "gbp", "pln", "huf")) code else "czk"
    }

    companion object {
        private const val TAG = "LongtailSplit"

        /** Receive-only demo address for sample bills (devnet; nobody needs its key). */
        const val SAMPLE_HOST = "2HT1xS9JUEYhZ85HHkM5hetT5TBZzMnsnjNRA6BeevxP"
    }
}
