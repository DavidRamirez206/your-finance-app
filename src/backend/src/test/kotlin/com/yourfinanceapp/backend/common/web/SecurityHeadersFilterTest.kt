package com.yourfinanceapp.backend.common.web

import jakarta.servlet.FilterChain
import org.junit.jupiter.api.Test
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The first filter without a server: paths in normal form and bodies read past 1 MiB (NFR-SEC, BR-XCT-020). */
class SecurityHeadersFilterTest {
    private val filter = SecurityHeadersFilter()

    @Test
    fun `NFR-SEC-001 only paths in normal form reach a handler`() {
        assertTrue(SecurityHeadersFilter.normal("/v1/commands"))
        for (uri in listOf("v1/commands", "/v1//commands", "/v1\\commands", "/v1/commands;jsessionid=1", "/v1/%2e%2e/admin", "/v1/%2F", "/v1/%5c", "/v1/a%00", "/v1/../admin", "/v1/./commands")) {
            assertFalse(SecurityHeadersFilter.normal(uri), uri)
        }
    }

    private fun readThrough(body: ByteArray, read: (MockHttpServletRequest, jakarta.servlet.ServletRequest) -> Unit): MockHttpServletResponse {
        // The declared length does not say it, as with a chunked body.
        val request = object : MockHttpServletRequest("POST", "/v1/commands") {
            override fun getContentLengthLong(): Long = -1
        }.apply { setContent(body) }
        val response = MockHttpServletResponse()
        filter.doFilter(request, response, FilterChain { wrapped, _ -> read(request, wrapped) })
        return response
    }

    @Test
    fun `NFR-SEC-001 a body that grows past 1 MiB while it is read is stopped, byte by byte or in blocks`() {
        val big = ByteArray((SecurityHeadersFilter.MAX_BODY_BYTES + 1).toInt())
        assertFailsWith<RequestTooLarge> {
            readThrough(big) { _, wrapped ->
                val stream = wrapped.inputStream
                while (stream.read() >= 0) Unit
            }
        }
        assertFailsWith<RequestTooLarge> {
            readThrough(big) { _, wrapped -> wrapped.inputStream.readAllBytes() }
        }
    }

    @Test
    fun `NFR-SEC-001 a body within the limit is read whole, with its end, and the answer carries the headers`() {
        var text = ""
        var finished = false
        val response = readThrough("{\"a\":1}".toByteArray()) { _, wrapped ->
            text = wrapped.reader.readText()
            finished = wrapped.inputStream.isFinished
            assertEquals(-1, wrapped.inputStream.read())
            assertTrue(wrapped.inputStream.isReady)
        }
        assertEquals("{\"a\":1}", text)
        assertTrue(finished)
        assertEquals("nosniff", response.getHeader("X-Content-Type-Options"))
        assertEquals("no-store", response.getHeader("Cache-Control"))
    }
}
