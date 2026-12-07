package com.yourfinanceapp.backend.common.security

import com.yourfinanceapp.backend.common.db.UserTransaction
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter
import java.util.UUID

/**
 * Every request except the health check and the scheduler's job calls (which carry their own token)
 * must come from a signed-in person with a profile. The app user
 * id is left in the request for the controllers ([CurrentUser.ATTRIBUTE]).
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
class AuthenticationFilter(
    private val verifier: TokenVerifier,
    private val userTransaction: UserTransaction,
) : OncePerRequestFilter() {

    override fun shouldNotFilter(request: HttpServletRequest): Boolean = request.requestURI == "/health" || request.requestURI.startsWith("/internal/")

    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, chain: FilterChain) {
        val identity = verifier.authenticate(request)
            ?: return refuse(response, HttpServletResponse.SC_UNAUTHORIZED, "unauthenticated")
        request.setAttribute(CurrentUser.IDENTITY, identity)
        val userId = userTransaction.resolveUserId(identity.firebaseUid)
        if (userId == null) {
            // Only completing the registration is possible before the profile exists.
            if (request.requestURI == PROFILE_PATH && request.method == "POST") return chain.doFilter(request, response)
            return refuse(response, HttpServletResponse.SC_FORBIDDEN, "profile_required")
        }
        request.setAttribute(CurrentUser.ATTRIBUTE, userId)
        chain.doFilter(request, response)
    }

    companion object {
        const val PROFILE_PATH = "/v1/profile"
    }

    private fun refuse(response: HttpServletResponse, status: Int, error: String) {
        response.status = status
        response.contentType = MediaType.APPLICATION_JSON_VALUE
        response.writer.write("""{"error":"$error"}""")
    }
}

object CurrentUser {
    const val ATTRIBUTE = "yfa.userId"
    const val IDENTITY = "yfa.identity"

    fun identity(request: HttpServletRequest): VerifiedIdentity = request.getAttribute(IDENTITY) as VerifiedIdentity

    /** Null only on the registration call, before the profile exists. */
    fun orNull(request: HttpServletRequest): UUID? = request.getAttribute(ATTRIBUTE) as UUID?

    fun of(request: HttpServletRequest): UUID = request.getAttribute(ATTRIBUTE) as UUID
}
