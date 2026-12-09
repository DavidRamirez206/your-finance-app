package com.yourfinanceapp.backend.common.security

import com.yourfinanceapp.backend.common.web.ErrorHandling
import org.slf4j.LoggerFactory
import com.yourfinanceapp.backend.common.db.UserTransaction
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import java.util.UUID
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter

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

    // Paths reach here in normal form (SecurityHeadersFilter), so the raw URI is the endpoint that will run.
    override fun shouldNotFilter(request: HttpServletRequest): Boolean =
        request.requestURI == "/health" || request.requestURI.startsWith("/internal/") || request.requestURI == PASSWORD_RECOVERY_PATH

    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, chain: FilterChain) {
        val identity = try {
            verifier.authenticate(request)
        } catch (e: RuntimeException) {
            // The identity provider cannot be reached or is not configured: not the caller's fault.
            LoggerFactory.getLogger(javaClass).warn("token verification failed error={}", ErrorHandling.rootClass(e))
            return refuse(response, HttpServletResponse.SC_SERVICE_UNAVAILABLE, "unavailable")
        } ?: return refuse(response, HttpServletResponse.SC_UNAUTHORIZED, "unauthenticated")
        request.setAttribute(CurrentUser.IDENTITY, identity)
        val registering = request.requestURI == PROFILE_PATH && request.method == "POST"
        // BR-AUT-006: a password account uses nothing until its email is verified; a Google email is (BR-AUT-014).
        if (!identity.emailVerified && !identity.signedInWithGoogle && !registering) {
            return refuse(response, HttpServletResponse.SC_FORBIDDEN, "email_not_verified")
        }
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

        /** ADR-0026: asked before signing in, so it carries no token. */
        const val PASSWORD_RECOVERY_PATH = "/v1/password-recovery"
    }

    private fun refuse(response: HttpServletResponse, status: Int, error: String) {
        if (status == HttpServletResponse.SC_SERVICE_UNAVAILABLE) response.setHeader("Retry-After", ErrorHandling.RETRY_AFTER_SECONDS)
        ErrorHandling.write(response, status, error)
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
