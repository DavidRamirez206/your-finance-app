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
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/storage/v1/") { exchange ->
            requests += "${exchange.requestMethod} ${exchange.requestURI.path} key=${exchange.requestHeaders.getFirst("apikey")} auth=${exchange.requestHeaders.getFirst("Authorization")}"
            val path = exchange.requestURI.path
            val (code, body) = when {
                path.endsWith("/bucket/profile-photos") -> 200 to """{"id":"profile-photos","public":$bucketPublic}"""
                path.contains("/object/sign/") -> 200 to """{"signedURL":"/object/sign/profile-photos/x.webp?token=t"}"""
                exchange.requestMethod == "DELETE" -> 404 to "{}"
                else -> 200 to "{}"
            }
            val bytes = body.toByteArray()
            exchange.sendResponseHeaders(code, bytes.size.toLong())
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
}
