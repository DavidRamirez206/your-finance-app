package com.yourfinanceapp.backend.profile

import com.fasterxml.jackson.databind.JsonNode
import com.yourfinanceapp.backend.common.security.FakeTokenVerifier
import com.yourfinanceapp.backend.profile.infrastructure.FakeIdentityDirectory
import com.yourfinanceapp.backend.support.FakePhotoStorage
import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestDatabase
import com.yourfinanceapp.backend.support.TestUser
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put

/** Verification, profile edits, email change, password recovery and the profile photo (AUT). */
class AuthenticationIT : IntegrationTest() {
    @Autowired private lateinit var photos: FakePhotoStorage
    @Autowired private lateinit var directory: FakeIdentityDirectory

    private fun call(user: TestUser?, builder: MockHttpServletRequestBuilder, email: String? = null, verified: Boolean = true, provider: String = "password"): MockHttpServletResponse {
        if (user != null) {
            builder.header(FakeTokenVerifier.HEADER, user.firebaseUid).header(FakeTokenVerifier.VERIFIED_HEADER, verified.toString()).header(FakeTokenVerifier.PROVIDER_HEADER, provider)
            email?.let { builder.header(FakeTokenVerifier.EMAIL_HEADER, it) }
        }
        return mockMvc.perform(builder).andReturn().response
    }

    private fun json(response: MockHttpServletResponse): JsonNode = mapper.readTree(response.contentAsString.ifEmpty { "{}" })

    private fun profile(user: TestUser, email: String? = null, verified: Boolean = true) = json(call(user, get("/v1/profile"), email, verified))

    private fun column(user: TestUser, name: String): String? =
        asUser(user) { it.sql("select $name::text from app.app_user where id = ?").param(user.id).query { rs, _ -> rs.getString(1) }.list().single() }

    /** The header of a 512 × 512 WebP image, enough for the server's checks, and some bytes of image. */
    private fun webp(): ByteArray {
        fun le24(v: Int) = byteArrayOf((v and 0xFF).toByte(), (v shr 8 and 0xFF).toByte(), (v shr 16 and 0xFF).toByte())
        val rest = "WEBP".toByteArray() + "VP8X".toByteArray() + ByteArray(4) + ByteArray(4) + le24(511) + le24(511) + ByteArray(2000)
        val size = rest.size
        return "RIFF".toByteArray() + byteArrayOf((size and 0xFF).toByte(), (size shr 8 and 0xFF).toByte(), (size shr 16 and 0xFF).toByte(), (size shr 24).toByte()) + rest
    }

    private fun putPhoto(user: TestUser, bytes: ByteArray) = call(user, put("/v1/profile/photo").contentType("image/webp").content(bytes))

    @Test
    fun `AC-AUT-002-01 login blocked until verified`() {
        val ana = registerUser()
        // The same person signs in before verifying an email: nothing is served, and the app is told why.
        val answer = call(ana, get("/v1/changes"), verified = false)
        assertEquals(403, answer.status)
        assertEquals("email_not_verified", json(answer).path("error").asText())
    }

    @Test
    fun `AC-AUT-002-02 verified`() {
        val ana = registerUser()
        assertEquals(200, call(ana, get("/v1/changes"), verified = true).status)
        // An email from Google counts as verified (BR-AUT-014).
        assertEquals(200, call(ana, get("/v1/changes"), verified = false, provider = "google.com").status)
    }

    @Test
    fun `AC-AUT-005-03 no disclosure`() {
        directory.accounts["ana.recover@example.com"] = setOf("password")
        val known = call(null, post("/v1/password-recovery").contentType(MediaType.APPLICATION_JSON).content("""{"email":"Ana.Recover@example.com"}"""))
        val unknown = call(null, post("/v1/password-recovery").contentType(MediaType.APPLICATION_JSON).content("""{"email":"nobody@example.com"}"""))
        assertEquals(204 to "", known.status to known.contentAsString)
        assertEquals(204 to "", unknown.status to unknown.contentAsString)
        assertEquals(listOf("ana.recover@example.com"), directory.sent.filter { it.startsWith("ana.recover") })
        assertFalse("nobody@example.com" in directory.sent)
    }

    @Test
    fun `AC-AUT-015-06 no password recovery for a Google-only account`() {
        directory.accounts["ana.google@gmail.com"] = setOf("google.com")
        val answer = call(null, post("/v1/password-recovery").contentType(MediaType.APPLICATION_JSON).content("""{"email":"ana.google@gmail.com"}"""))
        assertEquals(204, answer.status)
        assertFalse("ana.google@gmail.com" in directory.sent)
    }

    @Test
    fun `ADR-0026 at most 5 requests per address and hour`() {
        directory.accounts["ana.limit@example.com"] = setOf("password", "google.com")
        repeat(7) {
            val answer = call(null, post("/v1/password-recovery").with { it.remoteAddr = "203.0.113.9"; it }.contentType(MediaType.APPLICATION_JSON).content("""{"email":"ana.limit@example.com"}"""))
            assertEquals(204, answer.status)
        }
        assertEquals(5, directory.sent.count { it == "ana.limit@example.com" })
    }

    @Test
    fun `AC-AUT-011-02 the language chosen before signing in becomes the profile's`() {
        val person = "uid-" + UUID.randomUUID()
        val body = """{"firstName":"Ana","lastName":"Pérez","country":"CO","localCurrency":"COP","language":"es"}"""
        val created = mockMvc.perform(
            post("/v1/profile").header(FakeTokenVerifier.HEADER, person).header(FakeTokenVerifier.EMAIL_HEADER, "$person@example.com")
                .header(FakeTokenVerifier.VERIFIED_HEADER, "true").header(FakeTokenVerifier.PROVIDER_HEADER, "password")
                .contentType(MediaType.APPLICATION_JSON).content(body),
        ).andReturn().response
        assertEquals(201, created.status)
        val id = UUID.fromString(json(created).path("id").asText())
        assertEquals("es", asUser(TestUser(id, person)) { it.sql("select language from app.app_user where id = ?").param(id).query(String::class.java).single() })
    }

    @Test
    fun `AC-AUT-008-01 taken`() {
        val luis = registerUser()
        val ana = registerUser()
        val taken = column(luis, "username")!!
        val answer = call(ana, put("/v1/profile/username").contentType(MediaType.APPLICATION_JSON).content("""{"username":"${taken.uppercase()}"}"""))
        assertEquals(422, answer.status)
        assertEquals("BR-AUT-007", json(answer).path("ruleId").asText())
        val free = "ana." + UUID.randomUUID().toString().take(8)
        val changed = call(ana, put("/v1/profile/username").contentType(MediaType.APPLICATION_JSON).content("""{"username":"$free"}"""))
        assertEquals(200, changed.status)
        assertEquals(free, column(ana, "username"))
        assertEquals(422, call(ana, put("/v1/profile/username").contentType(MediaType.APPLICATION_JSON).content("""{"username":"ana pérez"}""")).status)
    }

    @Test
    fun `AC-AUT-008-03 name length`() {
        val ana = registerUser()
        assertEquals("BR-AUT-002", command(ana, "UpdateProfile", mapOf("lastName" to " ")).ruleId)
        assertEquals("accepted", command(ana, "UpdateProfile", mapOf("firstName" to "Anita")).outcome)
        assertEquals("Anita" to "Pérez", column(ana, "first_name") to column(ana, "last_name"))
    }

    @Test
    fun `AC-AUT-009-01 old email until verified`() {
        val ana = registerUser()
        val old = column(ana, "email")
        // The identity provider still gives the old email: nothing changes.
        assertEquals(old, profile(ana, email = old).path("email").asText())
    }

    @Test
    fun `AC-AUT-009-02 verified`() {
        val ana = registerUser()
        val new = "ana.new." + UUID.randomUUID().toString().take(8) + "@example.com"
        // Once verified, the identity provider gives the new email, which replaces the old one.
        assertEquals(new, profile(ana, email = new).path("email").asText())
        assertEquals(new, column(ana, "email"))
        // An email of another user is never taken.
        val luis = registerUser()
        val luisEmail = column(luis, "email")!!
        assertEquals(new, profile(ana, email = luisEmail).path("email").asText())
    }

    @Test
    fun `AC-AUT-010-01 chosen icon shown`() {
        val ana = registerUser()
        assertEquals("avatar_fox", profile(ana).path("profileIcon").asText())
        assertEquals("accepted", command(ana, "UpdateProfile", mapOf("profileIcon" to "avatar_owl")).outcome)
        assertEquals("avatar_owl", profile(ana).path("profileIcon").asText())
        assertEquals("FR-AUT-010", command(ana, "UpdateProfile", mapOf("profileIcon" to "cat_food_groceries")).ruleId)
    }

    @Test
    fun `AC-AUT-012-01 preferences kept`() {
        val ana = registerUser()
        command(ana, "UpdatePreferences", mapOf("numberFormat" to "dot_comma"))
        assertEquals("accepted", command(ana, "UpdateProfile", mapOf("country" to "MX")).outcome)
        assertEquals("MX" to "dot_comma", column(ana, "country") to column(ana, "number_format"))
    }

    @Test
    fun `AC-AUT-013-01 both devices see the change`() {
        val ana = registerUser()
        val wallet = UUID.randomUUID()
        command(ana, "CreateAccount", mapOf("id" to wallet, "name" to "Wallet", "description" to "Wallet", "type" to "cash", "currency" to "COP", "color" to "#2E7D32", "initialBalanceMinor" to 50_000_000))
        // Phone 2 reads the change feed with the same session owner.
        val tables = json(call(ana, get("/v1/changes").param("limit", "1000"))).path("changes").map { it.path("table").asText() to it.path("row").path("id").asText() }
        assertTrue("account" to wallet.toString() in tables)
    }

    @Test
    fun `AC-AUT-013-02 conflict`() {
        val ana = registerUser()
        val wallet = UUID.randomUUID()
        command(ana, "CreateAccount", mapOf("id" to wallet, "name" to "Wallet", "description" to "Wallet", "type" to "cash", "currency" to "COP", "color" to "#2E7D32", "initialBalanceMinor" to 50_000_000))
        val groceries = asUser(ana) { it.sql("select id from app.category where default_key = 'food_drinks_groceries'").query(UUID::class.java).single() }
        fun expense(at: Instant) = UUID.randomUUID().also {
            assertEquals("accepted", command(ana, "RecordTransaction", mapOf("id" to it, "type" to "expense", "amountMinor" to 1_000, "accountId" to wallet, "categoryId" to groceries, "paymentMethod" to "cash"), recordedAt = at).outcome)
        }
        val first = expense(Instant.parse("2026-03-10T15:00:00Z"))
        // Phone 2 uploads a newer expense first; phone 1's deletion of the old one arrives later.
        expense(Instant.parse("2026-03-10T15:05:00Z"))
        val deletion = command(ana, "DeleteTransaction", mapOf("id" to first), recordedAt = Instant.parse("2026-03-10T15:04:00Z"))
        assertEquals("rejected", deletion.outcome)
    }

    @Test
    fun `AC-AUT-014-01 replace the photo`() {
        val ana = registerUser()
        val beach = webp()
        val mountain = webp().also { it[it.size - 1] = 7 }
        assertEquals(200, putPhoto(ana, beach).status)
        val second = putPhoto(ana, mountain)
        assertEquals(2, json(second).path("photoVersion").asInt())
        assertContentEquals(mountain, photos.files[ana.id])
        assertEquals(1, photos.files.keys.count { it == ana.id })
        // Her tablet sees the new version in the profile and gets a link.
        assertEquals(2, profile(ana).path("photoVersion").asInt())
        val link = json(call(ana, get("/v1/users/${ana.id}/photo")))
        assertTrue(link.path("url").asText().contains("${ana.id}.webp"))
    }

    @Test
    fun `AC-AUT-014-02 remove the photo`() {
        val ana = registerUser()
        putPhoto(ana, webp())
        assertEquals(204, call(ana, delete("/v1/profile/photo")).status)
        assertNull(photos.files[ana.id])
        assertNull(column(ana, "profile_photo_version"))
        assertEquals(404, call(ana, get("/v1/users/${ana.id}/photo")).status)
        assertEquals("avatar_fox", profile(ana).path("profileIcon").asText())
    }

    @Test
    fun `BR-AUT-011 the server stores only a WebP of 512 by 512 up to 1 MB`() {
        val ana = registerUser()
        assertEquals(422, putPhoto(ana, ByteArray(2048)).status)
        // Over 1 MB the request is refused before it is read (the limit of every request body).
        assertEquals(413, putPhoto(ana, webp() + ByteArray(1024 * 1024)).status)
        assertEquals(422, putPhoto(ana, webp().also { it[24] = 0x7F }).status)
        assertNull(photos.files[ana.id])
    }

    @Test
    fun `AC-AUT-014-05 seen by list members`() {
        val ana = registerUser()
        val luis = registerUser()
        val stranger = registerUser()
        putPhoto(ana, webp())
        val list = UUID.randomUUID()
        TestDatabase.asOwner("insert into app.shopping_list (id, owner_id, name, currency) values ('$list', '${ana.id}', 'Market', 'COP')")
        TestDatabase.asOwner("insert into app.membership (kind, thing_id, user_id) values ('list', '$list', '${luis.id}')")
        assertEquals(200, call(luis, get("/v1/users/${ana.id}/photo")).status)
        // Part of the public profile since DEC-108.
        assertEquals(200, call(stranger, get("/v1/users/${ana.id}/photo")).status)
    }

    @Test
    fun `AC-AUT-014-06 public, except for blocked users`() {
        val ana = registerUser()
        val marta = registerUser()
        val pedro = registerUser()
        putPhoto(ana, webp())
        assertEquals(204, call(ana, put("/v1/blocks/${pedro.id}")).status)
        assertEquals(200, call(marta, get("/v1/users/${ana.id}/photo")).status)
        assertEquals(404, call(pedro, get("/v1/users/${ana.id}/photo")).status)
    }

    @Test
    fun `BR-SET-007 deleting the profile deletes the photo`() {
        val ana = registerUser()
        putPhoto(ana, webp())
        val gone = call(ana, post("/v1/account-deletion").header(FakeTokenVerifier.SIGNED_IN_AT_HEADER, Instant.now().toString()).contentType(MediaType.APPLICATION_JSON).content("""{"scope":"profile"}"""))
        assertEquals(204, gone.status)
        assertNull(photos.files[ana.id])
    }
}
