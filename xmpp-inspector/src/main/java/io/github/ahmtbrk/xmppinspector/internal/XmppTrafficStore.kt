package io.github.ahmtbrk.xmppinspector.internal

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicLong

/**
 * List of the last XMPP stanzas, shown by XmppInspectorActivity.
 * Kept in memory (limited to MAX_RECORDS records and about 5 MB) and, in debug builds,
 * also saved through [persistence] (SQLite) so the history survives app restarts.
 */
internal object XmppTrafficStore {

    enum class Direction { IN, OUT }

    data class Record(
        val id: Long,
        val timeMillis: Long,
        val direction: Direction,
        val xml: String,
        val sessionId: Long,
    )

    /** Saves records outside of memory (XmppTrafficDatabase). */
    interface Persistence {
        fun save(record: Record)
        fun clear()
    }

    private const val MAX_RECORDS = 1000

    // Total size cap: ~5 MB (a Kotlin String uses 2 bytes per char). Oldest records are dropped first.
    private const val MAX_TOTAL_CHARS = 2_500_000

    // A single record can't take more than a tenth of the total size.
    private const val MAX_RECORD_CHARS = MAX_TOTAL_CHARS / 10

    /** Process start time; records of one app run share it. */
    val currentSessionId: Long = System.currentTimeMillis()

    // Ids grow across app runs, so restored and new records never collide.
    private val counter = AtomicLong(currentSessionId * 1000)

    private val _records = MutableStateFlow<List<Record>>(emptyList())
    val records: StateFlow<List<Record>> = _records.asStateFlow()

    @Volatile
    var persistence: Persistence? = null

    fun add(direction: Direction, xml: String) {
        val text = if (xml.length <= MAX_RECORD_CHARS) {
            xml
        } else {
            xml.take(MAX_RECORD_CHARS) + "\n... [truncated, ${xml.length} chars in total]"
        }
        val record = Record(counter.incrementAndGet(), System.currentTimeMillis(), direction, text, currentSessionId)
        _records.update { current -> trim(current + record) }
        persistence?.save(record)
    }

    /** Adds records loaded from persistence (older app runs) before the current ones. */
    fun restore(history: List<Record>) {
        if (history.isEmpty()) return
        _records.update { current ->
            val firstCurrentId = current.firstOrNull()?.id ?: Long.MAX_VALUE
            trim(history.filter { it.id < firstCurrentId }.sortedBy { it.id } + current)
        }
    }

    /** Drops the oldest records until both the count and the total size limits are met. */
    private fun trim(records: List<Record>): List<Record> {
        var totalChars = records.sumOf { it.xml.length }
        var dropCount = maxOf(0, records.size - MAX_RECORDS)
        for (index in 0 until dropCount) totalChars -= records[index].xml.length
        while (totalChars > MAX_TOTAL_CHARS && dropCount < records.size - 1) {
            totalChars -= records[dropCount].xml.length
            dropCount++
        }
        return if (dropCount == 0) records else records.drop(dropCount)
    }

    fun clear() {
        _records.value = emptyList()
        persistence?.clear()
    }
}
