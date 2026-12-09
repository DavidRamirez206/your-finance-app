package com.yourfinanceapp.backend.social

import com.yourfinanceapp.backend.common.security.FakeTokenVerifier
import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestDatabase
import com.yourfinanceapp.backend.support.TestUser
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put

/** Social requests that lack a part, name someone who is not there, or are not the caller's to make. */
class SocialEdgesIT : IntegrationTest() {
    private fun call(user: TestUser, builder: MockHttpServletRequestBuilder, body: Any? = null): MockHttpServletResponse {
        builder.header(FakeTokenVerifier.HEADER, user.firebaseUid)
        if (body != null) builder.contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(body))
        return mockMvc.perform(builder).andReturn().response
    }

    private fun key(response: MockHttpServletResponse) = mapper.readTree(response.contentAsString.ifEmpty { "{}" }).path("messageKey").asText()

    private fun sent(from: TestUser, to: TestUser): String {
        val response = call(from, post("/v1/friend-requests"), mapOf("userId" to to.id))
        assertEquals(201, response.status, response.contentAsString)
        return mapper.readTree(response.contentAsString).path("id").asText()
    }

    @Test
    fun `BR-SOC-003 a request without a person, or to someone who does not exist`() {
        val ana = registerUser()
        assertEquals("error.br_soc_003.unavailable", key(call(ana, post("/v1/friend-requests"), emptyMap<String, Any>())))
        assertEquals("error.br_soc_003.unavailable", key(call(ana, post("/v1/friend-requests"), mapOf("userId" to UUID.randomUUID()))))
        assertEquals("0", TestDatabase.queryAsOwner("select count(*) from app.friend_request where sender_id = '${ana.id}'"))
    }

    @Test
    fun `BR-SOC-003 answering and cancelling - without an answer, a request that is not there, and someone else's side`() {
        val ana = registerUser()
        val luis = registerUser()
        val id = sent(ana, luis)
        assertEquals("error.br_soc_003.answer", key(call(luis, post("/v1/friend-requests/$id/answer"), mapOf("accept" to null))))
        assertEquals(404, call(luis, post("/v1/friend-requests/${UUID.randomUUID()}/answer"), mapOf("accept" to true)).status)
        assertEquals(404, call(ana, delete("/v1/friend-requests/${UUID.randomUUID()}")).status)
        // The sender cannot answer their own request, and the receiver cannot cancel it.
        assertEquals("error.br_soc_003.not_pending", key(call(ana, post("/v1/friend-requests/$id/answer"), mapOf("accept" to true))))
        assertEquals("error.br_soc_003.not_pending", key(call(luis, delete("/v1/friend-requests/$id"))))
        assertEquals("pending", TestDatabase.queryAsOwner("select state from app.friend_request where id = '$id'"))
        assertEquals(204, call(ana, delete("/v1/friend-requests/$id")).status)
        assertEquals("error.br_soc_003.not_pending", key(call(ana, delete("/v1/friend-requests/$id"))))
    }

    @Test
    fun `BR-SOC-005 BR-SOC-006 blocking and reporting oneself or nobody`() {
        val ana = registerUser()
        assertEquals("error.br_soc_005.self", key(call(ana, put("/v1/blocks/${ana.id}"))))
        assertEquals(404, call(ana, put("/v1/blocks/${UUID.randomUUID()}")).status)
        assertEquals("error.br_soc_006.user", key(call(ana, post("/v1/reports"), mapOf("reason" to "spam"))))
        assertEquals("error.br_soc_006.self", key(call(ana, post("/v1/reports"), mapOf("userId" to ana.id, "reason" to "spam"))))
        assertEquals(404, call(ana, post("/v1/reports"), mapOf("userId" to UUID.randomUUID(), "reason" to "spam")).status)
        // Ending a friendship that does not exist and lifting a block that was never there change nothing.
        val luis = registerUser()
        assertEquals(204, call(ana, delete("/v1/friends/${luis.id}")).status)
        assertEquals(204, call(ana, delete("/v1/blocks/${luis.id}")).status)
        assertEquals("0", TestDatabase.queryAsOwner("select count(*) from app.user_report where reporter_id = '${ana.id}'"))
    }

    @Test
    fun `BR-SOC-007 accepting the terms without saying which version`() {
        val ana = registerUser()
        assertEquals("error.br_soc_007.version", key(call(ana, post("/v1/terms-acceptance"), emptyMap<String, Any>())))
    }
}
