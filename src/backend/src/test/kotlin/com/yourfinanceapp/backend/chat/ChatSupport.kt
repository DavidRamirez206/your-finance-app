package com.yourfinanceapp.backend.chat

import com.fasterxml.jackson.databind.JsonNode
import com.yourfinanceapp.backend.common.security.FakeTokenVerifier
import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestUser
import java.util.UUID
import kotlin.test.assertEquals
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put

/** Calls of the chat for the integration tests (FR-CHT-001 to FR-CHT-007). */
abstract class ChatSupport : IntegrationTest() {
    protected fun call(user: TestUser, builder: MockHttpServletRequestBuilder, body: Any? = null): MockHttpServletResponse {
        val request = builder.header(FakeTokenVerifier.HEADER, user.firebaseUid)
        if (body != null) request.contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(body))
        return mockMvc.perform(request).andReturn().response
    }

    protected fun json(response: MockHttpServletResponse): JsonNode = mapper.readTree(response.contentAsString.ifEmpty { "{}" })

    protected fun key(response: MockHttpServletResponse): String = json(response).path("messageKey").asText()

    /** A user who accepted the terms of the chat (BR-SOC-007). */
    protected fun chatter(): TestUser = registerUser().also { accept(it) }

    protected fun accept(user: TestUser) = assertEquals(204, call(user, post("/v1/terms-acceptance"), mapOf("version" to 1)).status)

    protected fun direct(user: TestUser, other: TestUser): UUID {
        val answer = call(user, post("/v1/chat/direct"), mapOf("userId" to other.id))
        assertEquals(200, answer.status, answer.contentAsString)
        return UUID.fromString(json(answer).path("conversationId").asText())
    }

    protected fun group(user: TestUser, name: String, vararg people: TestUser, id: UUID = UUID.randomUUID()): MockHttpServletResponse =
        call(user, post("/v1/chat/groups"), mapOf("id" to id, "name" to name, "people" to people.map { it.id }))

    protected fun groupId(user: TestUser, name: String, vararg people: TestUser): UUID {
        val answer = group(user, name, *people)
        assertEquals(201, answer.status, answer.contentAsString)
        return UUID.fromString(json(answer).path("conversationId").asText())
    }

    protected fun send(user: TestUser, chat: UUID, text: String, id: UUID = UUID.randomUUID()): MockHttpServletResponse =
        call(user, post("/v1/chat/messages"), mapOf("id" to id, "conversationId" to chat, "text" to text))

    protected fun sent(user: TestUser, chat: UUID, text: String, id: UUID = UUID.randomUUID()): UUID = id.also {
        val answer = send(user, chat, text, id)
        assertEquals(200, answer.status, answer.contentAsString)
    }

    protected fun edit(user: TestUser, id: UUID, text: String) = call(user, put("/v1/chat/messages/$id"), mapOf("text" to text))

    protected fun remove(user: TestUser, id: UUID) = call(user, delete("/v1/chat/messages/$id"))

    protected fun feed(user: TestUser): JsonNode = json(call(user, get("/v1/changes?since=0&limit=1000")))

    protected fun rows(user: TestUser, table: String): List<JsonNode> = feed(user).path("changes").filter { it.path("table").asText() == table }.map { it.path("row") }

    /** The texts of a chat as [user] downloads them, in the server's order; a deleted one as null. */
    protected fun texts(user: TestUser, chat: UUID): List<String?> = rows(user, "chat_message")
        .filter { it.path("conversation_id").asText() == chat.toString() && it.path("kind").asText() == "text" }
        .sortedBy { it.path("position").asLong() }
        .map { if (it.path("body").isNull) null else it.path("body").asText() }

    protected fun device(user: TestUser): String = ("chat-" + UUID.randomUUID()).also { token ->
        assertEquals(204, call(user, post("/v1/devices"), mapOf("id" to UUID.randomUUID(), "pushToken" to token, "timeZone" to "America/Bogota")).status)
    }
}
