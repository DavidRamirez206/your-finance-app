package com.yourfinanceapp.backend.common.security

import com.yourfinanceapp.backend.support.IntegrationTest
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
