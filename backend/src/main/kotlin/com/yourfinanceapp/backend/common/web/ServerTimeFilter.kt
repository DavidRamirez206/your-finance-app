package com.yourfinanceapp.backend.common.web

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter
import java.time.Clock

/** Every response carries the server time, which devices use to correct their clock (ADR-0004). */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class ServerTimeFilter(private val clock: Clock) : OncePerRequestFilter() {
    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, chain: FilterChain) {
        response.setHeader(HEADER, clock.instant().toString())
        chain.doFilter(request, response)
    }

    companion object {
        const val HEADER = "Server-Time"
    }
}
