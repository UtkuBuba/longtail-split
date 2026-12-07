package com.longtail_split.data

import com.longtail_split.core.BillPayload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class PaymentRecord(
    val signature: String,
    val usdcRaw: Long,
    val payer: String? = null,
    val paidSymbol: String? = null,
    val paidAmount: Double? = null,
    val at: Long,
)

@Serializable
data class HistoryEntry(
    val bill: BillPayload,
    // "host" for bills I split, "payer" for seats I paid.
    val role: String,
    val seat: Int? = null,
    val payments: Map<Int, PaymentRecord> = emptyMap(),
    val updatedAt: Long,
) {
    val key: String get() = "${bill.id}:$role"
    val paidCount: Int get() = payments.size
    val settled: Boolean get() = if (role == "host") bill.payableSeats.all { it in payments } else seat != null && seat in payments
}

/** Local bill history (the chain stays the source of truth; this is the phone's index of it). */
class BillStore(dir: File) {
    private val file = File(dir, "history.json")
    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()
    private val _entries = MutableStateFlow<List<HistoryEntry>>(emptyList())
    val entries: StateFlow<List<HistoryEntry>> = _entries.asStateFlow()

    suspend fun load() = withContext(Dispatchers.IO) {
        _entries.value = runCatching { json.decodeFromString(ListSerializer(HistoryEntry.serializer()), file.readText()) }.getOrDefault(emptyList())
    }

    suspend fun upsert(entry: HistoryEntry) = update(entry.key) { entry }

    suspend fun recordPayment(billId: String, role: String, seat: Int, record: PaymentRecord) = update("$billId:$role") { old ->
        old?.copy(payments = old.payments + (seat to record), updatedAt = System.currentTimeMillis())
    }

    fun get(billId: String, role: String): HistoryEntry? = _entries.value.firstOrNull { it.key == "$billId:$role" }

    suspend fun delete(key: String) = update(key) { null }

    private suspend fun update(key: String, f: (HistoryEntry?) -> HistoryEntry?) = mutex.withLock {
        val list = _entries.value.toMutableList()
        val i = list.indexOfFirst { it.key == key }
        val next = f(list.getOrNull(i))
        if (i >= 0) list.removeAt(i)
        if (next != null) list.add(0, next)
        _entries.value = list.sortedByDescending { it.updatedAt }.take(200)
        withContext(Dispatchers.IO) {
            val tmp = File(file.parentFile, "history.json.tmp")
            tmp.writeText(json.encodeToString(ListSerializer(HistoryEntry.serializer()), _entries.value))
            tmp.renameTo(file)
        }
    }
}
