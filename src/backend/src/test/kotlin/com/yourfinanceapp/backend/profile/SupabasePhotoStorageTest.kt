package com.yourfinanceapp.backend.profile

import com.fasterxml.jackson.databind.ObjectMapper
import com.sun.net.httpserver.HttpServer
import com.yourfinanceapp.backend.profile.infrastructure.SupabasePhotoStorage
import com.yourfinanceapp.rules.auth.WebpSamples
import java.net.InetSocketAddress
import java.time.Duration
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** The storage client against a local stand-in of the storage API: no network, no account. */
class SupabasePhotoStorageTest {
    private val requests = mutableListOf<String>()
    private var bucketPublic = false
    /** Answers that replace the stand-in's normal one, by request: "GET bucket", "POST object", "DELETE object", "POST sign". */
    private val answers = mutableMapOf<String, Pair<Int, String>>()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/storage/v1/") { exchange ->
            requests += "${exchange.requestMethod} ${exchange.requestURI.path} key=${exchange.requestHeaders.getFirst("apikey")} auth=${exchange.requestHeaders.getFirst("Authorization")}"
            val path = exchange.requestURI.path
            val what = exchange.requestMethod + " " + when {
                path.contains("/bucket/") -> "bucket"
                path.contains("/object/sign/") -> "sign"
                else -> "object"
            }
            val (code, body) = answers[what] ?: when {
                path.endsWith("/bucket/profile-photos") -> 200 to """{"id":"profile-photos","public":$bucketPublic}"""
                path.contains("/object/sign/") -> 200 to """{"signedURL":"/object/sign/profile-photos/x.webp?token=t"}"""
                exchange.requestMethod == "DELETE" -> 404 to "{}"
                else -> 200 to "{}"
            }
            val bytes = body.toByteArray()
            exchange.sendResponseHeaders(code, if (bytes.isEmpty()) -1 else bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        start()
    }
    private val storage = SupabasePhotoStorage("http://127.0.0.1:${server.address.port}", "sb_secret_test", ObjectMapper())

    @AfterTest
    fun stop() = server.stop(0)

    @Test
    fun `AC-AUT-014-12 a public bucket refuses uploads - fail closed`() {
        bucketPublic = true
        assertFailsWith<IllegalStateException> { storage.put(UUID.randomUUID(), WebpSamples.stored()) }
        assertTrue(requests.none { it.startsWith("POST") })
    }

    @Test
    fun `AC-AUT-014-12 a private bucket takes the upload, checked once, and links are signed and short-lived`() {
        val id = UUID.randomUUID()
        storage.put(id, WebpSamples.stored())
        storage.put(id, WebpSamples.stored())
        assertEquals(1, requests.count { it.contains("/bucket/") })
        assertEquals(2, requests.count { it.startsWith("POST /storage/v1/object/profile-photos/$id.webp") })
        // The secret key travels only as apikey, never as a bearer token.
        assertTrue(requests.all { it.contains("key=sb_secret_test") && it.endsWith("auth=null") })
        val link = storage.signedLink(id, Duration.ofMinutes(5))
        assertTrue(link.contains("/storage/v1/object/sign/") && link.contains("token="))
        storage.delete(id) // a missing photo is not an error
    }

    @Test
    fun `AC-AUT-014-12 a bucket whose privacy is not stated, or that does not answer, refuses uploads`() {
        for (answer in listOf(200 to """{"id":"profile-photos"}""", 200 to """{"public":"no"}""", 500 to "{}", 404 to "{}")) {
            answers["GET bucket"] = answer
            val fresh = SupabasePhotoStorage("http://127.0.0.1:${server.address.port}", "sb_secret_test", ObjectMapper())
            assertFailsWith<IllegalStateException>(answer.toString()) { fresh.put(UUID.randomUUID(), WebpSamples.stored()) }
        }
        assertTrue(requests.none { it.startsWith("POST") })
    }

    @Test
    fun `NFR-REL-002 storage errors reach the caller - uploads, links and deletions other than not found`() {
        val id = UUID.randomUUID()
        answers["POST object"] = 413 to "{}"
        assertFailsWith<IllegalStateException> { storage.put(id, WebpSamples.stored()) }
        answers["POST sign"] = 500 to "{}"
        assertFailsWith<IllegalStateException> { storage.signedLink(id, Duration.ofMinutes(5)) }
        // Deleting what is not there is done; the service failing is not.
        for (gone in listOf(400, 404, 204)) {
            answers["DELETE object"] = gone to ""
            storage.delete(id)
        }
        answers["DELETE object"] = 503 to "{}"
        assertFailsWith<IllegalStateException> { storage.delete(id) }
    }

    @Test
    fun `AC-AUT-014-12 without its address or its key the storage does nothing`() {
        for ((url, key) in listOf("" to "sb_secret_test", "http://127.0.0.1:${server.address.port}" to " ", "" to "")) {
            val unconfigured = SupabasePhotoStorage(url, key, ObjectMapper())
            assertFailsWith<IllegalStateException> { unconfigured.delete(UUID.randomUUID()) }
            assertFailsWith<IllegalStateException> { unconfigured.put(UUID.randomUUID(), WebpSamples.stored()) }
        }
        assertEquals(emptyList(), requests)
    }
}
