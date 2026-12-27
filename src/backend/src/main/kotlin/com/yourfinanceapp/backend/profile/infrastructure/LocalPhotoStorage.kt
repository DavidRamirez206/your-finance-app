package com.yourfinanceapp.backend.profile.infrastructure

import com.yourfinanceapp.backend.common.security.FakeTokenVerifier
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.core.env.Environment
import org.springframework.http.CacheControl
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.servlet.support.ServletUriComponentsBuilder

/**
 * Local runs only (`yfa.photos.mode=local` with the profile `local`): the profile photos are files of a folder
 * of this computer, and this same service answers their links, so no photo leaves it. As with the real storage,
 * a link carries a random key and stops working after its time.
 */
@RestController
@ConditionalOnProperty(name = ["yfa.photos.mode"], havingValue = "local")
class LocalPhotoStorage(environment: Environment, @Value("\${yfa.photos.folder}") folder: String) : PhotoStorage {
    private class Link(val userId: UUID, val expiresAt: Instant)

    init {
        check(FakeTokenVerifier.LOCAL_PROFILE in environment.activeProfiles) { "yfa.photos.mode=local is allowed only with the profile '${FakeTokenVerifier.LOCAL_PROFILE}'" }
    }

    private val folder: Path = Files.createDirectories(Path.of(folder))
    private val links = ConcurrentHashMap<UUID, Link>()

    private fun file(userId: UUID): Path = folder.resolve("$userId.webp")

    override fun put(userId: UUID, webp: ByteArray) {
        Files.write(file(userId), webp)
    }

    override fun delete(userId: UUID) {
        Files.deleteIfExists(file(userId))
    }

    override fun signedLink(userId: UUID, ttl: Duration): String {
        check(Files.exists(file(userId))) { "no photo" }
        val now = Instant.now()
        links.values.removeIf { !it.expiresAt.isAfter(now) }
        val key = UUID.randomUUID()
        links[key] = Link(userId, now.plus(ttl))
        return ServletUriComponentsBuilder.fromCurrentContextPath().path("/internal/photos/{id}.webp").queryParam("key", key).buildAndExpand(userId).toUriString()
    }

    @GetMapping("/internal/photos/{id}.webp")
    fun read(@PathVariable id: UUID, @RequestParam key: UUID): ResponseEntity<ByteArray> {
        val link = links[key]?.takeIf { it.userId == id && it.expiresAt.isAfter(Instant.now()) }
        if (link == null || !Files.exists(file(id))) return ResponseEntity.notFound().build()
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("image/webp")).cacheControl(CacheControl.noStore()).body(Files.readAllBytes(file(id)))
    }
}
