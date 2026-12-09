package com.yourfinanceapp.backend.sharing.infrastructure

import com.yourfinanceapp.backend.common.db.UserTransaction
import com.yourfinanceapp.backend.common.security.CurrentUser
import com.yourfinanceapp.backend.common.web.Outcomes
import com.yourfinanceapp.backend.common.web.Refusal
import com.yourfinanceapp.backend.sharing.application.Memberships
import com.yourfinanceapp.backend.sharing.application.Thing
import jakarta.servlet.http.HttpServletRequest
import java.util.UUID
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

data class InvitationBody(val kind: String? = null, val thingId: UUID? = null, val userIds: List<UUID>? = null)

data class InvitationAnswerBody(val accept: Boolean? = null)

/**
 * Invitations and memberships of every shared thing (FR-SHR-001 to FR-SHR-003, ADR-0030). They need the
 * server (BR-XCT-009): direct calls, not uploaded commands; what they change reaches every member's
 * devices through the change feed and a change notice.
 */
@RestController
class SharingController(private val userTransaction: UserTransaction, private val memberships: Memberships) {

    @PostMapping("/v1/invitations")
    fun invite(@RequestBody body: InvitationBody, request: HttpServletRequest): ResponseEntity<Any> {
        val userId = CurrentUser.of(request)
        val thingId = body.thingId ?: return Outcomes.refusal(Refusal("BR-SHR-001", "not_found", notFound = true))
        val invitees = body.userIds.orEmpty()
        if (invitees.size > MAX_INVITEES) return Outcomes.refusal(Refusal("BR-SHR-002", "full"))
        val thing = Thing(body.kind.orEmpty(), thingId)
        // The invitees see the invitation in their feeds: they are locked with the inviter, then the thing.
        val outcome = userTransaction.runLocking(userId, invitees, listOf(thingId)) { db -> memberships.invite(db, userId, thing, invitees) }
        return Outcomes.respond(outcome) { ResponseEntity.status(HttpStatus.CREATED).body(mapOf("ids" to it)) }
    }

    @PostMapping("/v1/invitations/{id}/answer")
    fun answer(@PathVariable id: UUID, @RequestBody body: InvitationAnswerBody, request: HttpServletRequest): ResponseEntity<Any> {
        val userId = CurrentUser.of(request)
        val accept = body.accept ?: return Outcomes.refusal(Refusal("BR-SHR-001", "answer"))
        return onInvitation(userId, id) { db -> memberships.answer(db, userId, id, accept) }
    }

    @DeleteMapping("/v1/invitations/{id}")
    fun cancel(@PathVariable id: UUID, request: HttpServletRequest): ResponseEntity<Any> {
        val userId = CurrentUser.of(request)
        return onInvitation(userId, id) { db -> memberships.cancel(db, userId, id) }
    }

    @DeleteMapping("/v1/memberships/{kind}/{thingId}")
    fun leave(@PathVariable kind: String, @PathVariable thingId: UUID, request: HttpServletRequest): ResponseEntity<Any> {
        val userId = CurrentUser.of(request)
        val outcome = userTransaction.run(userId, shared = listOf(thingId)) { db -> memberships.leave(db, userId, Thing(kind, thingId)) }
        return Outcomes.respond(outcome) { ResponseEntity.noContent().build() }
    }

    @DeleteMapping("/v1/memberships/{kind}/{thingId}/members/{memberId}")
    fun remove(@PathVariable kind: String, @PathVariable thingId: UUID, @PathVariable memberId: UUID, request: HttpServletRequest): ResponseEntity<Any> {
        val userId = CurrentUser.of(request)
        val outcome = userTransaction.runLocking(userId, listOf(memberId), listOf(thingId)) { db -> memberships.remove(db, userId, Thing(kind, thingId), memberId) }
        return Outcomes.respond(outcome) { ResponseEntity.noContent().build() }
    }

    /** Reads the invitation's two people and thing first, so they are locked in order before it changes. */
    private fun onInvitation(
        userId: UUID,
        invitationId: UUID,
        step: (org.springframework.jdbc.core.simple.JdbcClient) -> com.yourfinanceapp.backend.common.web.Outcome<Unit>,
    ): ResponseEntity<Any> {
        val parties = userTransaction.run(userId) { db -> memberships.parties(db, invitationId) }
            ?: return Outcomes.refusal(Refusal("BR-SHR-001", "not_found", notFound = true))
        val outcome = userTransaction.runLocking(userId, listOf(parties.inviterId, parties.inviteeId), listOf(parties.thing.id), step)
        return Outcomes.respond(outcome) { ResponseEntity.noContent().build() }
    }

    private companion object {
        /** BR-SHR-002: nobody invites more people than fit in a thing. */
        const val MAX_INVITEES = 9
    }
}
