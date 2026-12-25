package com.lagradost.cloudstream3.homeserver

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException

class HomeServerLogTest {
    private class FakeSink : HomeServerLogSink {
        val begun = mutableListOf<HomeServerLogEntry>()
        val finished = mutableListOf<HomeServerLogEntry>()
        override fun begin(entry: HomeServerLogEntry): Long { begun += entry; return 7 }
        override fun finish(entry: HomeServerLogEntry) { finished += entry }
    }

    private val sink = FakeSink()

    private fun client(server: Interceptor) =
        OkHttpClient.Builder().addInterceptor(HomeServerLogInterceptor(sink)).addInterceptor(server).build()

    private fun answer(chain: Interceptor.Chain, body: String, code: Int = 200): Response {
        chain.request().body?.writeTo(Buffer())
        return Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("msg")
            .header("ETag", "\"abc\"").body(body.toResponseBody("application/json".toMediaType())).build()
    }

    @Test
    fun jsonExchangeIsStoredAndStaysReadable() {
        val request = Request.Builder().url("https://home.lan/api/v1/library/uploads?a=1")
            .post("{\"title\":\"Żółć\"}".toRequestBody("application/json".toMediaType())).build()
        val text = client { answer(it, "{\"id\":\"x\"}") }.newCall(request).execute().use { it.body.string() }

        assertEquals("{\"id\":\"x\"}", text)
        assertTrue(sink.begun.single().isRunning)
        val entry = sink.finished.single()
        assertEquals(7, entry.id)
        assertEquals("{\"title\":\"Żółć\"}", entry.requestBody)
        assertEquals("{\"id\":\"x\"}", entry.responseBody)
        assertEquals(10, entry.responseSize)
        assertTrue(entry.responseHeaders.contains("ETag: \"abc\""))
        assertTrue(entry.isSuccess)
    }

    @Test
    fun videoPartIsMeasuredButNotStored() {
        val request = Request.Builder().url("https://s3.lan/part").put(ByteArray(100_000).toRequestBody(null)).build()
        client { answer(it, "") }.newCall(request).execute().close()

        val entry = sink.finished.single()
        assertNull(entry.requestBody)
        assertEquals(100_000, entry.requestSize)
        assertEquals(100_000, entry.requestSent)
    }

    @Test
    fun brokenConnectionIsStoredAndRethrown() {
        val request = Request.Builder().url("https://s3.lan/part").put(ByteArray(10).toRequestBody(null)).build()
        val thrown = runCatching { client { throw IOException("reset") }.newCall(request).execute() }.exceptionOrNull()

        assertEquals("reset", thrown?.message)
        val entry = sink.finished.single()
        assertEquals("IOException: reset", entry.error)
        assertEquals(0, entry.requestSent)
        assertNull(entry.responseCode)
        assertFalse(entry.isRunning)
    }

    @Test
    fun longBodyIsTruncatedOnlyInTheLog() {
        val long = "x".repeat(300 * 1024)
        val text = client { answer(it, long) }.newCall(Request.Builder().url("https://home.lan/").build()).execute().use { it.body.string() }

        assertEquals(long, text)
        val entry = sink.finished.single()
        assertEquals(300L * 1024, entry.responseSize)
        assertTrue(entry.responseBody!!.endsWith("[truncated, 307200 bytes in total]"))
    }

    @Test
    fun harHasTheStandardStructure() {
        val out = ByteArrayOutputStream()
        HomeServerHar.write(
            out,
            sequenceOf(
                HomeServerLogEntry(
                    startedAt = 0, durationMs = 12, method = "POST", url = "https://home.lan/x?a=1&b=%C5%82",
                    requestHeaders = "Host: home.lan\nX-Url: a: b", requestMimeType = "application/json", requestBody = "{}", requestSize = 2,
                    protocol = "h2", responseCode = 200, responseBody = "\"ok\"", responseSize = 4,
                ),
                HomeServerLogEntry(startedAt = 1, durationMs = 5, method = "PUT", url = "https://s3.lan/p", requestSize = 9, requestSent = 3, error = "reset"),
            ),
        )
        val log = Json.parseToJsonElement(out.toString("UTF-8")).jsonObject.getValue("log").jsonObject
        assertEquals("1.2", log.getValue("version").jsonPrimitive.content)
        val entries = log.getValue("entries").jsonArray.map { it.jsonObject }
        assertEquals(2, entries.size)

        val request = entries[0].getValue("request").jsonObject
        assertEquals("1970-01-01T00:00:00Z", entries[0].getValue("startedDateTime").jsonPrimitive.content)
        assertEquals("ł", request.getValue("queryString").jsonArray[1].jsonObject.getValue("value").jsonPrimitive.content)
        assertEquals("a: b", request.getValue("headers").jsonArray[1].jsonObject.getValue("value").jsonPrimitive.content)
        assertEquals("{}", request.getValue("postData").jsonObject.getValue("text").jsonPrimitive.content)

        assertEquals("0", entries[1].getValue("response").jsonObject.getValue("status").jsonPrimitive.content)
        assertEquals("reset", entries[1].getValue("comment").jsonPrimitive.content)
    }
}
