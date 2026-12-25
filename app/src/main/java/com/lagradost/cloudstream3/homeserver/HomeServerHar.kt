package com.lagradost.cloudstream3.homeserver

import com.lagradost.cloudstream3.BuildConfig
import kotlinx.serialization.json.JsonArrayBuilder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.OutputStream
import java.net.URLEncoder
import java.time.Instant

/** HAR 1.2 export of the home server log (opens in browser dev tools, Charles, Proxyman, ...). */
object HomeServerHar {
    fun write(out: OutputStream, entries: Sequence<HomeServerLogEntry>) {
        val writer = out.bufferedWriter()
        val creator = buildJsonObject {
            put("name", "CloudStream")
            put("version", BuildConfig.VERSION_NAME)
        }
        writer.write("""{"log":{"version":"1.2","creator":$creator,"entries":[""")
        entries.forEachIndexed { index, entry ->
            if (index > 0) writer.write(",")
            writer.write("\n")
            writer.write(entry(entry).toString())
        }
        writer.write("\n]}}")
        writer.flush()
    }

    private fun entry(e: HomeServerLogEntry): JsonObject = buildJsonObject {
        val time = e.durationMs ?: 0
        val httpVersion = e.protocol?.uppercase().orEmpty()
        put("startedDateTime", Instant.ofEpochMilli(e.startedAt).toString())
        put("time", time)
        putJsonObject("request") {
            put("method", e.method)
            // Readers expect a valid URL.
            put("url", if (e.method == HomeServerLog.UPLOAD) "upload://local/" + URLEncoder.encode(e.url, "UTF-8") else e.url)
            put("httpVersion", httpVersion)
            putJsonArray("cookies") {}
            putJsonArray("headers") { addHeaders(e.requestHeaders) }
            putJsonArray("queryString") {
                e.url.toHttpUrlOrNull()?.let { url ->
                    for (i in 0 until url.querySize) addPair(url.queryParameterName(i), url.queryParameterValue(i).orEmpty())
                }
            }
            put("headersSize", -1)
            put("bodySize", e.requestSize)
            if (e.requestSize > 0) putJsonObject("postData") {
                put("mimeType", e.requestMimeType ?: "application/octet-stream")
                put("text", e.requestBody.orEmpty())
                if (e.requestBody == null) put("comment", "Binary body not stored, sent ${e.requestSent} of ${e.requestSize} bytes")
            }
        }
        putJsonObject("response") {
            put("status", e.responseCode ?: 0)
            put("statusText", e.responseMessage.orEmpty())
            put("httpVersion", httpVersion)
            putJsonArray("cookies") {}
            putJsonArray("headers") { addHeaders(e.responseHeaders) }
            putJsonObject("content") {
                put("size", e.responseSize.coerceAtLeast(0))
                put("mimeType", e.responseMimeType.orEmpty())
                e.responseBody?.let { put("text", it) }
            }
            put("redirectURL", "")
            put("headersSize", -1)
            put("bodySize", e.responseSize)
        }
        putJsonObject("cache") {}
        putJsonObject("timings") {
            put("send", 0)
            put("wait", time)
            put("receive", 0)
        }
        (e.error ?: "Still running".takeIf { e.isRunning })?.let { put("comment", it) }
    }

    private fun JsonArrayBuilder.addHeaders(lines: String) = lines.lineSequence().filter { it.isNotEmpty() }
        .forEach { addPair(it.substringBefore(": "), it.substringAfter(": ", "")) }

    private fun JsonArrayBuilder.addPair(name: String, value: String) {
        addJsonObject {
            put("name", name)
            put("value", value)
        }
    }
}
