package com.lagradost.cloudstream3.homeserver

import okhttp3.Headers
import okhttp3.Interceptor
import okhttp3.MediaType
import okhttp3.RequestBody
import okhttp3.Response
import okio.Buffer
import okio.BufferedSink
import okio.ForwardingSink
import okio.buffer

/**
 * Records every exchange in [sink]. An application interceptor on purpose: it also sees requests that never got a
 * connection (DNS, refused, timeout). Binary bodies (video parts) are only measured, never copied.
 */
class HomeServerLogInterceptor(private val sink: HomeServerLogSink) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val body = request.body
        val startNs = System.nanoTime()
        fun elapsedMs() = (System.nanoTime() - startNs) / 1_000_000

        var entry = HomeServerLogEntry(
            startedAt = System.currentTimeMillis(),
            method = request.method,
            url = request.url.toString(),
            requestHeaders = request.headers.toLines(),
            requestMimeType = body?.contentType()?.toString(),
            requestBody = body?.takeIf { it.contentType().isText() }?.readText(),
            requestSize = body?.contentLength() ?: -1,
        )
        entry = entry.copy(id = sink.begin(entry))

        var sent = 0L
        val measured = if (body == null) request else {
            request.newBuilder().method(request.method, ProgressBody(body) { sent = it }).build()
        }
        val response = try {
            chain.proceed(measured)
        } catch (t: Throwable) {
            sink.finish(entry.copy(durationMs = elapsedMs(), requestSent = sent, error = t.describe()))
            throw t
        }

        entry = entry.copy(
            // What really went out, with the headers OkHttp adds (Host, Content-Length, ...).
            requestHeaders = (response.networkResponse?.request ?: request).headers.toLines(),
            requestSent = sent,
            protocol = response.protocol.toString(),
            responseCode = response.code,
            responseMessage = response.message,
            responseHeaders = response.headers.toLines(),
            responseMimeType = response.body.contentType()?.toString(),
            responseSize = response.body.contentLength(),
        )
        val type = response.body.contentType()
        if (type == null || type.isText()) {
            try {
                // Leaves the body unread for the caller.
                val peeked = response.peekBody(MAX_BODY_BYTES + 1).source().buffer
                val size = if (entry.responseSize >= 0) entry.responseSize else peeked.size.takeIf { it <= MAX_BODY_BYTES } ?: -1
                entry = entry.copy(responseBody = peeked.readLimited(size), responseSize = size)
            } catch (e: Exception) {
                // The caller gets the same error when it reads the body.
                entry = entry.copy(error = e.describe())
            }
        }
        sink.finish(entry.copy(durationMs = elapsedMs()))
        return response
    }

    private fun RequestBody.readText(): String? =
        runCatching { Buffer().also(::writeTo).let { it.readLimited(it.size) } }.getOrNull()

    private fun Buffer.readLimited(total: Long): String =
        if (size <= MAX_BODY_BYTES) readUtf8()
        else readUtf8(MAX_BODY_BYTES) + "\n[truncated" + (if (total >= 0) ", $total bytes in total]" else "]")

    private fun MediaType?.isText(): Boolean =
        this != null && (type == "text" || TEXT_SUBTYPES.any { subtype.contains(it, ignoreCase = true) })

    private fun Headers.toLines() = joinToString("\n") { (name, value) -> "$name: $value" }

    private fun Throwable.describe() = listOfNotNull(javaClass.simpleName, message).joinToString(": ")

    private companion object {
        /** Request and response body must fit together in one 2 MB row window of the Android database. */
        const val MAX_BODY_BYTES = 256L * 1024
        val TEXT_SUBTYPES = listOf("json", "xml", "x-www-form-urlencoded")
    }
}

/** Reports the bytes handed to the socket so far (cumulative for this request). */
internal class ProgressBody(
    private val delegate: RequestBody,
    private val onProgress: (Long) -> Unit,
) : RequestBody() {
    override fun contentType() = delegate.contentType()
    override fun contentLength() = delegate.contentLength()
    override fun writeTo(sink: BufferedSink) {
        val counting = object : ForwardingSink(sink) {
            var written = 0L
            override fun write(source: Buffer, byteCount: Long) {
                super.write(source, byteCount)
                written += byteCount
                onProgress(written)
            }
        }
        val buffered = counting.buffer()
        delegate.writeTo(buffered)
        buffered.flush()
    }
}
