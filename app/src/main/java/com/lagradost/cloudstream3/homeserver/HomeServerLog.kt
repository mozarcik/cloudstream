package com.lagradost.cloudstream3.homeserver

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.lagradost.cloudstream3.mvvm.logError
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.OutputStream
import java.util.concurrent.TimeUnit

/** One HTTP exchange with the home server or its S3. Headers are "Name: value" lines. */
data class HomeServerLogEntry(
    val id: Long = 0,
    val startedAt: Long,
    /** Null while the request is still running. */
    val durationMs: Long? = null,
    val method: String,
    val url: String,
    val requestHeaders: String = "",
    val requestMimeType: String? = null,
    /** Null when there is none or when it is binary (video parts): then only [requestSize] is known. */
    val requestBody: String? = null,
    /** Bytes of the request body, -1 without a body. */
    val requestSize: Long = -1,
    /** Bytes of the body handed to the network; less than [requestSize] when the transfer broke. */
    val requestSent: Long = 0,
    val protocol: String? = null,
    val responseCode: Int? = null,
    val responseMessage: String? = null,
    val responseHeaders: String = "",
    val responseMimeType: String? = null,
    val responseBody: String? = null,
    /** Bytes of the response body, -1 when unknown. */
    val responseSize: Long = -1,
    val error: String? = null,
) {
    val isRunning: Boolean get() = durationMs == null
    val isSuccess: Boolean get() = error == null && responseCode in 200..299
}

/** Where [HomeServerLogInterceptor] writes. */
interface HomeServerLogSink {
    /** Stores a started request; returns its id. */
    fun begin(entry: HomeServerLogEntry): Long

    /** Replaces the entry with [HomeServerLogEntry.id] by its finished version. */
    fun finish(entry: HomeServerLogEntry)
}

/**
 * Log of the communication with the home server, kept for [RETENTION_MS] in a small database outside of the
 * system backup. A request is stored when it starts, so an upload that hangs or dies with the app is visible too.
 * A failure of the log itself never reaches the request.
 */
object HomeServerLog : HomeServerLogSink {
    val RETENTION_MS = TimeUnit.HOURS.toMillis(24)

    @Volatile private var db: Db? = null
    private val changes = MutableStateFlow(0)

    fun install(context: Context) {
        val opened = Db(File(context.noBackupFilesDir, "home_server_log.db").path, context.applicationContext)
        val processStart = System.currentTimeMillis()
        db = opened
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            quietly {
                opened.writableDatabase.prune()
                // Requests of the previous process can not finish any more.
                opened.writableDatabase.execSQL(
                    "UPDATE log SET duration = 0, error = 'Interrupted: the app was closed' WHERE duration IS NULL AND started < ?",
                    arrayOf<Any>(processStart),
                )
                changes.update { it + 1 }
            }
        }
    }

    override fun begin(entry: HomeServerLogEntry): Long = quietly {
        val database = db?.writableDatabase ?: return@quietly -1L
        database.prune()
        database.insert(TABLE, null, entry.toValues()).also { changes.update { it + 1 } }
    } ?: -1L

    override fun finish(entry: HomeServerLogEntry) {
        quietly {
            db?.writableDatabase?.update(TABLE, entry.toValues(), "id = ?", arrayOf(entry.id.toString()))
            changes.update { it + 1 }
        }
    }

    /** The final failure of an upload, also when no request was involved (e.g. the file can not be read). */
    fun uploadFailed(title: String, error: Throwable) {
        begin(
            HomeServerLogEntry(
                startedAt = System.currentTimeMillis(),
                durationMs = 0,
                method = UPLOAD,
                url = title,
                error = listOfNotNull(error.javaClass.simpleName, error.message).joinToString(": "),
            ),
        )
    }

    /** Entries without headers and bodies, newest first; emits again after every change. */
    fun summaries(): Flow<List<HomeServerLogEntry>> = changes.map {
        quietly { query(SUMMARY_COLUMNS, "started >= ?", oldest().toString()) { it.readAll() } }.orEmpty()
    }.flowOn(Dispatchers.IO)

    /** One complete entry; null once it is cleared or expired. */
    fun entry(id: Long): Flow<HomeServerLogEntry?> = changes.map {
        quietly { query(null, "id = ?", id.toString()) { it.readAll().firstOrNull() } }
    }.flowOn(Dispatchers.IO)

    fun clear() {
        db?.writableDatabase?.run {
            delete(TABLE, null, null)
            execSQL("VACUUM") // gives the space back
        }
        changes.update { it + 1 }
    }

    /** Writes everything as HAR 1.2, oldest first, one entry in memory at a time. */
    fun exportHar(out: OutputStream) {
        query(null, "started >= ?", oldest().toString(), order = "id ASC") { cursor ->
            HomeServerHar.write(out, generateSequence { if (cursor.moveToNext()) cursor.toEntry() else null })
        }
    }

    private fun oldest() = System.currentTimeMillis() - RETENTION_MS

    private fun SQLiteDatabase.prune() = delete(TABLE, "started < ?", arrayOf(oldest().toString()))

    private fun <T> query(columns: Array<String>?, where: String, arg: String, order: String = "id DESC", read: (Cursor) -> T): T? =
        db?.readableDatabase?.query(TABLE, columns, where, arrayOf(arg), null, null, order)?.use(read)

    private inline fun <T> quietly(block: () -> T): T? = try {
        block()
    } catch (e: Exception) {
        logError(e)
        null
    }

    /** [HomeServerLogEntry.method] of [uploadFailed]; the url is then the title of the video. */
    const val UPLOAD = "UPLOAD"

    private const val TABLE = "log"
    private val SUMMARY_COLUMNS = arrayOf(
        "id", "started", "duration", "method", "url", "req_size", "req_sent", "code", "message", "res_size", "error",
    )

    private class Db(path: String, context: Context) : SQLiteOpenHelper(context, path, null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE log (id INTEGER PRIMARY KEY AUTOINCREMENT, started INTEGER NOT NULL, duration INTEGER, " +
                    "method TEXT NOT NULL, url TEXT NOT NULL, req_headers TEXT, req_mime TEXT, req_body TEXT, " +
                    "req_size INTEGER, req_sent INTEGER, protocol TEXT, code INTEGER, message TEXT, " +
                    "res_headers TEXT, res_mime TEXT, res_body TEXT, res_size INTEGER, error TEXT)",
            )
            db.execSQL("CREATE INDEX log_started ON log(started)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }

    private fun HomeServerLogEntry.toValues() = ContentValues().apply {
        put("started", startedAt)
        put("duration", durationMs)
        put("method", method)
        put("url", url)
        put("req_headers", requestHeaders)
        put("req_mime", requestMimeType)
        put("req_body", requestBody)
        put("req_size", requestSize)
        put("req_sent", requestSent)
        put("protocol", protocol)
        put("code", responseCode)
        put("message", responseMessage)
        put("res_headers", responseHeaders)
        put("res_mime", responseMimeType)
        put("res_body", responseBody)
        put("res_size", responseSize)
        put("error", error)
    }

    private fun Cursor.readAll() = buildList { while (moveToNext()) add(toEntry()) }

    /** Columns missing from the query (see [SUMMARY_COLUMNS]) read as empty. */
    private fun Cursor.toEntry() = HomeServerLogEntry(
        id = long("id") ?: 0,
        startedAt = long("started") ?: 0,
        durationMs = long("duration"),
        method = text("method").orEmpty(),
        url = text("url").orEmpty(),
        requestHeaders = text("req_headers").orEmpty(),
        requestMimeType = text("req_mime"),
        requestBody = text("req_body"),
        requestSize = long("req_size") ?: -1,
        requestSent = long("req_sent") ?: 0,
        protocol = text("protocol"),
        responseCode = long("code")?.toInt(),
        responseMessage = text("message"),
        responseHeaders = text("res_headers").orEmpty(),
        responseMimeType = text("res_mime"),
        responseBody = text("res_body"),
        responseSize = long("res_size") ?: -1,
        error = text("error"),
    )

    private fun Cursor.text(column: String) = getColumnIndex(column).takeIf { it >= 0 && !isNull(it) }?.let(::getString)
    private fun Cursor.long(column: String) = getColumnIndex(column).takeIf { it >= 0 && !isNull(it) }?.let(::getLong)
}
