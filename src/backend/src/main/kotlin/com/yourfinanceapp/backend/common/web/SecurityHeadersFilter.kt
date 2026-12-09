package com.yourfinanceapp.backend.common.web

import jakarta.servlet.FilterChain
import jakarta.servlet.ReadListener
import jakarta.servlet.ServletInputStream
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletRequestWrapper
import jakarta.servlet.http.HttpServletResponse
import java.io.BufferedReader
import java.io.InputStreamReader
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter

/** A request body went past [SecurityHeadersFilter.MAX_BODY_BYTES]. */
class RequestTooLarge : RuntimeException("request body too large")

/**
 * First filter of every request (NFR-SEC):
 * - refuses paths that are not in normal form (`..`, `//`, encoded separators), so no filter or mapping can
 *   be confused about which endpoint is called;
 * - refuses bodies over 1 MiB, by their declared length and while they are read;
 * - adds the headers an API answer needs: no caching, no content sniffing, no framing, HTTPS only.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class SecurityHeadersFilter : OncePerRequestFilter() {
    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, chain: FilterChain) {
        response.setHeader("X-Content-Type-Options", "nosniff")
        response.setHeader("X-Frame-Options", "DENY")
        response.setHeader("Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'")
        response.setHeader("Referrer-Policy", "no-referrer")
        response.setHeader("Cache-Control", "no-store")
        response.setHeader("Strict-Transport-Security", "max-age=31536000; includeSubDomains")
        if (!normal(request.requestURI) || hasNullCharacter(request)) return ErrorHandling.write(response, HttpServletResponse.SC_BAD_REQUEST, "bad_request")
        if (request.contentLengthLong > MAX_BODY_BYTES) return ErrorHandling.write(response, HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE, "too_large")
        chain.doFilter(LimitedRequest(request), response)
    }

    private class LimitedRequest(request: HttpServletRequest) : HttpServletRequestWrapper(request) {
        private val limited: ServletInputStream by lazy { LimitedStream(request.inputStream) }

        override fun getInputStream(): ServletInputStream = limited

        override fun getReader(): BufferedReader = BufferedReader(InputStreamReader(limited, characterEncoding ?: "UTF-8"))
    }

    private class LimitedStream(private val inner: ServletInputStream) : ServletInputStream() {
        private var read = 0L

        override fun read(): Int = inner.read().also { if (it >= 0) count(1) }

        override fun read(b: ByteArray, off: Int, len: Int): Int = inner.read(b, off, len).also { if (it > 0) count(it.toLong()) }

        private fun count(n: Long) {
            read += n
            if (read > MAX_BODY_BYTES) throw RequestTooLarge()
        }

        override fun isFinished() = inner.isFinished

        override fun isReady() = inner.isReady

        override fun setReadListener(listener: ReadListener?) = inner.setReadListener(listener)
    }

    companion object {
        const val MAX_BODY_BYTES = 1L shl 20

        // %00 too: a null character in a path or query never reaches a handler (BR-XCT-020).
        private val ENCODED_SEPARATOR = Regex("%2[eEfF]|%5[cC]|%00")

        /** A null character in a query parameter (decoded): PostgreSQL cannot take it (BR-XCT-020). */
        fun hasNullCharacter(request: HttpServletRequest): Boolean =
            request.queryString != null && request.parameterMap.values.any { values -> values.any { '\u0000' in it } }

        fun normal(uri: String): Boolean =
            uri.startsWith("/") && !uri.contains("//") && !uri.contains('\\') && !uri.contains(';') &&
                !ENCODED_SEPARATOR.containsMatchIn(uri) && uri.split('/').none { it == ".." || it == "." }
    }
}
