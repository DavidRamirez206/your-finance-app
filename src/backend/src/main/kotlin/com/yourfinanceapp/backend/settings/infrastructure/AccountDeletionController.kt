package com.yourfinanceapp.backend.settings.infrastructure

import com.google.firebase.auth.AuthErrorCode
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.yourfinanceapp.backend.common.db.UserTransaction
import com.yourfinanceapp.backend.common.events.ChangesForOthers
import com.yourfinanceapp.backend.common.firebase.FirebaseApps
import com.yourfinanceapp.backend.common.security.CurrentUser
import com.yourfinanceapp.backend.common.security.FakeTokenVerifier
import com.yourfinanceapp.backend.sharing.application.SharedThingsHandedOver
import com.yourfinanceapp.backend.sharing.application.SharingCircle
import com.yourfinanceapp.backend.social.application.SocialCircle
import com.yourfinanceapp.rules.settings.RecentSignIn
import jakarta.servlet.http.HttpServletRequest
import java.time.Clock
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.ApplicationEventPublisher
import org.springframework.core.env.Environment
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.stereotype.Component
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

/** What to delete: `data` (FR-SET-009) or `profile` (FR-SET-010). */
data class DeletionRequest(val scope: String? = null)

/** A profile was deleted: the users who saw it in their social rows get its tombstones (BR-SET-007). */
data class ProfileDeleted(override val affectedUsers: Set<UUID>) : ChangesForOthers

/** Removes sign-in identities from the identity provider (FR-SET-010). */
interface IdentityAccounts {
    fun delete(firebaseUid: String)
}

/** Deletes the Firebase Authentication user, which also ends every session of that user. */
@Component
@ConditionalOnProperty(name = ["yfa.auth.mode"], havingValue = "firebase", matchIfMissing = true)
class FirebaseIdentityAccounts : IdentityAccounts {
    override fun delete(firebaseUid: String) {
        try {
            FirebaseAuth.getInstance(FirebaseApps.default()).deleteUser(firebaseUid)
        } catch (e: FirebaseAuthException) {
            // Already gone: nothing left to delete.
            if (e.authErrorCode != AuthErrorCode.USER_NOT_FOUND) throw e
        }
    }
}

/** Local runs only, with the fake token verifier: remembers the identities it was asked to delete. */
@Component
@ConditionalOnProperty(name = ["yfa.auth.mode"], havingValue = "fake")
class FakeIdentityAccounts(environment: Environment) : IdentityAccounts {
    init {
        check(FakeTokenVerifier.LOCAL_PROFILE in environment.activeProfiles)
    }

    val deleted = CopyOnWriteArrayList<String>()

    override fun delete(firebaseUid: String) {
        deleted += firebaseUid
    }
}

/**
 * `POST /v1/account-deletion` (ADR-0020): deletes all the user's data, or the profile with it. Accepted
 * only from a sign-in at most 5 minutes old (BR-SET-008, DEC-094, ADR-0025); online only, so the app
 * checks connectivity before asking for the password.
 */
@RestController
class AccountDeletionController(
    private val userTransaction: UserTransaction,
    private val identities: IdentityAccounts,
    private val photos: com.yourfinanceapp.backend.profile.infrastructure.PhotoStorage,
    private val clock: Clock,
    private val circle: SocialCircle,
    private val sharingCircle: SharingCircle,
    private val events: ApplicationEventPublisher,
    private val sharedPlans: com.yourfinanceapp.backend.planned.application.SharedPlanHandOver,
) {
    @PostMapping("/v1/account-deletion")
    fun delete(@RequestBody body: DeletionRequest, request: HttpServletRequest): ResponseEntity<Any> {
        val scope = body.scope
        if (scope != DATA && scope != PROFILE) return rejected("BR-XCT-008", "scope", HttpStatus.BAD_REQUEST)
        if (!RecentSignIn.isRecent(CurrentUser.identity(request).signedInAt, clock.instant())) {
            return rejected("BR-SET-008", "sign_in_again", HttpStatus.FORBIDDEN)
        }
        val userId = CurrentUser.of(request)
        // BR-SHR-006: the members of what is handed over, and the other side of each pending invitation, are
        // found before the rows go; the deletion waits for every writer of those shared things.
        val sharing = sharingCircle.of(userId)
        if (scope == DATA) {
            userTransaction.runAfterSharedWriters(userId) { db ->
                val handed = sharedPlans.before(db, null)
                db.sql("select app.delete_own_data()").query { _, _ -> 0 }.list()
                sharedPlans.after(handed)
                events.publishEvent(SharedThingsHandedOver(sharing))
            }
        } else {
            // Found before the rows go; a request or friendship created in between is caught by the safety sync.
            val related = circle.of(userId)
            val firebaseUid = userTransaction.runAfterSharedWriters(userId) { db ->
                val handed = sharedPlans.before(db, null)
                db.sql("select app.delete_own_profile()").query(String::class.java).single()
                    .also {
                        sharedPlans.after(handed)
                        events.publishEvent(ProfileDeleted(related))
                        events.publishEvent(SharedThingsHandedOver(sharing))
                    }
            }
            // BR-SET-007: the photo goes with the profile; "delete all data" keeps it.
            try {
                photos.delete(userId)
            } catch (e: RuntimeException) {
                LoggerFactory.getLogger(javaClass).warn("profile photo not deleted error={}", e.javaClass.simpleName)
            }
            // After the rows are gone: if this fails, the person can sign in again and is asked to register.
            identities.delete(firebaseUid)
        }
        LoggerFactory.getLogger(javaClass).info("account deletion scope={}", scope)
        return ResponseEntity.noContent().build()
    }

    private fun rejected(ruleId: String, reason: String, status: HttpStatus): ResponseEntity<Any> =
        ResponseEntity.status(status).body(mapOf("ruleId" to ruleId, "messageKey" to "error." + ruleId.lowercase().replace('-', '_') + "." + reason))

    private companion object {
        const val DATA = "data"
        const val PROFILE = "profile"
    }
}
