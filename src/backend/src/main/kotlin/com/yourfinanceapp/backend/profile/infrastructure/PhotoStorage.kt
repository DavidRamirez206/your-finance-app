package com.yourfinanceapp.backend.profile.infrastructure

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.UUID
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Component
import com.fasterxml.jackson.databind.ObjectMapper

/** The one profile photo of each user, at `profile-photos/{userId}.webp` (ADR-0020). */
interface PhotoStorage {
    /** Writes the photo, overwriting the previous one. */
    fun put(userId: UUID, webp: ByteArray)

    /** Removes the photo; nothing happens when there is none. */
    fun delete(userId: UUID)

    /** A link that reads the photo for [ttl]. */
    fun signedLink(userId: UUID, ttl: Duration): String
}

/**
 * Supabase Storage, private bucket `profile-photos`, through its REST API. The secret API key
 * (`sb_secret_…`) goes only in the `apikey` header: it is not a JWT, so it is never sent as a bearer token.
 */
@Component
@ConditionalOnProperty(name = ["yfa.photos.mode"], havingValue = "supabase", matchIfMissing = true)
class SupabasePhotoStorage(
    @Value("\${yfa.photos.supabase-url:}") private val baseUrl: String,
    @Value("\${yfa.photos.secret-key:}") private val secretKey: String,
    private val mapper: ObjectMapper,
) : PhotoStorage {
    private val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()

    private fun request(path: String): HttpRequest.Builder {
        check(baseUrl.isNotBlank() && secretKey.isNotBlank()) { "photo storage is not configured" }
        return HttpRequest.newBuilder(URI.create("${baseUrl.trimEnd('/')}/storage/v1/$path"))
            .timeout(Duration.ofSeconds(15))
            .header("apikey", secretKey)
    }

    private fun send(request: HttpRequest, accept: (Int) -> Boolean = { it in 200..299 }): String {
        val response = client.send(request, HttpResponse.BodyHandlers.ofString())
        check(accept(response.statusCode())) { "photo storage answered ${response.statusCode()}" }
        return response.body()
    }

    /**
     * DEC-134: the bucket must be private, or anyone with a user id could read the photo without a session.
     * Checked once, before the first upload; a public (or unknown) bucket refuses uploads: fail closed.
     */
    @Volatile private var verifiedPrivate = false

    fun bucketIsPrivate(): Boolean {
        val answer = send(request("bucket/$BUCKET").GET().build())
        return mapper.readTree(answer).path("public").let { it.isBoolean && !it.asBoolean() }
    }

    private fun requirePrivate() {
        if (verifiedPrivate) return
        check(bucketIsPrivate()) { "photo bucket is not private" }
        verifiedPrivate = true
    }

    override fun put(userId: UUID, webp: ByteArray) {
        requirePrivate()
        send(request("object/$BUCKET/$userId.webp").header("Content-Type", "image/webp").header("x-upsert", "true").POST(HttpRequest.BodyPublishers.ofByteArray(webp)).build())
    }

    override fun delete(userId: UUID) {
        send(request("object/$BUCKET/$userId.webp").DELETE().build()) { it in 200..299 || it == 400 || it == 404 }
    }

    override fun signedLink(userId: UUID, ttl: Duration): String {
        val body = """{"expiresIn":${ttl.seconds}}"""
        val answer = send(request("object/sign/$BUCKET/$userId.webp").header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body)).build())
        return "${baseUrl.trimEnd('/')}/storage/v1" + mapper.readTree(answer).path("signedURL").asText()
    }

    private companion object {
        const val BUCKET = "profile-photos"
    }
}
