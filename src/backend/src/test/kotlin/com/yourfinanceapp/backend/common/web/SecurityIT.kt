package com.yourfinanceapp.backend.common.web

import com.yourfinanceapp.backend.common.security.FakeTokenVerifier
import com.yourfinanceapp.backend.notifications.application.RemindersJob
import com.yourfinanceapp.backend.support.IntegrationTest
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.dao.DataAccessResourceFailureException
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post

/** NFR-SEC: what any caller can try, and what an error tells them. */
class SecurityIT : IntegrationTest() {
    @Autowired private lateinit var reminders: RemindersJob

    @Test
    fun `NFR-SEC paths not in normal form are refused before any filter decides`() {
        for (path in listOf("/internal/../v1/profile", "/health/./x", "//v1/profile", "/internal/%2e%2e/v1/profile", "/internal/..;/v1/profile")) {
            val answer = mockMvc.perform(get("/health").with { it.requestURI = path; it }).andReturn().response
            assertEquals(400, answer.status, path)
        }
    }

    @Test
    fun `NFR-SEC every answer carries the security headers`() {
        val answer = mockMvc.perform(get("/health")).andReturn().response
        assertEquals("nosniff", answer.getHeader("X-Content-Type-Options"))
        assertEquals("DENY", answer.getHeader("X-Frame-Options"))
        assertEquals("no-store", answer.getHeader("Cache-Control"))
        assertNotNull(answer.getHeader("Strict-Transport-Security"))
        assertNotNull(answer.getHeader("Content-Security-Policy"))
    }

    @Test
    fun `NFR-SEC a body over 1 MiB is refused`() {
        val user = registerUser()
        val big = "{\"pad\":\"" + "x".repeat(1_100_000) + "\"}"
        val answer = mockMvc.perform(
            post("/v1/commands").header(FakeTokenVerifier.HEADER, user.firebaseUid).contentType(MediaType.APPLICATION_JSON).content(big),
        ).andReturn().response
        assertEquals(413, answer.status)
    }

    @Test
    fun `NFR-SEC a malformed request answers 400 with a code and nothing else`() {
        val user = registerUser()
        val answer = mockMvc.perform(get("/v1/changes").param("since", "not-a-number").header(FakeTokenVerifier.HEADER, user.firebaseUid))
            .andReturn().response
        assertEquals(400, answer.status)
        assertEquals("""{"error":"bad_request"}""", answer.contentAsString)
    }

    @Test
    fun `NFR-SEC an unexpected error answers a reference, never its message`() {
        val answer = ErrorHandling().unexpected(IllegalStateException("row of jane@example.com"))
        assertEquals(500, answer.statusCode.value())
        assertEquals("internal", answer.body!!.error)
        assertNotNull(answer.body!!.reference)
        assertFalse(answer.body.toString().contains("jane"))
        assertFalse(ErrorHandling.frames(IllegalStateException("jane@example.com")).contains("jane"))
    }

    @Test
    fun `NFR-SEC a database that cannot answer gives 503 and Retry-After, so the device tries again`() {
        val answer = ErrorHandling().unavailable(DataAccessResourceFailureException("connection refused to db.example"))
        assertEquals(503, answer.statusCode.value())
        assertEquals("30", answer.headers.getFirst("Retry-After"))
        assertEquals("unavailable", answer.body!!.error)
    }

    @Test
    fun `NFR-SEC one user's bad data does not stop the hourly job for the others`() {
        val broken = registerUser()
        val fine = registerUser()
        // A zone the runtime does not know falls back to the default; it never stops the run.
        asUser(broken) { it.sql("update app.app_user set time_zone = 'Mars/Olympus' where id = ?").param(broken.id).update() }
        reminders.run(Instant.parse("2026-03-11T01:00:00Z"))
        val usage = asUser(fine) { it.sql("select count(*) from app.notification where type = 'usage_reminder'").query(Int::class.java).single() }
        assertEquals(1, usage)
    }
}
