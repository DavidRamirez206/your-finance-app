package com.yourfinanceapp.backend.common.security

import com.google.auth.oauth2.GoogleCredentials
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import jakarta.servlet.http.HttpServletRequest
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Component

/** The signed-in person, as the identity provider knows them (ADR-0010). */
data class VerifiedIdentity(
    val firebaseUid: String,
    val email: String?,
    val emailVerified: Boolean,
    /** How the person signed in: `password`, `google.com`… */
    val provider: String = PASSWORD,
    val displayName: String? = null,
) {
    val signedInWithGoogle: Boolean get() = provider == GOOGLE

    companion object {
        const val PASSWORD = "password"
        const val GOOGLE = "google.com"
    }
}

/** Tells who is calling, or null when the request carries no valid credentials. */
interface TokenVerifier {
    fun authenticate(request: HttpServletRequest): VerifiedIdentity?
}

/** Verifies the Firebase ID token of the `Authorization: Bearer` header, including revocation. */
@Component
@ConditionalOnProperty(name = ["yfa.auth.mode"], havingValue = "firebase", matchIfMissing = true)
class FirebaseTokenVerifier : TokenVerifier {
    private val auth: FirebaseAuth by lazy {
        val app = FirebaseApp.getApps().firstOrNull()
            ?: FirebaseApp.initializeApp(FirebaseOptions.builder().setCredentials(GoogleCredentials.getApplicationDefault()).build())
        FirebaseAuth.getInstance(app)
    }

    override fun authenticate(request: HttpServletRequest): VerifiedIdentity? {
        val header = request.getHeader("Authorization") ?: return null
        if (!header.startsWith(BEARER)) return null
        return try {
            val token = auth.verifyIdToken(header.substring(BEARER.length).trim(), true)
            val provider = (token.claims["firebase"] as? Map<*, *>)?.get("sign_in_provider") as? String
            VerifiedIdentity(token.uid, token.email, token.isEmailVerified, provider ?: VerifiedIdentity.PASSWORD, token.name)
        } catch (e: FirebaseAuthException) {
            null
        }
    }

    private companion object {
        const val BEARER = "Bearer "
    }
}

/**
 * Local runs and tests only (`yfa.auth.mode=fake`): the header `X-Test-Firebase-Uid` names the caller.
 * Never enable it on a deployed service.
 */
@Component
@ConditionalOnProperty(name = ["yfa.auth.mode"], havingValue = "fake")
class FakeTokenVerifier : TokenVerifier {
    init {
        LoggerFactory.getLogger(javaClass).warn("Fake authentication is active: requests are trusted by header")
    }

    override fun authenticate(request: HttpServletRequest): VerifiedIdentity? {
        val uid = request.getHeader(HEADER)?.trim().orEmpty()
        if (uid.isEmpty()) return null
        return VerifiedIdentity(
            firebaseUid = uid,
            email = request.getHeader(EMAIL_HEADER) ?: "$uid@example.test",
            emailVerified = request.getHeader(VERIFIED_HEADER) != "false",
            provider = request.getHeader(PROVIDER_HEADER) ?: VerifiedIdentity.PASSWORD,
        )
    }

    companion object {
        const val HEADER = "X-Test-Firebase-Uid"
        const val EMAIL_HEADER = "X-Test-Email"
        const val VERIFIED_HEADER = "X-Test-Email-Verified"
        const val PROVIDER_HEADER = "X-Test-Provider"
    }
}
