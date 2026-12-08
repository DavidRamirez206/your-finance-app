package com.yourfinanceapp.backend.profile

import com.fasterxml.jackson.databind.ObjectMapper
import com.yourfinanceapp.backend.profile.infrastructure.SupabasePhotoStorage
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import org.junit.jupiter.api.Assumptions.assumeTrue

/**
 * Against the real Supabase project (ADR-0020): runs only when `YFA_SUPABASE_URL` and
 * `YFA_SUPABASE_SECRET_KEY` are set, and is skipped otherwise. Uses a random id, so no user's photo is
 * touched, and removes the file at the end.
 */
class SupabasePhotoStorageLiveTest {
    private val url = System.getenv("YFA_SUPABASE_URL").orEmpty()
    private val key = System.getenv("YFA_SUPABASE_SECRET_KEY").orEmpty()

    @Test
    fun `ADR-0020 upload, read through a signed link and delete with the secret key`() {
        assumeTrue(url.isNotBlank() && key.isNotBlank(), "Supabase is not configured")
        assumeTrue(key.startsWith("sb_secret_"), "not a secret API key")
        val storage = SupabasePhotoStorage(url, key, ObjectMapper())
        val id = UUID.randomUUID()
        val photo = "RIFF".toByteArray() + ByteArray(4) + "WEBP".toByteArray() + ByteArray(500) { it.toByte() }
        val http = HttpClient.newHttpClient()
        fun read(link: String) =
            http.send(HttpRequest.newBuilder(URI.create(link)).timeout(Duration.ofSeconds(15)).GET().build(), HttpResponse.BodyHandlers.ofByteArray())
        try {
            storage.put(id, photo)
            val link = storage.signedLink(id, Duration.ofMinutes(1))
            assertFalse(link.contains(key))
            val download = read(link)
            assertEquals(200, download.statusCode())
            assertContentEquals(photo, download.body())
            // Overwriting keeps one file with the new content.
            val second = photo + byteArrayOf(9)
            storage.put(id, second)
            assertContentEquals(second, read(storage.signedLink(id, Duration.ofMinutes(1))).body())
        } finally {
            storage.delete(id)
        }
        // Gone: no link can be signed any more.
        assertEquals(true, runCatching { storage.signedLink(id, Duration.ofMinutes(1)) }.isFailure)
    }
}
