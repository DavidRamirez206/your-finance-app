package com.yourfinanceapp.backend.profile.infrastructure

import com.yourfinanceapp.backend.common.db.UserTransaction
import com.yourfinanceapp.backend.common.security.CurrentUser
import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.auth.ProfilePhotos
import jakarta.servlet.http.HttpServletRequest
import java.time.Clock
import java.time.Duration
import java.util.UUID
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

/**
 * The profile photo (FR-AUT-014, BR-AUT-011, ADR-0020): online only. Setting it overwrites the previous
 * one and increments `profile_photo_version`, which every device of the user gets in the change feed.
 */
@RestController
class PhotoController(
    private val userTransaction: UserTransaction,
    private val storage: PhotoStorage,
    private val clock: Clock,
) {
    @PutMapping("/v1/profile/photo", consumes = ["image/webp"])
    fun put(@RequestBody body: ByteArray, request: HttpServletRequest): ResponseEntity<Any> {
        val checked = ProfilePhotos.checkStored(body)
        if (checked is RuleResult.Rejected) {
            return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
                .body(mapOf("ruleId" to "BR-AUT-011", "messageKey" to "error.br_aut_011." + checked.violation.detail))
        }
        val userId = CurrentUser.of(request)
        storage.put(userId, body)
        val version = userTransaction.run(userId) { db ->
            db.sql("update app.app_user set profile_photo_version = coalesce(profile_photo_version, 0) + 1 where id = ? returning profile_photo_version")
                .param(userId).query(Int::class.java).single()
        }
        return ResponseEntity.ok(mapOf("photoVersion" to version))
    }

    @DeleteMapping("/v1/profile/photo")
    fun delete(request: HttpServletRequest): ResponseEntity<Any> {
        val userId = CurrentUser.of(request)
        storage.delete(userId)
        userTransaction.run(userId) { db -> db.sql("update app.app_user set profile_photo_version = null where id = ?").param(userId).update() }
        return ResponseEntity.noContent().build()
    }

    /** The owner and the people they share a list or group with (BR-AUT-011, `app.user_directory`). */
    @GetMapping("/v1/users/{id}/photo")
    fun link(@PathVariable id: UUID, request: HttpServletRequest): ResponseEntity<Any> {
        val version = userTransaction.run(CurrentUser.of(request)) { db ->
            db.sql("select profile_photo_version from app.user_directory where id = ?").param(id).query { rs, _ -> rs.getObject(1) as Int? }.list().firstOrNull()
        } ?: return ResponseEntity.notFound().build()
        val expiresAt = clock.instant().plus(LINK_TTL)
        return ResponseEntity.ok(mapOf("url" to storage.signedLink(id, LINK_TTL), "photoVersion" to version, "expiresAt" to expiresAt.toString()))
    }

    companion object {
        val LINK_TTL: Duration = Duration.ofMinutes(5)
    }
}
