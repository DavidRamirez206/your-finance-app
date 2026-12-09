package com.yourfinanceapp.backend.support

import com.yourfinanceapp.backend.profile.infrastructure.PhotoStorage
import java.time.Duration
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Component

/** Stands in for Supabase Storage in tests: one file per user, kept in memory. */
@Component
@ConditionalOnProperty(name = ["yfa.photos.mode"], havingValue = "fake")
class FakePhotoStorage : PhotoStorage {
    val files = ConcurrentHashMap<UUID, ByteArray>()

    /** When true, deleting fails as the real service can. */
    @Volatile var failDeletes = false

    override fun put(userId: UUID, webp: ByteArray) {
        files[userId] = webp
    }

    override fun delete(userId: UUID) {
        check(!failDeletes) { "storage unavailable" }
        files.remove(userId)
    }

    override fun signedLink(userId: UUID, ttl: Duration): String {
        check(files.containsKey(userId)) { "no photo" }
        return "https://storage.test/profile-photos/$userId.webp?ttl=${ttl.seconds}"
    }
}
