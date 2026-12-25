package com.lagradost.cloudstream3.tv.presentation.screens.settings.homeserver

import android.app.Application
import android.net.Uri
import android.text.format.Formatter.formatShortFileSize
import android.widget.Toast
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.lagradost.cloudstream3.CommonActivity.showToast
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.homeserver.HomeServerLog
import com.lagradost.cloudstream3.homeserver.HomeServerLogEntry
import com.lagradost.cloudstream3.mvvm.logError
import com.lagradost.cloudstream3.utils.downloader.VideoDownloadManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Row of the log list, ready to draw. [status] is the HTTP code, "ERR", or "…" while the request runs. */
data class HomeServerLogRow(
    val id: Long,
    val status: String,
    val outcome: LogOutcome,
    val title: String,
    val summary: String,
)

enum class LogOutcome { Running, Success, Failure }

/** Part of a request or response (URL, headers, body, ...). */
data class LogSection(val title: String, val text: String)

/** Content of the detail level; empty while it is loading. */
data class HomeServerLogDetails(
    val row: HomeServerLogRow? = null,
    val request: List<LogSection> = emptyList(),
    val response: List<LogSection> = emptyList(),
)

class HomeServerLogsViewModel(private val app: Application) : AndroidViewModel(app) {
    private val time = SimpleDateFormat("dd.MM HH:mm:ss", Locale.getDefault())

    /** Null until the log is read for the first time. */
    val rows: StateFlow<List<HomeServerLogRow>?> = HomeServerLog.summaries()
        .map { entries -> entries.map(::row) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Emits null when the entry was cleared or expired. */
    fun details(id: Long): Flow<HomeServerLogDetails?> = HomeServerLog.entry(id)
        .distinctUntilChanged()
        .map { entry -> entry?.let { HomeServerLogDetails(row(it), requestSections(it), responseSections(it)) } }
        .flowOn(Dispatchers.Default)

    fun clear() {
        viewModelScope.launch(Dispatchers.IO) { runCatching { HomeServerLog.clear() }.onFailure(::logError) }
    }

    fun suggestedFileName(): String = "${baseFileName()}.har"

    fun exportTo(uri: Uri) = export { app.contentResolver.openOutputStream(uri) ?: throw IOException("Can not open $uri") }

    /** TVs usually have no file picker: writes to the download folder, like the other exports there. */
    fun exportToDownloads() = export {
        VideoDownloadManager.setupStream(app, baseFileName(), null, extension = "har", tryResume = false).openNew()
    }

    private fun export(open: () -> OutputStream) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { open().use(HomeServerLog::exportHar) } }
            result.exceptionOrNull()?.let(::logError)
            showToast(if (result.isSuccess) R.string.home_server_logs_exported else R.string.home_server_logs_export_failed, Toast.LENGTH_LONG)
        }
    }

    private fun baseFileName() = "home_server_" + SimpleDateFormat("yyyy_MM_dd_HH_mm_ss", Locale.ROOT).format(Date())

    private fun row(e: HomeServerLogEntry) = HomeServerLogRow(
        id = e.id,
        status = e.responseCode?.toString() ?: if (e.isRunning) "…" else "ERR",
        outcome = when {
            e.isRunning -> LogOutcome.Running
            e.isSuccess -> LogOutcome.Success
            else -> LogOutcome.Failure
        },
        title = "${e.method} ${shortUrl(e.url)}",
        summary = listOfNotNull(
            synchronized(time) { time.format(Date(e.startedAt)) },
            e.durationMs?.let(::duration),
            e.requestSize.takeIf { it > 0 }?.let { "↑ " + transferred(e) },
            e.responseSize.takeIf { it > 0 }?.let { "↓ " + formatShortFileSize(app, it) },
            e.error,
        ).joinToString(" · "),
    )

    /** Path and query without the long S3 signature parameters. */
    private fun shortUrl(url: String): String {
        val parsed = url.toHttpUrlOrNull() ?: return url
        val short = parsed.newBuilder().apply {
            parsed.queryParameterNames.filter { it.startsWith("X-Amz-", ignoreCase = true) }.forEach(::removeAllQueryParameters)
        }.build()
        return short.encodedPath + short.encodedQuery?.takeIf { it.isNotEmpty() }?.let { "?$it" }.orEmpty()
    }

    private fun transferred(e: HomeServerLogEntry): String {
        val size = formatShortFileSize(app, e.requestSize)
        return if (e.isRunning || e.requestSent >= e.requestSize) size else "${formatShortFileSize(app, e.requestSent)} / $size"
    }

    private fun duration(ms: Long) = if (ms < 1_000) "$ms ms" else String.format(Locale.getDefault(), "%.1f s", ms / 1_000f)

    private fun requestSections(e: HomeServerLogEntry) = listOf(
        LogSection("URL", "${e.method} ${e.url}"),
        section(R.string.home_server_logs_headers, e.requestHeaders),
        section(
            R.string.home_server_logs_body,
            when {
                e.requestBody != null -> body(e.requestBody)
                e.requestSize > 0 -> app.getString(R.string.home_server_logs_binary, transferred(e))
                else -> ""
            },
        ),
    )

    private fun responseSections(e: HomeServerLogEntry): List<LogSection> {
        val status = when {
            e.responseCode != null -> listOfNotNull(e.protocol?.uppercase(), e.responseCode, e.responseMessage).joinToString(" ")
            e.isRunning -> app.getString(R.string.home_server_logs_running)
            else -> app.getString(R.string.home_server_logs_no_response)
        }
        val head = section(
            R.string.home_server_logs_status,
            listOfNotNull(status, e.durationMs?.let(::duration), e.error).joinToString("\n"),
        )
        if (e.responseCode == null) return listOf(head)
        return listOf(
            head,
            section(R.string.home_server_logs_headers, e.responseHeaders),
            section(R.string.home_server_logs_body, e.responseBody?.let(::body).orEmpty()),
        )
    }

    private fun section(title: Int, text: String) =
        LogSection(app.getString(title), text.ifBlank { app.getString(R.string.home_server_logs_empty_section) })

    private fun body(text: String): String {
        val pretty = runCatching { PrettyJson.encodeToString(JsonElement.serializer(), PrettyJson.parseToJsonElement(text)) }.getOrDefault(text)
        return if (pretty.length <= MAX_SHOWN_BODY) pretty
        else pretty.take(MAX_SHOWN_BODY) + "\n\n" + app.getString(R.string.home_server_logs_shortened)
    }

    private companion object {
        /** Longer text takes too long to lay out; the export has all that is stored. */
        const val MAX_SHOWN_BODY = 20_000
        val PrettyJson = Json { prettyPrint = true }
    }
}
