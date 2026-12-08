package com.yourfinanceapp.backend.social.infrastructure

import com.yourfinanceapp.backend.common.db.UserTransaction
import com.yourfinanceapp.backend.common.security.CurrentUser
import com.yourfinanceapp.backend.social.application.Friends
import com.yourfinanceapp.backend.social.application.Outcome
import com.yourfinanceapp.backend.social.application.PublicUser
import com.yourfinanceapp.backend.social.application.Refusal
import jakarta.servlet.http.HttpServletRequest
import java.util.UUID
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

data class FriendRequestBody(val userId: UUID? = null)

data class AnswerBody(val accept: Boolean? = null)

data class ReportBody(val userId: UUID? = null, val reason: String? = null, val text: String? = null)

data class TermsBody(val version: Int? = null)

/**
 * Social endpoints (FR-SOC-001 to FR-SOC-008). They need the server, so they are direct calls and not
 * uploaded commands (BR-XCT-009); what they change reaches every device through the change feed.
 */
@RestController
class SocialController(private val userTransaction: UserTransaction, private val friends: Friends) {

    @GetMapping("/v1/users")
    fun search(@RequestParam(defaultValue = "") query: String, @RequestParam(defaultValue = "0") page: Int, request: HttpServletRequest): ResponseEntity<Any> {
        val userId = CurrentUser.of(request)
        return respond(userTransaction.run(userId) { db -> friends.search(db, userId, query, page) }) {
            ResponseEntity.ok(mapOf("users" to it.users.map(::json), "more" to it.more))
        }
    }

    @GetMapping("/v1/users/{id}")
    fun profile(@PathVariable id: UUID, request: HttpServletRequest): ResponseEntity<Any> {
        val userId = CurrentUser.of(request)
        return respond(userTransaction.run(userId) { db -> friends.profile(db, userId, id) }) { (user, relation) ->
            ResponseEntity.ok(json(user) + mapOf("relation" to relation.state, "requestId" to relation.requestId))
        }
    }

    @PostMapping("/v1/friend-requests")
    fun send(@RequestBody body: FriendRequestBody, request: HttpServletRequest): ResponseEntity<Any> {
        val userId = CurrentUser.of(request)
        val other = body.userId ?: return refusal(Refusal("BR-SOC-003", "unavailable"))
        return respond(userTransaction.runForPair(userId, other) { db -> friends.send(db, userId, other) }) {
            ResponseEntity.status(HttpStatus.CREATED).body(mapOf("id" to it))
        }
    }

    @PostMapping("/v1/friend-requests/{id}/answer")
    fun answer(@PathVariable id: UUID, @RequestBody body: AnswerBody, request: HttpServletRequest): ResponseEntity<Any> {
        val userId = CurrentUser.of(request)
        val accept = body.accept ?: return refusal(Refusal("BR-SOC-003", "answer"))
        return onRequest(userId, id) { db -> friends.answer(db, userId, id, accept) }
    }

    @DeleteMapping("/v1/friend-requests/{id}")
    fun cancel(@PathVariable id: UUID, request: HttpServletRequest): ResponseEntity<Any> {
        val userId = CurrentUser.of(request)
        return onRequest(userId, id) { db -> friends.cancel(db, userId, id) }
    }

    @DeleteMapping("/v1/friends/{userId}")
    fun unfriend(@PathVariable userId: UUID, request: HttpServletRequest): ResponseEntity<Any> {
        val current = CurrentUser.of(request)
        return respond(userTransaction.runForPair(current, userId) { db -> friends.unfriend(db, current, userId) }) { ResponseEntity.noContent().build() }
    }

    @PutMapping("/v1/blocks/{userId}")
    fun block(@PathVariable userId: UUID, request: HttpServletRequest): ResponseEntity<Any> {
        val current = CurrentUser.of(request)
        return respond(userTransaction.runForPair(current, userId) { db -> friends.block(db, current, userId) }) { ResponseEntity.noContent().build() }
    }

    @DeleteMapping("/v1/blocks/{userId}")
    fun unblock(@PathVariable userId: UUID, request: HttpServletRequest): ResponseEntity<Any> {
        val current = CurrentUser.of(request)
        return respond(userTransaction.run(current) { db -> friends.unblock(db, current, userId) }) { ResponseEntity.noContent().build() }
    }

    @PostMapping("/v1/reports")
    fun report(@RequestBody body: ReportBody, request: HttpServletRequest): ResponseEntity<Any> {
        val current = CurrentUser.of(request)
        val other = body.userId ?: return refusal(Refusal("BR-SOC-006", "user"))
        return respond(userTransaction.run(current) { db -> friends.report(db, current, other, body.reason, body.text) }) { ResponseEntity.noContent().build() }
    }

    @GetMapping("/v1/terms")
    fun terms(request: HttpServletRequest): ResponseEntity<Any> {
        val current = CurrentUser.of(request)
        return ResponseEntity.ok(userTransaction.run(current) { db -> friends.terms(db, current) })
    }

    @PostMapping("/v1/terms-acceptance")
    fun acceptTerms(@RequestBody body: TermsBody, request: HttpServletRequest): ResponseEntity<Any> {
        val current = CurrentUser.of(request)
        val version = body.version ?: return refusal(Refusal("BR-SOC-007", "version"))
        return respond(userTransaction.run(current) { db -> friends.acceptTerms(db, current, version) }) { ResponseEntity.noContent().build() }
    }

    /** Reads the two users of a request first, so both are locked in order before it changes. */
    private fun onRequest(userId: UUID, requestId: UUID, step: (org.springframework.jdbc.core.simple.JdbcClient) -> Outcome<Unit>): ResponseEntity<Any> {
        val parties = userTransaction.run(userId) { db -> friends.partiesOf(db, requestId) } ?: return ResponseEntity.notFound().build()
        val other = if (parties.first == userId) parties.second else parties.first
        return respond(userTransaction.runForPair(userId, other, step)) { ResponseEntity.noContent().build() }
    }

    private fun json(user: PublicUser): Map<String, Any?> = mapOf(
        "id" to user.id, "username" to user.username, "firstName" to user.firstName, "lastName" to user.lastName,
        "profileIcon" to user.profileIcon, "photoVersion" to user.photoVersion,
    )

    private fun <T> respond(outcome: Outcome<T>, ok: (T) -> ResponseEntity<Any>): ResponseEntity<Any> = when (outcome) {
        is Outcome.Done -> ok(outcome.value)
        is Outcome.Refused -> refusal(outcome.refusal)
    }

    private fun refusal(refusal: Refusal): ResponseEntity<Any> {
        val status = when {
            refusal.notFound -> HttpStatus.NOT_FOUND
            refusal.reason.startsWith("too_many") -> HttpStatus.TOO_MANY_REQUESTS
            else -> HttpStatus.UNPROCESSABLE_ENTITY
        }
        return ResponseEntity.status(status).body(
            mapOf("ruleId" to refusal.ruleId, "messageKey" to "error." + refusal.ruleId.lowercase().replace('-', '_') + "." + refusal.reason),
        )
    }
}
