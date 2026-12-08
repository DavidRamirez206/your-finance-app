package com.yourfinanceapp.backend.common.security

import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.rules.text.TextCases
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import java.util.UUID
import kotlin.test.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put

/** DEC-132: texts never carry code, a photo is only a picture, and no XML is ever read. */
class InputSafetyIT : IntegrationTest() {
    private val script = "<script>alert(1)</script>"

    @Test
    fun `BR-XCT-018 every free text of a command refuses code, and nothing is stored`() {
        val ana = registerUser()
        val refused = listOf(
            "CreateAccount" to mapOf("id" to UUID.randomUUID(), "name" to script, "description" to "Wallet", "type" to "cash", "currency" to "COP", "color" to "#2E7D32", "initialBalanceMinor" to 0),
            "CreateAccount" to mapOf("id" to UUID.randomUUID(), "name" to "Wallet", "description" to "<img src=x onerror=alert(1)>", "type" to "cash", "currency" to "COP", "color" to "#2E7D32", "initialBalanceMinor" to 0),
            "CreateTag" to mapOf("id" to UUID.randomUUID(), "name" to "javascript:alert(1)", "color" to "#2E7D32"),
            "CreateCounterparty" to mapOf("id" to UUID.randomUUID(), "firstName" to "Luis", "lastName" to "&#60;b&#62;"),
            "UpdateProfile" to mapOf("firstName" to "<b onmouseover=alert(1)>Ana</b>"),
        )
        for ((type, payload) in refused) {
            val answer = command(ana, type, payload)
            assertEquals("rejected" to "BR-XCT-018", answer.outcome to answer.ruleId, "$type $payload")
        }
        val stored = asUser(ana) {
            it.sql("select (select count(*) from app.account) + (select count(*) from app.tag) + (select count(*) from app.counterparty)").query(Long::class.java).single()
        }
        assertEquals(0L, stored)
    }

    private fun account(name: String, description: String = "Wallet") = mapOf(
        "id" to UUID.randomUUID(), "name" to name, "description" to description, "type" to "cash",
        "currency" to "COP", "color" to "#2E7D32", "initialBalanceMinor" to 0,
    )

    private fun stored(user: com.yourfinanceapp.backend.support.TestUser, sql: String) =
        asUser(user) { it.sql(sql).query(String::class.java).list() }

    @Test
    fun `AC-XCT-010-03 the server accepts the same emoji and symbols as the device, and stores accents in NFC`() {
        val ana = registerUser()
        for ((i, text) in TextCases.acceptedNames.withIndex()) {
            val tag = command(ana, "CreateTag", mapOf("id" to UUID.randomUUID(), "name" to "$i $text", "color" to "#2E7D32"))
            assertEquals("accepted", tag.outcome, text)
        }
        val description = command(ana, "CreateAccount", account(TextCases.CAFE_NFD, TextCases.TWO_LINES))
        assertEquals("accepted", description.outcome)
        assertEquals(listOf(TextCases.CAFE_NFC), stored(ana, "select name from app.account"))
        assertEquals(listOf(TextCases.TWO_LINES), stored(ana, "select description from app.account"))
        // The other spelling is the same name (BR-ACC-001 duplicate), as on the device.
        assertEquals("rejected", command(ana, "CreateAccount", account(TextCases.CAFE_NFC)).outcome)
    }

    @Test
    fun `AC-XCT-010-05 AC-XCT-010-06 AC-XCT-010-07 AC-XCT-010-08 the server refuses code, line breaks and invisible characters in names, and blank names`() {
        val ana = registerUser()
        for (text in TextCases.code.filter { '\u0000' !in it }) {
            val answer = command(ana, "CreateAccount", account("Wallet", text))
            assertEquals("rejected" to "BR-XCT-018", answer.outcome to answer.ruleId, text)
        }
        assertEquals("BR-XCT-020", command(ana, "CreateTag", mapOf("id" to UUID.randomUUID(), "name" to TextCases.TWO_LINES, "color" to "#2E7D32")).ruleId)
        for (text in TextCases.invisibleInName) {
            assertEquals("BR-XCT-020", command(ana, "CreateTag", mapOf("id" to UUID.randomUUID(), "name" to text, "color" to "#2E7D32")).ruleId, text)
        }
        for (text in TextCases.blankNames) {
            assertEquals("BR-TAG-001", command(ana, "CreateTag", mapOf("id" to UUID.randomUUID(), "name" to text, "color" to "#2E7D32")).ruleId, text)
        }
        assertEquals(0, stored(ana, "select name from app.tag").size + stored(ana, "select name from app.account").size)
    }

    @Test
    fun `AC-XCT-010-12 a null character is a bad request with a message, never a server error`() {
        val ana = registerUser()
        val inCommand = command(ana, "CreateTag", mapOf("id" to UUID.randomUUID(), "name" to "nul\u0000l", "color" to "#2E7D32"))
        assertEquals(true, inCommand.status in 400..499, "status ${inCommand.status}")
        val inBody = mockMvc.perform(
            post("/v1/friend-requests").header(FakeTokenVerifier.HEADER, ana.firebaseUid).contentType(MediaType.APPLICATION_JSON)
                .content("{\"userId\":\"a\u0000b\"}"),
        ).andReturn().response
        assertEquals(400, inBody.status)
        assertEquals(true, inBody.contentAsString.contains("bad_request"))
        val inQuery = mockMvc.perform(get(java.net.URI("/v1/users?q=a%00b")).header(FakeTokenVerifier.HEADER, ana.firebaseUid)).andReturn().response
        assertEquals(400, inQuery.status)
    }

    @Test
    fun `DEC-132 XML is never read - an XML body, even with an external entity, is refused before any work`() {
        val ana = registerUser()
        val xxe = """<?xml version="1.0"?><!DOCTYPE c [<!ENTITY x SYSTEM "file:///etc/passwd">]><c><type>CreateTag</type><name>&x;</name></c>"""
        for (path in listOf("/v1/commands", "/v1/invitations", "/v1/friend-requests", "/v1/profile")) {
            val answer = mockMvc.perform(
                post(path).header(FakeTokenVerifier.HEADER, ana.firebaseUid).contentType("application/xml").content(xxe),
            ).andReturn().response
            assertEquals(415, answer.status, path)
            assertEquals(false, answer.contentAsString.contains("root:"), path)
        }
    }

    @Test
    fun `DEC-132 the photo is only a WebP picture - SVG, HTML or a picture with something appended are refused`() {
        val ana = registerUser()
        val svg = """<svg xmlns="http://www.w3.org/2000/svg" onload="alert(1)"/>""".toByteArray()
        for (type in listOf("image/svg+xml", "text/html", "application/xml")) {
            val answer = mockMvc.perform(put("/v1/profile/photo").header(FakeTokenVerifier.HEADER, ana.firebaseUid).contentType(type).content(svg)).andReturn().response
            assertEquals(415, answer.status, type)
        }
        // Declared as WebP but it is not one.
        val fake = mockMvc.perform(put("/v1/profile/photo").header(FakeTokenVerifier.HEADER, ana.firebaseUid).contentType("image/webp").content(svg)).andReturn().response
        assertEquals(422, fake.status)
        // A real WebP header followed by a script.
        val rest = "WEBP".toByteArray() + "VP8X".toByteArray() + ByteArray(8) + byteArrayOf(-1, 1, 0, -1, 1, 0) + ByteArray(100)
        val size = rest.size
        val webp = "RIFF".toByteArray() + byteArrayOf(size.toByte(), (size shr 8).toByte(), 0, 0) + rest
        val appended = mockMvc.perform(put("/v1/profile/photo").header(FakeTokenVerifier.HEADER, ana.firebaseUid).contentType("image/webp").content(webp + script.toByteArray())).andReturn().response
        assertEquals(422, appended.status)
        val clean = mockMvc.perform(put("/v1/profile/photo").header(FakeTokenVerifier.HEADER, ana.firebaseUid).contentType("image/webp").content(webp)).andReturn().response
        assertEquals(200, clean.status)
    }
}
