package com.yourfinanceapp.backend.social

import com.fasterxml.jackson.databind.JsonNode
import com.yourfinanceapp.backend.common.security.FakeTokenVerifier
import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestDatabase
import com.yourfinanceapp.backend.support.TestUser
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put

/** Social (FR-SOC-001 to FR-SOC-008): search, profiles, friend requests, friends, blocks, reports, terms. */
class SocialIT : IntegrationTest() {
    private fun call(user: TestUser, builder: MockHttpServletRequestBuilder, body: Any? = null): MockHttpServletResponse {
        val request = builder.header(FakeTokenVerifier.HEADER, user.firebaseUid)
        if (body != null) request.contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(body))
        return mockMvc.perform(request).andReturn().response
    }

    private fun json(response: MockHttpServletResponse): JsonNode = mapper.readTree(response.contentAsString.ifEmpty { "{}" })

    /** Every test database is shared, so names carry a token no other test uses. */
    private fun token(): String = "z" + UUID.randomUUID().toString().replace("-", "").filter { it.isLetter() }.take(8)

    private fun named(first: String, last: String, username: String): TestUser {
        val user = registerUser()
        TestDatabase.asOwner("update app.app_user set first_name = '$first', last_name = '$last', username = '$username' where id = '${user.id}'")
        return user
    }

    private fun search(user: TestUser, query: String, page: Int = 0) =
        call(user, get("/v1/users").param("query", query).param("page", page.toString()))

    private fun usernames(response: MockHttpServletResponse): List<String> = json(response).path("users").map { it.path("username").asText() }

    private fun request(from: TestUser, to: TestUser) = call(from, post("/v1/friend-requests"), mapOf("userId" to to.id))

    private fun requestId(response: MockHttpServletResponse): String = json(response).path("id").asText()

    private fun answer(user: TestUser, id: String, accept: Boolean) = call(user, post("/v1/friend-requests/$id/answer"), mapOf("accept" to accept))

    private fun feed(user: TestUser): List<JsonNode> =
        json(call(user, get("/v1/changes?since=0&limit=1000"))).path("changes").toList()

    private fun feedRows(user: TestUser, table: String): List<JsonNode> =
        feed(user).filter { it.path("table").asText() == table }.map { it.path("row") }

    private fun notifications(user: TestUser): List<String> =
        asUser(user) { it.sql("select type || ':' || body from app.notification where user_id = ? order by created_at").param(user.id).query(String::class.java).list() }

    private fun relation(viewer: TestUser, other: TestUser): String = json(call(viewer, get("/v1/users/${other.id}"))).path("relation").asText()

    private fun ruleOf(response: MockHttpServletResponse) = json(response).path("messageKey").asText()

    @Test
    fun `AC-SOC-001-01 fragments in any order`() {
        val t = token()
        named("Ana", "Pérez$t", "ana.perez.$t")
        named("Ana", "Gómez$t", "anag.$t")
        val searcher = registerUser()
        assertEquals(listOf("ana.perez.$t"), usernames(search(searcher, "perez$t ana")))
    }

    @Test
    fun `AC-SOC-001-02 accents and case`() {
        val t = token()
        named("José", "Núñez$t", "jnunez.$t")
        assertEquals(listOf("jnunez.$t"), usernames(search(registerUser(), "NUNEZ$t")))
    }

    @Test
    fun `AC-SOC-001-03 pages of 20`() {
        val t = token()
        val expected = (1..45).map { "a$t.${it.toString().padStart(2, '0')}" }
        expected.forEach { named("Name", "Last", it) }
        val searcher = registerUser()
        val pages = (0..2).map { search(searcher, "a$t.", it) }
        assertEquals(listOf(20, 20, 5), pages.map { usernames(it).size })
        assertEquals(listOf(true, true, false), pages.map { json(it).path("more").asBoolean() })
        assertEquals(expected, pages.flatMap(::usernames))
        // An empty query lists nobody.
        assertEquals(emptyList(), usernames(search(searcher, "   ")))
    }

    @Test
    fun `AC-SOC-001-04 blocked users never appear`() {
        val t = token()
        val ana = named("Ana", "Uno$t", "ana.$t")
        val luis = named("Luis", "Dos$t", "luis.$t")
        val marta = named("Marta", "Tres$t", "marta.$t")
        assertEquals(204, call(ana, put("/v1/blocks/${luis.id}")).status)
        assertEquals(204, call(marta, put("/v1/blocks/${ana.id}")).status)
        assertEquals(emptyList(), usernames(search(ana, "luis.$t")))
        assertEquals(emptyList(), usernames(search(ana, "marta.$t")))
        assertEquals(emptyList(), usernames(search(luis, "ana.$t")))
        assertEquals(listOf("marta.$t"), usernames(search(luis, "marta.$t")))
    }

    @Test
    fun `AC-SOC-001-05 rate limit`() {
        val searcher = registerUser()
        repeat(30) { assertEquals(200, search(searcher, "x$it").status) }
        val refused = search(searcher, "one more")
        assertEquals(429, refused.status)
        assertEquals("error.br_soc_001.too_many_searches", ruleOf(refused))
        // Per user: someone else still searches.
        assertEquals(200, search(registerUser(), "x").status)
        // An empty query asks nothing and does not count.
        assertEquals(200, search(searcher, "   ").status)
        // A minute later the searcher can search again.
        TestDatabase.asOwner("update app.user_search set searched_at = searched_at - interval '61 seconds' where user_id = '${searcher.id}'")
        assertEquals(200, search(searcher, "again").status)
    }

    @Test
    fun `AC-SOC-001-06 public fields only`() {
        val t = token()
        named("Ana", "Pérez$t", "ana.$t")
        val result = json(search(registerUser(), "ana.$t")).path("users").first()
        // Null fields (a photo that does not exist) are left out of answers.
        assertTrue(setOf("id", "username", "firstName", "lastName", "profileIcon", "photoVersion").containsAll(result.fieldNames().asSequence().toSet()))
        assertEquals("Ana", result.path("firstName").asText())
    }

    @Test
    fun `AC-SOC-002-02 blocked`() {
        val ana = registerUser()
        val luis = registerUser()
        assertEquals(200, call(ana, get("/v1/users/${luis.id}")).status)
        call(luis, put("/v1/blocks/${ana.id}"))
        assertEquals(404, call(ana, get("/v1/users/${luis.id}")).status)
        assertEquals(404, call(luis, get("/v1/users/${ana.id}")).status)
    }

    @Test
    fun `AC-SOC-003-01 send`() {
        val ana = registerUser()
        val luis = registerUser()
        val sent = request(ana, luis)
        assertEquals(201, sent.status)
        assertEquals("request_received", relation(luis, ana))
        assertEquals("request_sent", relation(ana, luis))
        val row = feedRows(luis, "friend_request").single()
        assertEquals("pending", row.path("state").asText())
        assertEquals(ana.id.toString(), row.path("other").path("id").asText())
        assertEquals("Ana", row.path("other").path("first_name").asText())
        assertFalse(row.path("other").has("email"))
        assertEquals(listOf("friends:Ana Pérez wants to be your friend."), notifications(luis))
    }

    @Test
    fun `AC-SOC-003-02 one pending at a time`() {
        val ana = registerUser()
        val luis = registerUser()
        request(ana, luis)
        assertEquals("error.br_soc_003.pending", ruleOf(request(ana, luis)))
        assertEquals("error.br_soc_003.pending", ruleOf(request(luis, ana)))
        assertEquals("error.br_soc_003.self", ruleOf(request(ana, ana)))
    }

    @Test
    fun `AC-SOC-003-03 cancel`() {
        val ana = registerUser()
        val luis = registerUser()
        val id = requestId(request(ana, luis))
        assertEquals(204, call(ana, delete("/v1/friend-requests/$id")).status)
        assertEquals("cancelled", feedRows(luis, "friend_request").single().path("state").asText())
        assertEquals("none", relation(luis, ana))
        assertEquals("error.br_soc_003.not_pending", ruleOf(answer(luis, id, true)))
    }

    @Test
    fun `AC-SOC-003-04 seven days after a decline`() {
        val ana = registerUser()
        val luis = registerUser()
        val id = requestId(request(ana, luis))
        answer(luis, id, false)
        assertEquals("error.br_soc_003.declined_recently", ruleOf(request(ana, luis)))
        TestDatabase.asOwner("update app.friend_request set answered_at = now() - interval '7 days' + interval '1 minute' where id = '$id'")
        assertEquals("error.br_soc_003.declined_recently", ruleOf(request(ana, luis)))
        TestDatabase.asOwner("update app.friend_request set answered_at = now() - interval '7 days' where id = '$id'")
        assertEquals(201, request(ana, luis).status)
    }

    @Test
    fun `AC-SOC-004-01 accept`() {
        val ana = registerUser()
        val luis = registerUser()
        val id = requestId(request(ana, luis))
        assertEquals(204, answer(luis, id, true).status)
        assertEquals("friend", relation(ana, luis))
        assertEquals("friend", relation(luis, ana))
        assertEquals(luis.id.toString(), feedRows(ana, "friendship").single().path("friend_id").asText())
        assertEquals(ana.id.toString(), feedRows(luis, "friendship").single().path("friend_id").asText())
        assertEquals(listOf("friends:Ana Pérez accepted your friend request."), notifications(ana))
        assertEquals("error.br_soc_003.already_friends", ruleOf(request(ana, luis)))
    }

    @Test
    fun `AC-SOC-004-02 decline silently`() {
        val ana = registerUser()
        val luis = registerUser()
        val id = requestId(request(ana, luis))
        // Only the receiver answers.
        assertEquals("error.br_soc_003.not_pending", ruleOf(answer(ana, id, true)))
        assertEquals(204, answer(luis, id, false).status)
        assertEquals("none", relation(ana, luis))
        assertEquals(emptyList(), notifications(ana))
        val seen = feedRows(ana, "friend_request").single()
        assertEquals("closed", seen.path("state").asText())
        assertTrue(seen.path("answered_at").isNull)
        assertEquals("declined", feedRows(luis, "friend_request").single().path("state").asText())
    }

    @Test
    fun `FR-SOC-005 removing a friend ends it for both`() {
        val ana = registerUser()
        val luis = registerUser()
        befriend(ana, luis)
        val friendship = feedRows(luis, "friendship").single().path("id").asText()
        assertEquals(204, call(ana, delete("/v1/friends/${luis.id}")).status)
        assertEquals("none", relation(luis, ana))
        val gone = json(call(luis, get("/v1/changes?since=0&limit=1000"))).path("tombstones").map { it.path("id").asText() }
        assertTrue(friendship in gone)
        assertTrue(feedRows(luis, "friendship").isEmpty())
    }

    @Test
    fun `BR-SOC-005 blocking ends friendship, requests and invitations`() {
        val ana = registerUser()
        val luis = registerUser()
        val marta = registerUser()
        befriend(ana, luis)
        val pending = requestId(request(marta, ana))
        val list = UUID.randomUUID()
        TestDatabase.asOwner("insert into app.shopping_list (id, owner_id, name, currency) values ('$list', '${ana.id}', 'Party', 'COP')")
        TestDatabase.asOwner("insert into app.invitation (id, kind, thing_id, inviter_id, invitee_id) values (gen_random_uuid(), 'list', '$list', '${ana.id}', '${luis.id}')")
        assertEquals(204, call(ana, put("/v1/blocks/${luis.id}")).status)
        assertEquals(204, call(ana, put("/v1/blocks/${marta.id}")).status)
        assertTrue(feedRows(ana, "friendship").isEmpty())
        assertEquals("cancelled", feedRows(marta, "friend_request").single { it.path("id").asText() == pending }.path("state").asText())
        val invited = asUser(ana) { it.sql("select count(*) from app.invitation where thing_id = ? and state = 'pending'").param(list).query(Long::class.java).single() }
        assertEquals(0L, invited)
        assertEquals("error.br_soc_003.unavailable", ruleOf(request(luis, ana)))
        assertEquals("error.br_soc_003.unavailable", ruleOf(request(ana, luis)))
        // Only Ana sees her blocks, naming the blocked user.
        assertEquals(setOf(luis.id.toString(), marta.id.toString()), feedRows(ana, "user_block").map { it.path("other").path("id").asText() }.toSet())
        assertTrue(feedRows(luis, "user_block").isEmpty())
    }

    @Test
    fun `AC-SOC-006-03 unblocking`() {
        val ana = registerUser()
        val luis = registerUser()
        befriend(ana, luis)
        call(ana, put("/v1/blocks/${luis.id}"))
        val block = feedRows(ana, "user_block").single().path("id").asText()
        assertEquals(204, call(ana, delete("/v1/blocks/${luis.id}")).status)
        assertEquals("none", relation(ana, luis))
        assertEquals(201, request(luis, ana).status)
        assertTrue(json(call(ana, get("/v1/changes?since=0&limit=1000"))).path("tombstones").any { it.path("id").asText() == block })
    }

    @Test
    fun `AC-SOC-007-04 reported user not told`() {
        val ana = registerUser()
        val luis = registerUser()
        val before = feed(luis).size
        assertEquals(204, call(ana, post("/v1/reports"), mapOf("userId" to luis.id, "reason" to "harassment", "text" to " Insults ")).status)
        val stored = TestDatabase.queryAsOwner("select reason || '|' || text || '|' || reported_username from app.user_report where reporter_id = '${ana.id}'")
        assertTrue(stored.startsWith("harassment|Insults|"))
        assertEquals(before, feed(luis).size)
        assertEquals(emptyList(), notifications(luis))
        assertEquals("error.br_soc_006.reason", ruleOf(call(ana, post("/v1/reports"), mapOf("userId" to luis.id, "reason" to "rude"))))
        assertEquals("error.br_soc_006.text", ruleOf(call(ana, post("/v1/reports"), mapOf("userId" to luis.id, "reason" to "other", "text" to "a".repeat(501)))))
    }

    @Test
    fun `BR-SOC-007 terms of use accepted with their version`() {
        val ana = registerUser()
        val before = json(call(ana, get("/v1/terms")))
        assertTrue(before.path("mustAccept").asBoolean())
        assertEquals(1, before.path("currentVersion").asInt())
        assertEquals("error.br_soc_007.version", ruleOf(call(ana, post("/v1/terms-acceptance"), mapOf("version" to 2))))
        assertEquals(204, call(ana, post("/v1/terms-acceptance"), mapOf("version" to 1)).status)
        val after = json(call(ana, get("/v1/terms")))
        assertFalse(after.path("mustAccept").asBoolean())
        assertEquals(1, after.path("acceptedVersion").asInt())
    }

    @Test
    fun `BR-SOC-002 a new name reaches the friends' feed`() {
        val ana = registerUser()
        val luis = registerUser()
        befriend(ana, luis)
        asUser(ana) { it.sql("update app.app_user set first_name = 'Anita' where id = ?").param(ana.id).update() }
        assertEquals("Anita", feedRows(luis, "friendship").single().path("other").path("first_name").asText())
    }

    @Test
    fun `BR-SET-007 deleting the profile removes friendships, requests and blocks`() {
        val ana = registerUser()
        val luis = registerUser()
        val marta = registerUser()
        befriend(ana, luis)
        request(ana, marta)
        call(marta, put("/v1/blocks/${ana.id}"))
        call(ana, post("/v1/reports"), mapOf("userId" to marta.id, "reason" to "spam"))
        TestDatabase.asOwner("delete from app.app_user where id = '${ana.id}'")
        assertTrue(feedRows(luis, "friendship").isEmpty())
        assertTrue(feedRows(marta, "friend_request").isEmpty())
        assertTrue(feedRows(marta, "user_block").isEmpty())
        // The report stays for review, without its author.
        assertEquals("1", TestDatabase.queryAsOwner("select count(*) from app.user_report where reported_user_id = '${marta.id}' and reporter_id is null"))
    }
}
