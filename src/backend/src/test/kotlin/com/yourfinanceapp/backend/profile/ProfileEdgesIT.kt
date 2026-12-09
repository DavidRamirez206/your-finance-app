package com.yourfinanceapp.backend.profile

import com.fasterxml.jackson.databind.JsonNode
import com.yourfinanceapp.backend.common.security.FakeTokenVerifier
import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestDatabase
import com.yourfinanceapp.backend.support.TestUser
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put

/** Registration, username, email and devices: each field refused on its own, and calls repeated. */
class ProfileEdgesIT : IntegrationTest() {
    private class Person(val uid: String = "uid-" + UUID.randomUUID(), val email: String = "p" + UUID.randomUUID().toString().take(12) + "@example.com")

    private fun register(person: Person, body: Map<String, Any?>, provider: String = "password", verified: Boolean = true): Pair<Int, JsonNode> {
        val request = post("/v1/profile").header(FakeTokenVerifier.HEADER, person.uid)
            .header(FakeTokenVerifier.PROVIDER_HEADER, provider).header(FakeTokenVerifier.VERIFIED_HEADER, verified.toString())
            .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(body))
        request.header(FakeTokenVerifier.EMAIL_HEADER, person.email)
        val response = mockMvc.perform(request).andReturn().response
        return response.status to mapper.readTree(response.contentAsString.ifEmpty { "{}" })
    }

    private fun lastName() = "Z" + UUID.randomUUID().toString().filter { it.isLetter() }.take(10)

    private fun valid(): Map<String, Any?> = mapOf("firstName" to "Ana", "lastName" to lastName(), "country" to "co", "localCurrency" to " cop ")

    private fun refusal(answer: Pair<Int, JsonNode>) = answer.second.path("ruleId").asText() to answer.second.path("field").asText()

    @Test
    fun `BR-AUT-001 registration names the field that is wrong, and nothing is created`() {
        val person = Person()
        assertEquals("BR-AUT-001" to "email", refusal(register(Person(email = ""), valid())))
        assertEquals("BR-AUT-012" to "email", refusal(register(Person(email = ""), valid(), provider = "google.com")))
        assertEquals("BR-AUT-006", refusal(register(person, valid(), verified = false)).first)
        assertEquals("BR-XCT-018", refusal(register(person, valid() + ("lastName" to "<b>x</b>"))).first)
        assertEquals("BR-XCT-018", refusal(register(person, valid() + ("firstName" to "javascript:alert(1)"))).first)
        assertEquals("BR-AUT-002" to "firstName", refusal(register(person, valid() + ("firstName" to "  "))))
        assertEquals("BR-AUT-002" to "lastName", refusal(register(person, valid() + ("lastName" to "x".repeat(51)))))
        assertEquals("BR-AUT-002" to "lastName", refusal(register(person, valid() - "lastName")))
        for (country in listOf("COL", "1A", "")) assertEquals("BR-AUT-001" to "country", refusal(register(person, valid() + ("country" to country))), country)
        assertEquals("BR-AUT-001" to "localCurrency", refusal(register(person, valid() + ("localCurrency" to "  "))))
        assertEquals("BR-SET-003" to "numberFormat", refusal(register(person, valid() + ("numberFormat" to "spaces"))))
        assertEquals("BR-XCT-008" to "language", refusal(register(person, valid() + ("language" to "fr"))))
        assertEquals("0", TestDatabase.queryAsOwner("select count(*) from app.app_user where firebase_uid = '${person.uid}'"))
    }

    @Test
    fun `FR-AUT-001 a registration with its choices is kept, and calling again returns the same profile`() {
        val person = Person()
        val (status, profile) = register(person, valid() + mapOf("numberFormat" to "comma_dot", "language" to "es"))
        assertEquals(201, status, profile.toString())
        assertEquals("CO" to "COP", profile.path("country").asText() to profile.path("localCurrency").asText())
        val id = profile.path("id").asText()
        assertEquals("comma_dot es", TestDatabase.queryAsOwner("select number_format || ' ' || language from app.app_user where id = '$id'"))
        val (again, same) = register(person, mapOf("firstName" to "Someone", "lastName" to "Else"))
        assertEquals(200, again)
        assertEquals(id, same.path("id").asText())
        assertEquals("Ana", same.path("firstName").asText())
    }

    private fun call(user: TestUser, builder: org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder, body: Any? = null): MockHttpServletResponse {
        builder.header(FakeTokenVerifier.HEADER, user.firebaseUid)
        if (body != null) builder.contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(body))
        return mockMvc.perform(builder).andReturn().response
    }

    private fun username(user: TestUser) = TestDatabase.queryAsOwner("select username from app.app_user where id = '${user.id}'")

    @Test
    fun `BR-AUT-007 a username - invalid, taken, missing, or the one already there`() {
        val ana = registerUser()
        val luis = registerUser()
        val mine = username(ana)
        for (body in listOf(mapOf("username" to "ab"), mapOf("username" to "Ana Pérez"), emptyMap<String, Any?>(), mapOf("username" to username(luis)))) {
            val answer = call(ana, put("/v1/profile/username"), body)
            assertEquals(422, answer.status, body.toString())
            assertEquals("BR-AUT-007", mapper.readTree(answer.contentAsString).path("ruleId").asText())
        }
        assertEquals(mine, username(ana))
        // The one she has is hers: keeping it is not taking it.
        assertEquals(200, call(ana, put("/v1/profile/username"), mapOf("username" to mine)).status)
        assertEquals(200, call(ana, put("/v1/profile/username"), mapOf("username" to " ${mine.uppercase()} ")).status)
        assertEquals(mine, username(ana))
    }

    private fun email(user: TestUser) = TestDatabase.queryAsOwner("select email from app.app_user where id = '${user.id}'")

    private fun profileWith(user: TestUser, email: String?, verified: Boolean): Int {
        // Google accounts pass the verification gate, so an unverified new email reaches the profile.
        val request = get("/v1/profile").header(FakeTokenVerifier.HEADER, user.firebaseUid).header(FakeTokenVerifier.VERIFIED_HEADER, verified.toString())
            .header(FakeTokenVerifier.PROVIDER_HEADER, "google.com")
        email?.let { request.header(FakeTokenVerifier.EMAIL_HEADER, it) }
        return mockMvc.perform(request).andReturn().response.status
    }

    @Test
    fun `BR-AUT-009 the email changes only when the new one is verified and nobody else has it`() {
        val ana = registerUser()
        val luis = registerUser()
        val before = email(ana)
        assertEquals(200, profileWith(ana, "", verified = true))
        assertEquals(200, profileWith(ana, "ana.new@example.com", verified = false))
        assertEquals(before, email(ana))
        assertEquals(200, profileWith(ana, email(luis), verified = true))
        assertEquals(before, email(ana))
        val fresh = "ana." + UUID.randomUUID().toString().take(8) + "@example.com"
        assertEquals(200, profileWith(ana, fresh, verified = true))
        assertEquals(fresh, email(ana))
    }

    private fun device(user: TestUser, id: UUID, token: String?, zone: String) =
        call(user, post("/v1/devices"), mapOf("id" to id, "pushToken" to token, "timeZone" to zone)).status

    private fun tokenOf(user: TestUser): String? =
        TestDatabase.queryAsOwner("select coalesce(push_token, '-') from app.device where user_id = '${user.id}'").takeUnless { it == "-" }

    @Test
    fun `ADR-0012 a device - unknown zones are refused, empty or oversized tokens are not kept, a token belongs to one user`() {
        val ana = registerUser()
        val luis = registerUser()
        val phone = UUID.randomUUID()
        assertEquals(400, device(ana, phone, "t", "Mars/Olympus"))
        assertEquals(400, device(ana, phone, "t", ""))
        assertEquals("0", TestDatabase.queryAsOwner("select count(*) from app.device where user_id = '${ana.id}'"))
        assertEquals(204, device(ana, phone, "  ", "Europe/Madrid"))
        assertNull(tokenOf(ana))
        assertEquals("Europe/Madrid", TestDatabase.queryAsOwner("select time_zone from app.app_user where id = '${ana.id}'"))
        assertEquals(204, device(ana, phone, "x".repeat(4097), "Europe/Madrid"))
        assertNull(tokenOf(ana))
        val token = "token-" + UUID.randomUUID()
        assertEquals(204, device(ana, phone, token, "America/Bogota"))
        assertEquals(token, tokenOf(ana))
        // The same phone signed in by Luis: Ana stops receiving on it.
        assertEquals(204, device(luis, phone, token, "America/Bogota"))
        assertNull(tokenOf(ana))
        assertEquals(token, tokenOf(luis))
    }
}
