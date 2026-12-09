package com.yourfinanceapp.backend.sharing

import com.fasterxml.jackson.databind.JsonNode
import com.yourfinanceapp.backend.common.security.FakeTokenVerifier
import com.yourfinanceapp.backend.support.FakePushSender
import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestDatabase
import com.yourfinanceapp.backend.support.TestUser
import java.time.Instant
import java.util.UUID
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put

/** Sharing (FR-SHR-001 to FR-SHR-003, FR-SHR-006, ADR-0030): invitations, members, leaving and deletions. */
class SharingIT : IntegrationTest() {
    @Autowired private lateinit var push: FakePushSender

    @BeforeTest
    fun clean() = push.reset()

    private fun call(user: TestUser, builder: MockHttpServletRequestBuilder, body: Any? = null): MockHttpServletResponse {
        val request = builder.header(FakeTokenVerifier.HEADER, user.firebaseUid)
        if (body != null) request.contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(body))
        return mockMvc.perform(request).andReturn().response
    }

    private fun json(response: MockHttpServletResponse): JsonNode = mapper.readTree(response.contentAsString.ifEmpty { "{}" })

    private fun messageKey(response: MockHttpServletResponse) = json(response).path("messageKey").asText()

    private fun list(owner: TestUser, name: String): UUID = UUID.randomUUID().also { id ->
        asUser(owner) { it.sql("insert into app.shopping_list (id, owner_id, name, currency) values (?, ?, ?, 'COP')").params(id, owner.id, name).update() }
    }

    private fun group(owner: TestUser, name: String): UUID = UUID.randomUUID().also { id ->
        asUser(owner) { it.sql("insert into app.grp (id, owner_id, name, color) values (?, ?, ?, '#2E7D32')").params(id, owner.id, name).update() }
    }

    private fun item(user: TestUser, list: UUID, name: String) {
        userTransaction.run(user.id, shared = listOf(list)) {
            it.sql("insert into app.shopping_item (id, list_id, name, price_minor, created_by) values (?, ?, ?, 1000, ?)").params(UUID.randomUUID(), list, name, user.id).update()
        }
    }

    /** A member placed directly, as the migration or an earlier acceptance leaves it. */
    private fun member(kind: String, thing: UUID, user: TestUser, joinedAt: String = "now()") =
        TestDatabase.asOwner("insert into app.membership (kind, thing_id, user_id, joined_at) values ('$kind', '$thing', '${user.id}', $joinedAt)")

    private fun friends(a: TestUser, b: TestUser) {
        val (low, high) = listOf(a.id.toString(), b.id.toString()).sorted()
        TestDatabase.asOwner("insert into app.friendship (id, user_low, user_high) values (gen_random_uuid(), '$low', '$high')")
    }

    private fun invite(owner: TestUser, kind: String, thing: UUID, vararg users: TestUser) =
        call(owner, post("/v1/invitations"), mapOf("kind" to kind, "thingId" to thing, "userIds" to users.map { it.id }))

    private fun invitationIds(response: MockHttpServletResponse): List<String> = json(response).path("ids").map { it.asText() }

    private fun answer(user: TestUser, invitation: String, accept: Boolean) =
        call(user, post("/v1/invitations/$invitation/answer"), mapOf("accept" to accept))

    private fun feedRows(user: TestUser, table: String): List<JsonNode> =
        json(call(user, get("/v1/changes?since=0&limit=1000"))).path("changes")
            .filter { it.path("table").asText() == table }.map { it.path("row") }

    private fun tombstones(user: TestUser, table: String): List<String> =
        json(call(user, get("/v1/changes?since=0&limit=1000"))).path("tombstones")
            .filter { it.path("table").asText() == table }.map { it.path("id").asText() }

    private fun count(sql: String): Long = TestDatabase.queryAsOwner(sql).toLong()

    private fun text(sql: String): String? = TestDatabase.queryAsOwner("select coalesce(($sql)::text, '-')").takeUnless { it == "-" }

    private fun deleteAccount(user: TestUser, scope: String) {
        val request = post("/v1/account-deletion").header(FakeTokenVerifier.HEADER, user.firebaseUid)
            .header(FakeTokenVerifier.SIGNED_IN_AT_HEADER, Instant.now().minusSeconds(60).toString())
            .contentType(MediaType.APPLICATION_JSON).content("""{"scope":"$scope"}""")
        assertEquals(204, mockMvc.perform(request).andReturn().response.status)
    }

    @Test
    fun `DEC-120 one source of members after the migration`() {
        // data.sql ran twice: the old tables are gone and nothing in the schema reads them.
        assertNull(text("to_regclass('app.list_member')"))
        assertNull(text("to_regclass('app.grp_member')"))
        assertEquals(0L, count("select count(*) from pg_views where schemaname = 'app' and definition ~ '\\m(list_member|grp_member)\\M'"))
        assertEquals(0L, count("select count(*) from pg_proc p join pg_namespace n on n.oid = p.pronamespace where n.nspname = 'app' and p.prosrc ~ '\\m(list_member|grp_member)\\M'"))
        assertEquals(0L, count("select count(*) from pg_policies where schemaname = 'app' and (qual ~ '\\m(list_member|grp_member)\\M' or with_check ~ '\\m(list_member|grp_member)\\M')"))
    }

    @Test
    fun `AC-SHR-001-01 only friends are invited`() {
        val ana = registerUser()
        val luis = registerUser()
        val marta = registerUser()
        befriend(ana, luis)
        val party = list(ana, "Party")
        // All or nothing: Marta is not a friend, so Luis is not invited either.
        assertEquals("error.br_shr_003.not_friend", messageKey(invite(ana, "list", party, luis, marta)))
        assertEquals(0L, count("select count(*) from app.invitation where thing_id = '$party'"))
        val sent = invite(ana, "list", party, luis)
        assertEquals(201, sent.status, sent.contentAsString)
        assertEquals(1, invitationIds(sent).size)
    }

    @Test
    fun `AC-SHR-001-02 ten people at most`() {
        val owner = registerUser()
        val home = group(owner, "Home")
        repeat(7) { member("group", home, registerUser()) }
        repeat(2) {
            val friend = registerUser()
            friends(owner, friend)
            assertEquals(201, invite(owner, "group", home, friend).status)
        }
        val another = registerUser()
        friends(owner, another)
        assertEquals("error.br_shr_002.full", messageKey(invite(owner, "group", home, another)))
    }

    @Test
    fun `AC-SHR-001-03 cancel a pending invitation`() {
        val ana = registerUser()
        val luis = registerUser()
        befriend(ana, luis)
        val party = list(ana, "Party")
        val id = invitationIds(invite(ana, "list", party, luis)).single()
        assertEquals(204, call(ana, delete("/v1/invitations/$id")).status)
        assertEquals("cancelled", feedRows(luis, "invitation").single { it.path("id").asText() == id }.path("state").asText())
        assertEquals("error.br_shr_001.not_pending", messageKey(answer(luis, id, accept = true)))
        assertEquals(0L, count("select count(*) from app.membership where thing_id = '$party' and user_id = '${luis.id}'"))
    }

    @Test
    fun `AC-SHR-001-04 blocked users are not invited`() {
        val ana = registerUser()
        val luis = registerUser()
        befriend(ana, luis)
        assertEquals(204, call(luis, put("/v1/blocks/${ana.id}")).status)
        assertEquals("error.br_shr_003.unavailable", messageKey(invite(ana, "list", list(ana, "Party"), luis)))
    }

    @Test
    fun `BR-SHR-001 only the owner invites and nobody twice`() {
        val ana = registerUser()
        val luis = registerUser()
        val marta = registerUser()
        befriend(ana, luis)
        befriend(luis, marta)
        val party = list(ana, "Party")
        member("list", party, luis)
        assertEquals("error.br_shr_001.not_owner", messageKey(invite(luis, "list", party, marta)))
        assertEquals("error.br_shr_001.already_member", messageKey(invite(ana, "list", party, luis)))
        // A thing the user cannot see does not exist for them.
        assertEquals(404, invite(marta, "list", party, luis).status)
        assertEquals("error.br_shr_001.kind", messageKey(invite(ana, "goal", party, luis)))
    }

    @Test
    fun `AC-SHR-002-01 accept`() {
        val ana = registerUser()
        val luis = registerUser()
        befriend(ana, luis)
        val party = list(ana, "Party")
        item(ana, party, "Rice")
        val id = invitationIds(invite(ana, "list", party, luis)).single()
        // Before answering, Luis sees the invitation with the list's name and Ana's public fields, not the list.
        val pending = feedRows(luis, "invitation").single()
        assertEquals("Party", pending.path("thing_name").asText())
        assertEquals(ana.id.toString(), pending.path("other").path("id").asText())
        assertTrue(feedRows(luis, "shopping_list").none { it.path("id").asText() == party.toString() })
        assertEquals(204, answer(luis, id, accept = true).status)
        assertEquals(listOf("Party"), feedRows(luis, "shopping_list").map { it.path("name").asText() })
        assertEquals(listOf("Rice"), feedRows(luis, "shopping_item").map { it.path("name").asText() })
        assertEquals(setOf(ana.id.toString(), luis.id.toString()), feedRows(luis, "membership").map { it.path("member").path("id").asText() }.toSet())
        val notified = asUser(ana) { it.sql("select body from app.notification where user_id = ? and type = 'sharing'").param(ana.id).query(String::class.java).list() }
        assertEquals(1, notified.size)
        assertTrue(notified.single().endsWith("joined Party."), notified.single())
    }

    @Test
    fun `AC-SHR-002-02 decline`() {
        val ana = registerUser()
        val luis = registerUser()
        befriend(ana, luis)
        val party = list(ana, "Party")
        val id = invitationIds(invite(ana, "list", party, luis)).single()
        assertEquals(204, answer(luis, id, accept = false).status)
        assertTrue(feedRows(luis, "shopping_list").isEmpty())
        assertEquals("error.br_shr_001.not_pending", messageKey(answer(luis, id, accept = true)))
    }

    @Test
    fun `AC-SHR-002-03 the inviter sees it closed`() {
        val ana = registerUser()
        val luis = registerUser()
        val marta = registerUser()
        befriend(ana, luis)
        val party = list(ana, "Party")
        member("list", party, marta)
        val id = invitationIds(invite(ana, "list", party, luis)).single()
        assertEquals(204, answer(luis, id, accept = false).status)
        for (viewer in listOf(ana, marta)) {
            val row = feedRows(viewer, "invitation").single { it.path("id").asText() == id }
            assertEquals("closed", row.path("state").asText())
            assertTrue(row.path("answered_at").isNull)
        }
        assertEquals("declined", feedRows(luis, "invitation").single { it.path("id").asText() == id }.path("state").asText())
    }

    @Test
    fun `AC-SHR-002-04 seven days after a decline`() {
        val ana = registerUser()
        val luis = registerUser()
        befriend(ana, luis)
        val party = list(ana, "Party")
        val id = invitationIds(invite(ana, "list", party, luis)).single()
        assertEquals(204, answer(luis, id, accept = false).status)
        TestDatabase.asOwner("set session_replication_role = replica; update app.invitation set answered_at = now() - interval '7 days' + interval '1 minute' where id = '$id'")
        assertEquals("error.br_shr_008.declined_recently", messageKey(invite(ana, "list", party, luis)))
        // The database refuses it too, whoever writes.
        assertTrue(runCatching {
            asUser(ana) { it.sql("insert into app.invitation (id, kind, thing_id, inviter_id, invitee_id) values (gen_random_uuid(), 'list', ?, ?, ?)").params(party, ana.id, luis.id).update() }
        }.isFailure)
        // Another list is not held back.
        assertEquals(201, invite(ana, "list", list(ana, "Trip"), luis).status)
        TestDatabase.asOwner("set session_replication_role = replica; update app.invitation set answered_at = now() - interval '7 days' where id = '$id'")
        assertEquals(201, invite(ana, "list", party, luis).status)
    }

    @Test
    fun `AC-SHR-002-05 invitation no longer available`() {
        val ana = registerUser()
        val luis = registerUser()
        befriend(ana, luis)
        val party = list(ana, "Party")
        val id = invitationIds(invite(ana, "list", party, luis)).single()
        assertEquals(204, call(ana, delete("/v1/memberships/list/$party")).status)
        for (accept in listOf(true, false)) {
            val answered = answer(luis, id, accept)
            assertEquals(404, answered.status)
            assertEquals("error.br_shr_001.not_found", messageKey(answered))
        }
        assertEquals(listOf(id), tombstones(luis, "invitation"))
    }

    @Test
    fun `BR-SHR-001 only the invitee answers`() {
        val ana = registerUser()
        val luis = registerUser()
        befriend(ana, luis)
        val id = invitationIds(invite(ana, "list", list(ana, "Party"), luis)).single()
        assertEquals(404, answer(ana, id, accept = true).status)
        assertEquals(404, answer(registerUser(), id, accept = true).status)
    }

    @Test
    fun `ADR-0029 the invitee is notified and their devices download`() {
        val ana = registerUser()
        val luis = registerUser()
        befriend(ana, luis)
        val token = "token-" + UUID.randomUUID()
        assertEquals(204, call(luis, post("/v1/devices"), mapOf("id" to UUID.randomUUID(), "pushToken" to token, "timeZone" to "America/Bogota")).status)
        push.reset()
        invite(ana, "list", list(ana, "Party"), luis)
        assertEquals(1, push.noticesTo(token))
        assertEquals(1, push.receivedBy(token).size)
    }

    @Test
    fun `BR-GRP-004 five groups at most`() {
        val luis = registerUser()
        repeat(5) { member("group", group(registerUser(), "G$it"), luis) }
        val ana = registerUser()
        befriend(ana, luis)
        val id = invitationIds(invite(ana, "group", group(ana, "Sixth"), luis)).single()
        assertEquals("error.br_grp_004.too_many_groups", messageKey(answer(luis, id, accept = true)))
    }

    @Test
    fun `AC-SHR-003-01 ownership passes on`() {
        val ana = registerUser()
        val luis = registerUser()
        val marta = registerUser()
        val home = group(ana, "Home")
        member("group", home, luis, "'2026-03-01'")
        member("group", home, marta, "'2026-03-05'")
        assertEquals(204, call(ana, delete("/v1/memberships/group/$home")).status)
        assertEquals(luis.id.toString(), text("select owner_id::text from app.grp where id = '$home'"))
        assertEquals("owner", text("select role from app.membership where thing_id = '$home' and user_id = '${luis.id}'"))
        assertEquals(2L, count("select count(*) from app.membership where thing_id = '$home'"))
        assertEquals(listOf(home.toString()), tombstones(ana, "grp"))
    }

    @Test
    fun `AC-SHR-003-02 nobody left`() {
        val ana = registerUser()
        val party = list(ana, "Party")
        assertEquals(204, call(ana, delete("/v1/memberships/list/$party")).status)
        assertEquals(0L, count("select count(*) from app.shopping_list where id = '$party'"))
        assertEquals(0L, count("select count(*) from app.membership where thing_id = '$party'"))
    }

    @Test
    fun `FR-SHR-003 the owner removes a member, whose items stay`() {
        val ana = registerUser()
        val luis = registerUser()
        val party = list(ana, "Party")
        member("list", party, luis)
        item(luis, party, "Beans")
        assertEquals("error.br_shr_001.not_owner", messageKey(call(luis, delete("/v1/memberships/list/$party/members/${ana.id}"))))
        assertEquals(204, call(ana, delete("/v1/memberships/list/$party/members/${luis.id}")).status)
        assertEquals(listOf(party.toString()), tombstones(luis, "shopping_list"))
        assertTrue(feedRows(luis, "shopping_list").isEmpty())
        assertEquals(1L, count("select count(*) from app.shopping_item where list_id = '$party'"))
    }

    @Test
    fun `ADR-0030 a removed member does not come back through an old acceptance`() {
        val ana = registerUser()
        val luis = registerUser()
        befriend(ana, luis)
        val party = list(ana, "Party")
        val id = invitationIds(invite(ana, "list", party, luis)).single()
        assertEquals(204, answer(luis, id, accept = true).status)
        assertEquals(204, call(ana, delete("/v1/memberships/list/$party/members/${luis.id}")).status)
        val back = runCatching {
            asUser(luis) { it.sql("insert into app.membership (kind, thing_id, user_id) values ('list', ?, ?)").params(party, luis.id).update() }
        }
        assertTrue(back.isFailure)
    }

    @Test
    fun `AC-SHR-006-01 owned list passes on`() {
        val ana = registerUser()
        val luis = registerUser()
        val marta = registerUser()
        val party = list(ana, "Party")
        member("list", party, luis, "now() - interval '2 days'")
        member("list", party, marta)
        item(ana, party, "Rice")
        item(luis, party, "Beans")
        deleteAccount(ana, "data")
        assertEquals(luis.id.toString(), text("select owner_id::text from app.shopping_list where id = '$party'"))
        assertEquals(2L, count("select count(*) from app.shopping_item where list_id = '$party'"))
        assertEquals(listOf("Party"), feedRows(marta, "shopping_list").map { it.path("name").asText() })
    }

    @Test
    fun `AC-SHR-006-02 owned list without members`() {
        val ana = registerUser()
        val solo = list(ana, "Solo")
        deleteAccount(ana, "profile")
        assertEquals(0L, count("select count(*) from app.shopping_list where id = '$solo'"))
    }

    @Test
    fun `AC-SHR-006-03 group passes on with its budgets`() {
        val ana = registerUser()
        val luis = registerUser()
        val home = group(ana, "Home")
        member("group", home, luis)
        TestDatabase.asOwner(
            "insert into app.grp_budget (id, group_id, created_by, name, period, amount_minor, currency) values (gen_random_uuid(), '$home', '${ana.id}', 'Food', 'monthly', 100000, 'COP')",
        )
        TestDatabase.asOwner("insert into app.grp_activity (group_id, actor_id, kind) values ('$home', '${ana.id}', 'budget_created')")
        deleteAccount(ana, "profile")
        assertEquals(luis.id.toString(), text("select owner_id::text from app.grp where id = '$home'"))
        assertEquals(1L, count("select count(*) from app.grp_budget where group_id = '$home'"))
        assertEquals(1L, count("select count(*) from app.grp_activity where group_id = '$home'"))
    }

    @Test
    fun `AC-SHR-006-04 member leaves, contributions stay`() {
        val luis = registerUser()
        val ana = registerUser()
        val market = list(luis, "Market")
        member("list", market, ana)
        item(ana, market, "Milk")
        item(ana, market, "Eggs")
        deleteAccount(ana, "data")
        assertEquals(0L, count("select count(*) from app.membership where thing_id = '$market' and user_id = '${ana.id}'"))
        assertEquals(2L, count("select count(*) from app.shopping_item where list_id = '$market' and created_by = '${ana.id}'"))
    }

    @Test
    fun `AC-SHR-006-05 accounts shared with groups`() {
        val luis = registerUser()
        val ana = registerUser()
        val home = group(luis, "Home")
        member("group", home, ana)
        val wallet = UUID.randomUUID()
        val created = command(
            ana, "CreateAccount",
            mapOf("id" to wallet, "name" to "Wallet", "description" to "Wallet", "type" to "cash", "currency" to "COP", "color" to "#2E7D32", "initialBalanceMinor" to 0),
        )
        assertEquals("accepted", created.outcome, created.body.toString())
        TestDatabase.asOwner("insert into app.grp_shared_account (group_id, user_id, account_id) values ('$home', '${ana.id}', '$wallet')")
        deleteAccount(ana, "data")
        assertEquals(0L, count("select count(*) from app.grp_shared_account where group_id = '$home'"))
    }

    @Test
    fun `AC-SHR-006-08 pending invitations`() {
        val ana = registerUser()
        val luis = registerUser()
        val marta = registerUser()
        befriend(ana, luis)
        befriend(marta, ana)
        val party = list(ana, "Party")
        // Party has a member, so it is handed over and keeps the invitation, now cancelled.
        member("list", party, registerUser())
        val sent = invitationIds(invite(ana, "list", party, luis)).single()
        val received = invitationIds(invite(marta, "list", list(marta, "Trip"), ana)).single()
        // Without members, "Solo" goes with its pending invitation (DEC-129).
        val alone = invitationIds(invite(ana, "list", list(ana, "Solo"), luis)).single()
        deleteAccount(ana, "data")
        assertEquals(0L, count("select count(*) from app.invitation where id = '$alone'"))
        assertEquals(404, answer(luis, alone, accept = true).status)
        assertEquals("cancelled", text("select state from app.invitation where id = '$sent'"))
        assertEquals("cancelled", text("select state from app.invitation where id = '$received'"))
    }

    @Test
    fun `AC-SHR-006-10 all or nothing`() {
        val ana = registerUser()
        val luis = registerUser()
        val party = list(ana, "Party")
        member("list", party, luis)
        item(ana, party, "Rice")
        // The deletion fails at its last step, after the hand-over and the deletes.
        TestDatabase.asOwner(
            """
            create function app.test_fail_deletion() returns trigger language plpgsql as ${'$'}${'$'}
            begin raise exception 'failure halfway'; end ${'$'}${'$'};
            create trigger test_fail_deletion before update on app.app_user for each row
              when (new.id = '${ana.id}') execute function app.test_fail_deletion();
            """,
        )
        try {
            val request = post("/v1/account-deletion").header(FakeTokenVerifier.HEADER, ana.firebaseUid)
                .header(FakeTokenVerifier.SIGNED_IN_AT_HEADER, Instant.now().minusSeconds(60).toString())
                .contentType(MediaType.APPLICATION_JSON).content("""{"scope":"data"}""")
            assertEquals(500, mockMvc.perform(request).andReturn().response.status)
        } finally {
            TestDatabase.asOwner("drop trigger test_fail_deletion on app.app_user; drop function app.test_fail_deletion()")
        }
        assertEquals(ana.id.toString(), text("select owner_id::text from app.shopping_list where id = '$party'"))
        assertEquals(2L, count("select count(*) from app.membership where thing_id = '$party'"))
        assertEquals(1L, count("select count(*) from app.shopping_item where list_id = '$party'"))
    }

    @Test
    fun `AC-SHR-006-09 friends stay when only the data goes`() {
        val ana = registerUser()
        val luis = registerUser()
        befriend(ana, luis)
        deleteAccount(ana, "data")
        assertEquals(1, feedRows(luis, "friendship").size)
    }

    @Test
    fun `ADR-0030 an invitee who is not a member yet reads nothing of the thing`() {
        val ana = registerUser()
        val luis = registerUser()
        befriend(ana, luis)
        val party = list(ana, "Party")
        invite(ana, "list", party, luis)
        val seen = asUser(luis) { it.sql("select count(*) from app.shopping_list where id = ?").param(party).query(Long::class.java).single() }
        assertEquals(0L, seen)
        // Joining without an accepted invitation is refused by row level security.
        val joined = runCatching {
            asUser(luis) { it.sql("insert into app.membership (kind, thing_id, user_id) values ('list', ?, ?)").params(party, luis.id).update() }
        }
        assertTrue(joined.isFailure)
        assertNull(text("select role from app.membership where thing_id = '$party' and user_id = '${luis.id}'"))
    }
}
