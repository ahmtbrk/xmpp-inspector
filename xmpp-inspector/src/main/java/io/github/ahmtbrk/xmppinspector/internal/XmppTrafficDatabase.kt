package io.github.ahmtbrk.xmppinspector.internal

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.util.Log
import io.github.ahmtbrk.xmppinspector.internal.XmppTrafficStore.Direction
import io.github.ahmtbrk.xmppinspector.internal.XmppTrafficStore.Record
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/**
 * Debug-only SQLite storage for the XMPP Inspector, like Chucker's database.
 * Keeps the last 24 hours and at most 5000 stanzas, in the app's private storage.
 * All work runs on one background thread, so the XMPP reader/writer threads never wait for disk.
 */
internal class XmppTrafficDatabase(context: Context) :
    SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION),
    XmppTrafficStore.Persistence {

    private companion object {
        const val TAG = "XmppInspectorDb"
        const val DB_NAME = "xmpp_inspector.db"
        const val DB_VERSION = 1
        const val TABLE = "stanza"
        const val COL_ID = "id"
        const val COL_SESSION = "session_id"
        const val COL_TIME = "time"
        const val COL_DIRECTION = "direction"
        const val COL_XML = "xml"

        const val MAX_ROWS = 5000
        val MAX_AGE_MS = TimeUnit.HOURS.toMillis(24)
        const val PRUNE_EVERY_INSERTS = 200
    }

    private val executor = Executors.newSingleThreadExecutor { runnable -> Thread(runnable, "XmppInspectorDb") }
    private var insertsSincePrune = 0

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE $TABLE ($COL_ID INTEGER PRIMARY KEY, $COL_SESSION INTEGER NOT NULL, " +
                "$COL_TIME INTEGER NOT NULL, $COL_DIRECTION TEXT NOT NULL, $COL_XML TEXT NOT NULL)",
        )
        db.execSQL("CREATE INDEX idx_${TABLE}_$COL_TIME ON $TABLE ($COL_TIME)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS $TABLE")
        onCreate(db)
    }

    override fun save(record: Record) = runInBackground {
        val values = ContentValues().apply {
            put(COL_ID, record.id)
            put(COL_SESSION, record.sessionId)
            put(COL_TIME, record.timeMillis)
            put(COL_DIRECTION, record.direction.name)
            put(COL_XML, record.xml)
        }
        writableDatabase.insertWithOnConflict(TABLE, null, values, SQLiteDatabase.CONFLICT_REPLACE)
        if (++insertsSincePrune >= PRUNE_EVERY_INSERTS) {
            insertsSincePrune = 0
            prune()
        }
    }

    override fun clear() = runInBackground {
        writableDatabase.delete(TABLE, null, null)
    }

    /** Prunes old rows, loads the most recent ones and passes them to [onLoaded] (on the background thread). */
    fun loadRecent(limit: Int, onLoaded: (List<Record>) -> Unit) = runInBackground {
        prune()
        onLoaded(query(beforeId = null, limit = limit))
    }

    /** One page of history older than [beforeId], oldest first. Empty when there is nothing older or on error. */
    suspend fun loadPage(beforeId: Long, limit: Int): List<Record> = suspendCancellableCoroutine { continuation ->
        executor.execute {
            val page = try {
                query(beforeId, limit)
            } catch (e: Exception) {
                Log.w(TAG, "XMPP inspector page load error", e)
                emptyList()
            }
            continuation.resume(page)
        }
    }

    private fun query(beforeId: Long?, limit: Int): List<Record> {
        val records = ArrayList<Record>()
        readableDatabase.query(
            TABLE,
            arrayOf(COL_ID, COL_SESSION, COL_TIME, COL_DIRECTION, COL_XML),
            beforeId?.let { "$COL_ID < ?" },
            beforeId?.let { arrayOf(it.toString()) },
            null, null,
            "$COL_ID DESC",
            limit.toString(),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val direction = runCatching { Direction.valueOf(cursor.getString(3)) }.getOrNull() ?: continue
                records += Record(
                    id = cursor.getLong(0),
                    sessionId = cursor.getLong(1),
                    timeMillis = cursor.getLong(2),
                    direction = direction,
                    xml = cursor.getString(4),
                )
            }
        }
        return records.asReversed()
    }

    private fun prune() {
        val db = writableDatabase
        db.delete(TABLE, "$COL_TIME < ?", arrayOf((System.currentTimeMillis() - MAX_AGE_MS).toString()))
        db.execSQL(
            "DELETE FROM $TABLE WHERE $COL_ID NOT IN (SELECT $COL_ID FROM $TABLE ORDER BY $COL_ID DESC LIMIT $MAX_ROWS)",
        )
    }

    private fun runInBackground(block: () -> Unit) {
        executor.execute {
            try {
                block()
            } catch (e: Exception) {
                // Inspector problems must never affect the app.
                Log.w(TAG, "XMPP inspector database error", e)
            }
        }
    }
}
