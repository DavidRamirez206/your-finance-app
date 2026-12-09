package com.yourfinanceapp.backend.profile

import com.yourfinanceapp.backend.profile.infrastructure.IdentityDirectory
import com.yourfinanceapp.backend.profile.infrastructure.PasswordRecoveryController
import com.yourfinanceapp.backend.profile.infrastructure.RecoveryRequest
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import org.springframework.mock.web.MockHttpServletRequest

/** Password recovery (FR-AUT-005, ADR-0026) on its own: the answer never changes, whatever happens behind it. */
class PasswordRecoveryTest {
    private class Directory : IdentityDirectory {
        val accounts = mutableMapOf<String, Set<String>>()
        val sent = mutableListOf<String>()
        var failing = false

        override fun providers(email: String): Set<String>? {
            if (failing) throw IllegalStateException("identity provider unavailable")
            return accounts[email]
        }

        override fun sendRecovery(email: String) {
            sent += email
        }
    }

    private class MovableClock(var now: Instant) : Clock() {
        override fun getZone() = ZoneOffset.UTC
        override fun withZone(zone: java.time.ZoneId?) = this
        override fun instant() = now
    }

    private val directory = Directory().apply { accounts["ana@example.com"] = setOf("password", "google.com") }
    private val clock = MovableClock(Instant.parse("2026-03-10T12:00:00Z"))
    private val controller = PasswordRecoveryController(directory, clock)

    private fun recover(email: String?, address: String = "198.51.100.1"): Int =
        controller.recover(RecoveryRequest(email), MockHttpServletRequest().apply { remoteAddr = address }).statusCode.value()

    @Test
    fun `AC-AUT-005-03 malformed, missing and unknown emails get the same answer and send nothing`() {
        for (email in listOf(null, "", "not an email", "<a>@example.com", "nobody@example.com")) assertEquals(204, recover(email), "$email")
        assertEquals(emptyList(), directory.sent)
    }

    @Test
    fun `BR-AUT-015 an account with only Google gets no email`() {
        directory.accounts["luis@gmail.com"] = setOf("google.com")
        assertEquals(204, recover("luis@gmail.com"))
        assertEquals(emptyList(), directory.sent)
    }

    @Test
    fun `NFR-REL-002 the identity provider failing still answers 204`() {
        directory.failing = true
        assertEquals(204, recover("ana@example.com"))
        assertEquals(emptyList(), directory.sent)
        directory.failing = false
        assertEquals(204, recover("ana@example.com"))
        assertEquals(listOf("ana@example.com"), directory.sent)
    }

    @Test
    fun `ADR-0026 five per address per hour - the sixth waits until the first is an hour old, other addresses are not affected`() {
        repeat(6) { assertEquals(204, recover("ana@example.com")) }
        assertEquals(5, directory.sent.size)
        assertEquals(204, recover("ana@example.com", address = "198.51.100.2"))
        assertEquals(6, directory.sent.size)
        clock.now = clock.now.plus(Duration.ofHours(1)).minusSeconds(1)
        recover("ana@example.com")
        assertEquals(6, directory.sent.size)
        clock.now = clock.now.plusSeconds(1)
        recover("ana@example.com")
        assertEquals(7, directory.sent.size)
    }
}
