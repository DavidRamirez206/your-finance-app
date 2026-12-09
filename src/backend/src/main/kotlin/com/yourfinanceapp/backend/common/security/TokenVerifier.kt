package com.yourfinanceapp.backend.common.security

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.AuthErrorCode
import com.google.firebase.auth.FirebaseAuthException
import com.yourfinanceapp.backend.common.web.ServiceUnavailable
import com.yourfinanceapp.backend.common.firebase.FirebaseApps
import jakarta.servlet.http.HttpServletRequest
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.core.env.Environment
import org.springframework.stereotype.Component
import java.time.Instant

/** The signed-in person, as the identity provider knows them (ADR-0010). */
data class VerifiedIdentity(
    val firebaseUid: String,
    val email: String?,
    val emailVerified: Boolean,
    /** How the person signed in: `password`, `google.com`… */
    val provider: String = PASSWORD,
    val displayName: String? = null,
    /** When the person last signed in with their password or Google account (`auth_time`), ADR-0025. */
    val signedInAt: Instant? = null,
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
    init {
        LoggerFactory.getLogger(javaClass).info("Token verifier: firebase (ID tokens verified with Firebase Authentication)")
    }

    private val auth: FirebaseAuth by lazy {
        FirebaseAuth.getInstance(FirebaseApps.default())
    }

    override fun authenticate(request: HttpServletRequest): VerifiedIdentity? {
        val header = request.getHeader("Authorization") ?: return null
        if (!header.startsWith(BEARER)) return null
        return try {
            val token = auth.verifyIdToken(header.substring(BEARER.length).trim(), true)
            val provider = (token.claims["firebase"] as? Map<*, *>)?.get("sign_in_provider") as? String
            val signedInAt = (token.claims["auth_time"] as? Number)?.let { Instant.ofEpochSecond(it.toLong()) }
            VerifiedIdentity(token.uid, token.email, token.isEmailVerified, provider ?: VerifiedIdentity.PASSWORD, token.name, signedInAt)
        } catch (e: FirebaseAuthException) {
            // Expired, revoked, malformed or from another project: not signed in.
            if (e.authErrorCode == AuthErrorCode.CERTIFICATE_FETCH_FAILED) throw ServiceUnavailable(e)
            null
        } catch (e: IllegalArgumentException) {
            // An empty or garbled token.
            null
        }
    }

    private companion object {
        const val BEARER = "Bearer "
    }
}

/**
 * Local runs only (`yfa.auth.mode=fake` with the profile `local`): the header `X-Test-Firebase-Uid` names
 * the caller. With any set of profiles without `local` the application refuses to start.
 */
@Component
@ConditionalOnProperty(name = ["yfa.auth.mode"], havingValue = "fake")
class FakeTokenVerifier(environment: Environment) : TokenVerifier {
    init {
        check(LOCAL_PROFILE in environment.activeProfiles) {
            "yfa.auth.mode=fake is allowed only with the profile '$LOCAL_PROFILE'; active profiles: ${environment.activeProfiles.toList()}"
        }
        LoggerFactory.getLogger(javaClass).warn("Token verifier: fake (profile $LOCAL_PROFILE): requests are trusted by header")
    }

    override fun authenticate(request: HttpServletRequest): VerifiedIdentity? {
        val uid = request.getHeader(HEADER)?.trim().orEmpty()
        if (uid.isEmpty()) return null
        return VerifiedIdentity(
            firebaseUid = uid,
            // No header: a default email; an empty header: an identity without email.
            email = request.getHeader(EMAIL_HEADER).let { if (it == null) "$uid@example.test" else it.ifEmpty { null } },
            emailVerified = request.getHeader(VERIFIED_HEADER) != "false",
            provider = request.getHeader(PROVIDER_HEADER) ?: VerifiedIdentity.PASSWORD,
            signedInAt = request.getHeader(SIGNED_IN_AT_HEADER)?.let(Instant::parse),
        )
    }

    companion object {
        const val LOCAL_PROFILE = "local"
        const val HEADER = "X-Test-Firebase-Uid"
        const val EMAIL_HEADER = "X-Test-Email"
        const val VERIFIED_HEADER = "X-Test-Email-Verified"
        const val PROVIDER_HEADER = "X-Test-Provider"
        const val SIGNED_IN_AT_HEADER = "X-Test-Signed-In-At"
    }
}
