package com.yourfinanceapp.backend.sharing

import com.fasterxml.jackson.databind.JsonNode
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

/** Invitations and memberships at their edges: what is missing, what is not theirs, and the limits (BR-SHR-001, BR-SHR-002, BR-GRP-004). */
class SharingEdgesIT : IntegrationTest() {
    private fun call(user: TestUser, builder: MockHttpServletRequestBuilder, body: Any? = null): MockHttpServletResponse {
        val request = builder.header(FakeTokenVerifier.HEADER, user.firebaseUid)
        if (body != null) request.contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(body))
        return mockMvc.perform(request).andReturn().response
    }

    private fun json(response: MockHttpServletResponse): JsonNode = mapper.readTree(response.contentAsString.ifEmpty { "{}" })

    private fun key(response: MockHttpServletResponse) = json(response).path("messageKey").asText()

    private fun list(owner: TestUser): UUID = UUID.randomUUID().also { id ->
        asUser(owner) { it.sql("insert into app.shopping_list (id, owner_id, name, currency) values (?, ?, 'Party', 'COP')").params(id, owner.id).update() }
    }

    private fun group(owner: TestUser): UUID = UUID.randomUUID().also { id ->
        asUser(owner) { it.sql("insert into app.grp (id, owner_id, name, color) values (?, ?, 'Home', '#2E7D32')").params(id, owner.id).update() }
    }

    private fun member(kind: String, thing: UUID, user: TestUser) =
        TestDatabase.asOwner("insert into app.membership (kind, thing_id, user_id) values ('$kind', '$thing', '${user.id}')")

    private fun invite(owner: TestUser, kind: String?, thing: UUID?, users: List<UUID>) =
        call(owner, post("/v1/invitations"), mapOf("kind" to kind, "thingId" to thing, "userIds" to users))

    private fun invited(owner: TestUser, kind: String, thing: UUID, user: TestUser): String {
        val response = invite(owner, kind, thing, listOf(user.id))
        assertEquals(201, response.status, response.contentAsString)
        return json(response).path("ids").first().asText()
    }

    @Test
    fun `BR-SHR-001 an invitation without a thing, to nobody, or to more people than fit`() {
        val ana = registerUser()
        val party = list(ana)
        assertEquals(404, invite(ana, "list", null, listOf(UUID.randomUUID())).status)
        assertEquals("error.br_shr_001.nobody", key(invite(ana, "list", party, emptyList())))
        assertEquals("error.br_shr_001.kind", key(invite(ana, null, party, listOf(UUID.randomUUID()))))
        assertEquals("error.br_shr_001.kind", key(invite(ana, "account", party, listOf(UUID.randomUUID()))))
        // Ten people at most: the owner and nine more, never in one request.
        assertEquals("error.br_shr_002.full", key(invite(ana, "list", party, List(10) { UUID.randomUUID() })))
        // A thing the user is not in, or one that does not exist, is not there.
        val luis = registerUser()
        assertEquals(404, invite(luis, "list", party, listOf(ana.id)).status)
        assertEquals(404, invite(ana, "list", UUID.randomUUID(), listOf(luis.id)).status)
        assertEquals(0L, TestDatabase.queryAsOwner("select count(*) from app.invitation where thing_id = '$party'").toLong())
    }

    @Test
    fun `BR-SHR-001 answering - an invitation that is not there, someone else's, or without an answer`() {
        val ana = registerUser()
        val luis = registerUser()
        val marta = registerUser()
        befriend(ana, luis)
        val id = invited(ana, "list", list(ana), luis)
        assertEquals(404, call(luis, post("/v1/invitations/${UUID.randomUUID()}/answer"), mapOf("accept" to true)).status)
        assertEquals(404, call(marta, post("/v1/invitations/$id/answer"), mapOf("accept" to true)).status)
        assertEquals("error.br_shr_001.answer", key(call(luis, post("/v1/invitations/$id/answer"), mapOf("accept" to null))))
        assertEquals("pending", TestDatabase.queryAsOwner("select state from app.invitation where id = '$id'"))
        assertEquals(204, call(luis, post("/v1/invitations/$id/answer"), mapOf("accept" to true)).status)
    }

    @Test
    fun `BR-GRP-004 a sixth group cannot be joined, and declining it is still possible`() {
        val ana = registerUser()
        val luis = registerUser()
        befriend(ana, luis)
        repeat(5) { member("group", group(registerUser()), luis) }
        val sixth = group(ana)
        val id = invited(ana, "group", sixth, luis)
        assertEquals("error.br_grp_004.too_many_groups", key(call(luis, post("/v1/invitations/$id/answer"), mapOf("accept" to true))))
        assertEquals(5L, TestDatabase.queryAsOwner("select count(*) from app.membership where user_id = '${luis.id}' and kind = 'group'").toLong())
        assertEquals(204, call(luis, post("/v1/invitations/$id/answer"), mapOf("accept" to false)).status)
    }

    @Test
    fun `BR-SHR-001 cancelling - only the inviter or the owner, and only while it is pending`() {
        val ana = registerUser()
        val luis = registerUser()
        val marta = registerUser()
        befriend(ana, luis)
        val party = list(ana)
        member("list", party, marta)
        val id = invited(ana, "list", party, luis)
        assertEquals(404, call(ana, delete("/v1/invitations/${UUID.randomUUID()}")).status)
        // A member who neither sent it nor owns the list.
        assertEquals("error.br_shr_001.not_owner", key(call(marta, delete("/v1/invitations/$id"))))
        assertEquals(204, call(luis, post("/v1/invitations/$id/answer"), mapOf("accept" to false)).status)
        assertEquals("error.br_shr_001.not_pending", key(call(ana, delete("/v1/invitations/$id"))))
    }

    @Test
    fun `FR-SHR-003 leaving and removing - kinds not built, outsiders, the owner, and people who are not members`() {
        val ana = registerUser()
        val luis = registerUser()
        val marta = registerUser()
        val party = list(ana)
        member("list", party, luis)
        assertEquals("error.br_shr_001.kind", key(call(luis, delete("/v1/memberships/goal/$party"))))
        assertEquals(404, call(marta, delete("/v1/memberships/list/$party")).status)
        assertEquals("error.br_shr_001.kind", key(call(ana, delete("/v1/memberships/goal/$party/members/${luis.id}"))))
        assertEquals(404, call(marta, delete("/v1/memberships/list/$party/members/${luis.id}")).status)
        assertEquals("error.br_shr_001.not_owner", key(call(luis, delete("/v1/memberships/list/$party/members/${ana.id}"))))
        assertEquals("error.br_shr_001.self", key(call(ana, delete("/v1/memberships/list/$party/members/${ana.id}"))))
        assertEquals("error.br_shr_001.not_member", key(call(ana, delete("/v1/memberships/list/$party/members/${marta.id}"))))
        assertEquals(2L, TestDatabase.queryAsOwner("select count(*) from app.membership where thing_id = '$party'").toLong())
        assertEquals(204, call(ana, delete("/v1/memberships/list/$party/members/${luis.id}")).status)
        assertEquals(404, call(luis, delete("/v1/memberships/list/$party")).status)
    }
}
