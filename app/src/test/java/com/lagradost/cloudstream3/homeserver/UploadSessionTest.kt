package com.lagradost.cloudstream3.homeserver

import org.junit.Assert.assertEquals
import org.junit.Test

class UploadSessionTest {
    private fun session(parts: Int) =
        UploadSession("id", partSize = 10, size = 25, parts = (1..parts).map { UploadedPart(it, "etag") })

    @Test
    fun resumesAfterTheLastSentPart() {
        assertEquals(0, session(0).sentBytes())
        assertEquals(20, session(2).sentBytes())
    }

    /** All parts sent but not assembled (e.g. the server answered 409): the short last part counts as it is. */
    @Test
    fun allPartsSentIsTheWholeFile() = assertEquals(25, session(3).sentBytes())
}
