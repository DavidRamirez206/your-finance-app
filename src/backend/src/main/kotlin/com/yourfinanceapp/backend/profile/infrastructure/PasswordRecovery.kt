package com.yourfinanceapp.backend.profile.infrastructure

import com.google.firebase.auth.AuthErrorCode
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.yourfinanceapp.backend.common.firebase.FirebaseApps
import com.yourfinanceapp.backend.common.security.FakeTokenVerifier
import com.yourfinanceapp.rules.auth.Credentials
import com.yourfinanceapp.rules.RuleResult
import jakarta.servlet.http.HttpServletRequest
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.core.env.Environment
import org.springframework.http.ResponseEntity
import org.springframework.stereotype.Component
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

/** The identity provider's accounts, looked up by email (ADR-0026). */
interface IdentityDirectory {
    /** Ways the account of [email] signs in (`password`, `google.com`), or null when there is none. */
    fun providers(email: String): Set<String>?

    /** Asks the identity provider to send its password recovery email. */
    fun sendRecovery(email: String)
}

@Component
@ConditionalOnProperty(name = ["yfa.auth.mode"], havingValue = "firebase", matchIfMissing = true)
class FirebaseIdentityDirectory(@Value("\${yfa.auth.web-api-key:}") private val webApiKey: String) : IdentityDirectory {
    private val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()

    override fun providers(email: String): Set<String>? = try {
        FirebaseAuth.getInstance(FirebaseApps.default()).getUserByEmail(email).providerData.map { it.providerId }.toSet()
    } catch (e: FirebaseAuthException) {
        if (e.authErrorCode == AuthErrorCode.USER_NOT_FOUND) null else throw e
    }

    override fun sendRecovery(email: String) {
        check(webApiKey.isNotBlank()) { "the Web API key is not configured" }
        val body = """{"requestType":"PASSWORD_RESET","email":${com.fasterxml.jackson.databind.node.TextNode(email)}}"""
        val request = HttpRequest.newBuilder(URI.create("https://identitytoolkit.googleapis.com/v1/accounts:sendOobCode?key=$webApiKey"))
            .timeout(Duration.ofSeconds(10)).header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body)).build()
        val status = client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode()
        check(status in 200..299) { "identity toolkit answered $status" }
    }
}

/** Local runs only, with the fake token verifier: accounts are declared by the test and emails recorded. */
@Component
@ConditionalOnProperty(name = ["yfa.auth.mode"], havingValue = "fake")
class FakeIdentityDirectory(environment: Environment) : IdentityDirectory {
    init {
        check(FakeTokenVerifier.LOCAL_PROFILE in environment.activeProfiles)
    }

    val accounts = ConcurrentHashMap<String, Set<String>>()
    val sent = CopyOnWriteArrayList<String>()

    override fun providers(email: String): Set<String>? = accounts[email.lowercase()]

    override fun sendRecovery(email: String) {
        sent += email.lowercase()
    }
}

data class RecoveryRequest(val email: String? = null)

/**
 * `POST /v1/password-recovery` (FR-AUT-005, BR-AUT-015, ADR-0026): without a session. The recovery email
 * goes only to an account that has a password; the answer is always 204, so nothing is revealed. At most
 * 5 requests per address per hour; the rest are answered the same and send nothing.
 */
@RestController
class PasswordRecoveryController(private val directory: IdentityDirectory, private val clock: Clock) {
    private val requests = ConcurrentHashMap<String, MutableList<Instant>>()

    @PostMapping("/v1/password-recovery")
    fun recover(@RequestBody body: RecoveryRequest, request: HttpServletRequest): ResponseEntity<Void> {
        val email = (body.email?.let(Credentials::checkEmail) as? RuleResult.Ok)?.value
        if (email != null && allowed(request.remoteAddr)) {
            try {
                if (directory.providers(email)?.contains(PASSWORD) == true) directory.sendRecovery(email)
            } catch (e: RuntimeException) {
                // Still the same answer; the user can ask again.
                LoggerFactory.getLogger(javaClass).warn("password recovery failed error={}", e.javaClass.simpleName)
            }
        }
        return ResponseEntity.noContent().build()
    }

    private fun allowed(address: String): Boolean {
        val now = clock.instant()
        val times = requests.computeIfAbsent(address) { mutableListOf() }
        synchronized(times) {
            times.removeIf { Duration.between(it, now) >= WINDOW }
            if (times.size >= MAX_PER_WINDOW) return false
            times += now
            return true
        }
    }

    private companion object {
        const val PASSWORD = "password"
        const val MAX_PER_WINDOW = 5
        val WINDOW: Duration = Duration.ofHours(1)
    }
}
