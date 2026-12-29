package com.yourfinanceapp.backend.profile

import com.fasterxml.jackson.databind.JsonNode
import com.yourfinanceapp.backend.common.security.FakeTokenVerifier
import com.yourfinanceapp.backend.support.IntegrationTest
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post

/** `POST /v1/profile` and `GET /v1/profile`: completing the registration (FR-AUT-001, FR-AUT-007, FR-AUT-015). */
class ProfileIT : IntegrationTest() {
    /** A person the identity provider knows and the app does not yet. */
    private class Person(val uid: String = "uid-" + UUID.randomUUID(), val email: String = "p" + UUID.randomUUID().toString().take(12) + "@gmail.com")

    private fun register(person: Person, body: Map<String, Any?>, provider: String = "google.com", verified: Boolean = true): Pair<Int, JsonNode> {
        val response = mockMvc.perform(
            post("/v1/profile")
                .header(FakeTokenVerifier.HEADER, person.uid).header(FakeTokenVerifier.EMAIL_HEADER, person.email)
                .header(FakeTokenVerifier.PROVIDER_HEADER, provider).header(FakeTokenVerifier.VERIFIED_HEADER, verified.toString())
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(body)),
        ).andReturn().response
        return response.status to mapper.readTree(response.contentAsString)
    }

    /** Names nobody else in the shared test database uses. */
    private fun names(): Map<String, Any?> = mapOf("firstName" to "Ana", "lastName" to "Z" + UUID.randomUUID().toString().replace("-", "").filter { it.isLetter() }.take(10))

    private val colombia = mapOf("country" to "CO", "localCurrency" to "COP")

    @Test
    fun `AC-AUT-015-01 and AC-CUR-001-01 first sign-in creates the account with its local currency`() {
        val person = Person()
        val who = names()
        val (status, profile) = register(person, who + colombia)
        assertEquals(201, status, profile.toString())
        assertEquals(person.email, profile.path("email").asText())
        assertEquals("CO", profile.path("country").asText())
        assertEquals("COP", profile.path("localCurrency").asText())
        assertEquals("ana." + (who["lastName"] as String).lowercase(), profile.path("username").asText())
        // She is signed in: the profile answers and the default data of a new user exists.
        val read = mockMvc.perform(get("/v1/profile").header(FakeTokenVerifier.HEADER, person.uid)).andReturn().response
        assertEquals(200, read.status)
        val userId = UUID.fromString(profile.path("id").asText())
        val seeded = userTransaction.run(userId) { db ->
            db.sql("select (select count(*) from app.category) > 0 and (select count(*) from app.user_currency) = 2").query(Boolean::class.java).single()
        }
        assertTrue(seeded)
    }

    @Test
    fun `AC-AUT-015-02 and AC-CUR-001-02 country and local currency required`() {
        val person = Person()
        val (status, answer) = register(person, names() + mapOf("country" to "CO"))
        assertEquals(422, status)
        assertEquals("BR-AUT-012", answer.path("ruleId").asText())
        assertEquals("localCurrency", answer.path("field").asText())
        assertEquals("BR-AUT-012", register(person, names() + mapOf("localCurrency" to "COP")).second.path("ruleId").asText())
        assertEquals("BR-AUT-012", register(person, names() + mapOf("country" to "CO", "localCurrency" to "ZZZ")).second.path("ruleId").asText())
        // No account exists: nothing else can be used.
        assertEquals(403, mockMvc.perform(get("/v1/profile").header(FakeTokenVerifier.HEADER, person.uid)).andReturn().response.status)
    }

    @Test
    fun `AC-AUT-015-04 Google email is verified`() {
        // Google is trusted for the email even when the token does not flag it; a password account is not.
        assertEquals(201, register(Person(), names() + colombia, provider = "google.com", verified = false).first)
        val (status, answer) = register(Person(), names() + colombia, provider = "password", verified = false)
        assertEquals(422, status)
        assertEquals("BR-AUT-006", answer.path("ruleId").asText())
    }

    @Test
    fun `AC-AUT-015-08 username collision`() {
        val who = names()
        val first = register(Person(), who + colombia).second.path("username").asText()
        val second = register(Person(), who + colombia).second.path("username").asText()
        assertEquals(first + "2", second)
    }

    @Test
    fun `AC-AUT-007-02 people of the same name who register at the same moment all get an account`() {
        val who = names()
        val together = CyclicBarrier(6)
        val pool = Executors.newFixedThreadPool(6)
        val answers = try {
            List(6) { pool.submit(Callable { together.await(); register(Person(), who + colombia) }) }.map { it.get(60, TimeUnit.SECONDS) }
        } finally {
            pool.shutdownNow()
        }
        assertEquals(List(6) { 201 }, answers.map { it.first }, answers.map { it.second }.toString())
        val base = "ana." + (who["lastName"] as String).lowercase()
        assertEquals(setOf(base) + (2..6).map { base + it }, answers.map { it.second.path("username").asText() }.toSet())
    }

    @Test
    fun `AC-AUT-007-01 derived`() {
        val who = mapOf("firstName" to "José María", "lastName" to "Ñ" + (names()["lastName"] as String))
        val (status, profile) = register(Person(), who + colombia, provider = "password")
        assertEquals(201, status, profile.toString())
        assertEquals("josemaria.n" + (who["lastName"] as String).drop(1).lowercase(), profile.path("username").asText())
    }

    @Test
    fun `BR-AUT-013 one account per email and per person`() {
        val person = Person()
        val who = names()
        val created = register(person, who + colombia).second
        // The same person again: the same account, nothing new.
        val (status, again) = register(person, who + mapOf("country" to "MX", "localCurrency" to "USD"))
        assertEquals(200, status)
        assertEquals(created.path("id").asText(), again.path("id").asText())
        assertEquals("CO", again.path("country").asText())
        // Another identity with that email, ignoring letter case, cannot become a second account.
        val (conflict, answer) = register(Person(email = person.email.uppercase()), names() + colombia)
        assertEquals(422, conflict)
        assertEquals("BR-AUT-013", answer.path("ruleId").asText())
    }

    @Test
    fun `BR-AUT-002 names are required`() {
        val (status, answer) = register(Person(), mapOf("firstName" to "Ana", "lastName" to " ") + colombia)
        assertEquals(422, status)
        assertEquals("BR-AUT-002", answer.path("ruleId").asText())
        assertEquals("lastName", answer.path("field").asText())
    }
}
