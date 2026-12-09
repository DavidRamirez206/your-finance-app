package com.yourfinanceapp.backend.chat.infrastructure

import com.yourfinanceapp.backend.chat.application.Chats
import com.yourfinanceapp.backend.chat.application.StoredMessage
import com.yourfinanceapp.backend.common.db.UserTransaction
import com.yourfinanceapp.backend.common.security.CurrentUser
import com.yourfinanceapp.backend.common.web.Outcomes
import jakarta.servlet.http.HttpServletRequest
import java.util.UUID
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

data class DirectChatBody(val userId: UUID? = null)

data class GroupChatBody(val id: UUID? = null, val name: String? = null, val people: List<UUID> = emptyList())

data class NameBody(val name: String? = null)

data class PeopleBody(val people: List<UUID> = emptyList())

data class MessageBody(val id: UUID? = null, val conversationId: UUID? = null, val text: String? = null)

data class TextBody(val text: String? = null)

/** The chat's calls (FR-CHT-001 to FR-CHT-004, FR-CHT-007, ADR-0028); messages arrive live through the socket. */
@RestController
class ChatController(private val users: UserTransaction, private val chats: Chats) {

    @PostMapping("/v1/chat/direct")
    fun direct(@RequestBody body: DirectChatBody, request: HttpServletRequest): ResponseEntity<Any> {
        val other = body.userId ?: return invalid()
        return Outcomes.respond(users.run(CurrentUser.of(request)) { db -> chats.openDirect(db, CurrentUser.of(request), other) }) { ResponseEntity.ok(mapOf("conversationId" to it)) }
    }

    @PostMapping("/v1/chat/groups")
    fun group(@RequestBody body: GroupChatBody, request: HttpServletRequest): ResponseEntity<Any> {
        val id = body.id ?: return invalid()
        return Outcomes.respond(users.run(CurrentUser.of(request)) { db -> chats.createGroup(db, CurrentUser.of(request), id, body.name.orEmpty(), body.people) }) {
            ResponseEntity.status(HttpStatus.CREATED).body(mapOf("conversationId" to it))
        }
    }

    @PutMapping("/v1/chat/groups/{id}/name")
    fun rename(@PathVariable id: UUID, @RequestBody body: NameBody, request: HttpServletRequest): ResponseEntity<Any> =
        Outcomes.respond(users.run(CurrentUser.of(request)) { db -> chats.rename(db, CurrentUser.of(request), id, body.name.orEmpty()) }) { ResponseEntity.noContent().build() }

    @PostMapping("/v1/chat/groups/{id}/people")
    fun add(@PathVariable id: UUID, @RequestBody body: PeopleBody, request: HttpServletRequest): ResponseEntity<Any> =
        Outcomes.respond(users.run(CurrentUser.of(request)) { db -> chats.add(db, CurrentUser.of(request), id, body.people) }) { ResponseEntity.noContent().build() }

    /** Leaving (the user's own id) or removing someone (the manager). */
    @DeleteMapping("/v1/chat/groups/{id}/people/{userId}")
    fun remove(@PathVariable id: UUID, @PathVariable userId: UUID, request: HttpServletRequest): ResponseEntity<Any> =
        Outcomes.respond(users.run(CurrentUser.of(request)) { db -> chats.leave(db, CurrentUser.of(request), id, userId) }) { ResponseEntity.noContent().build() }

    /** Idempotent by the message id the device made (BR-CHT-007). */
    @PostMapping("/v1/chat/messages")
    fun send(@RequestBody body: MessageBody, request: HttpServletRequest): ResponseEntity<Any> {
        val id = body.id ?: return invalid()
        val conversation = body.conversationId ?: return invalid()
        return Outcomes.respond(users.run(CurrentUser.of(request)) { db -> chats.send(db, CurrentUser.of(request), id, conversation, body.text.orEmpty()) }) { ResponseEntity.ok(json(it)) }
    }

    @PutMapping("/v1/chat/messages/{id}")
    fun edit(@PathVariable id: UUID, @RequestBody body: TextBody, request: HttpServletRequest): ResponseEntity<Any> =
        Outcomes.respond(users.run(CurrentUser.of(request)) { db -> chats.edit(db, CurrentUser.of(request), id, body.text.orEmpty()) }) { ResponseEntity.ok(json(it)) }

    @DeleteMapping("/v1/chat/messages/{id}")
    fun delete(@PathVariable id: UUID, request: HttpServletRequest): ResponseEntity<Any> =
        Outcomes.respond(users.run(CurrentUser.of(request)) { db -> chats.delete(db, CurrentUser.of(request), id) }) { ResponseEntity.ok(json(it)) }

    private fun json(message: StoredMessage): Map<String, Any> = mapOf(
        "id" to message.id, "conversationId" to message.conversationId, "position" to message.position,
        "receivedAt" to message.receivedAt.toString(), "edited" to message.edited, "deleted" to message.deleted,
    )

    private fun invalid(): ResponseEntity<Any> = ResponseEntity.badRequest().body(mapOf("error" to "invalid_request"))
}
