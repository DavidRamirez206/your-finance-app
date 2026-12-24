package com.yourfinanceapp.backend.support

import com.fasterxml.jackson.databind.JsonNode
import com.yourfinanceapp.backend.common.security.FakeTokenVerifier
import java.util.UUID
import kotlin.test.assertEquals
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post

/** Calls as a signed-in user, for the integration tests. */
abstract class ApiTest : IntegrationTest() {
    protected fun call(user: TestUser, builder: MockHttpServletRequestBuilder, body: Any? = null): MockHttpServletResponse {
        val request = builder.header(FakeTokenVerifier.HEADER, user.firebaseUid)
        if (body != null) request.contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(body))
        return mockMvc.perform(request).andReturn().response
    }

    protected fun json(response: MockHttpServletResponse): JsonNode = mapper.readTree(response.contentAsString.ifEmpty { "{}" })

    protected fun key(response: MockHttpServletResponse): String = json(response).path("messageKey").asText()

    protected fun feed(user: TestUser): JsonNode = json(call(user, get("/v1/changes?since=0&limit=1000")))

    protected fun rows(user: TestUser, table: String): List<JsonNode> = feed(user).path("changes").filter { it.path("table").asText() == table }.map { it.path("row") }

    protected fun device(user: TestUser): String = ("device-" + UUID.randomUUID()).also { token ->
        assertEquals(204, call(user, post("/v1/devices"), mapOf("id" to UUID.randomUUID(), "pushToken" to token, "timeZone" to "America/Bogota")).status)
    }
}
