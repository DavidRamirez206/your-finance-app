package com.yourfinanceapp.backend.groups

import com.fasterxml.jackson.databind.JsonNode
import com.yourfinanceapp.backend.common.security.FakeTokenVerifier
import com.yourfinanceapp.backend.support.CommandAnswer
import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestDatabase
import com.yourfinanceapp.backend.support.TestUser
import java.time.Instant
import java.time.LocalDate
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

/** Groups (FR-GRP-001 to FR-GRP-007, DEC-138). */
class GroupsIT : IntegrationTest() {
    private var clock: Instant = Instant.now().minusSeconds(3_600)

    private fun tick(): Instant = clock.plusSeconds(10).also { clock = it }

    /** The day the commands are recorded on: the test clock starts an hour ago, which can be yesterday. */
    private fun recordingDay(): LocalDate = clock.atZone(java.time.ZoneId.of("America/Bogota")).toLocalDate()

    private fun call(user: TestUser, builder: MockHttpServletRequestBuilder, body: Any? = null): MockHttpServletResponse {
        val request = builder.header(FakeTokenVerifier.HEADER, user.firebaseUid)
        if (body != null) request.contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(body))
        return mockMvc.perform(request).andReturn().response
    }

    private fun json(response: MockHttpServletResponse): JsonNode = mapper.readTree(response.contentAsString.ifEmpty { "{}" })

    private fun run(user: TestUser, type: String, payload: Map<String, Any?>): CommandAnswer = command(user, type, payload, recordedAt = tick())

    private fun ok(answer: CommandAnswer): CommandAnswer = answer.also { assertEquals("accepted", it.outcome, it.body.toString()) }

    private fun refused(answer: CommandAnswer): String =
        answer.also { assertEquals("rejected", it.outcome, it.body.toString()) }.body.path("messageKey").asText()

    private fun group(owner: TestUser, name: String = "Home"): UUID = UUID.randomUUID().also { id ->
        ok(run(owner, "CreateGroup", mapOf("id" to id, "name" to name, "color" to "#2e7d32")))
    }

    private fun join(owner: TestUser, group: UUID, vararg members: TestUser) {
        for (member in members) {
            befriend(owner, member)
            val sent = call(owner, post("/v1/invitations"), mapOf("kind" to "group", "thingId" to group, "userIds" to listOf(member.id)))
            assertEquals(201, sent.status, sent.contentAsString)
            val answered = call(member, post("/v1/invitations/${json(sent).path("ids")[0].asText()}/answer"), mapOf("accept" to true))
            assertEquals(204, answered.status, answered.contentAsString)
        }
    }

    private fun account(user: TestUser, name: String, balance: Long = 0, currency: String = "COP"): UUID = UUID.randomUUID().also { id ->
        ok(run(user, "CreateAccount", mapOf("id" to id, "name" to name, "description" to name, "type" to "checking", "currency" to currency, "color" to "#2E7D32", "initialBalanceMinor" to balance)))
    }

    private fun category(user: TestUser): UUID =
        asUser(user) { it.sql("select id from app.category where default_key = 'food_drinks_groceries'").query(UUID::class.java).single() }

    private fun expense(user: TestUser, account: UUID, amount: Long, note: String = "Dinner"): UUID = UUID.randomUUID().also { id ->
        ok(run(user, "RecordTransaction", mapOf("id" to id, "type" to "expense", "amountMinor" to amount, "accountId" to account, "categoryId" to category(user), "paymentMethod" to "cash", "note" to note)))
    }

    private fun feed(user: TestUser): JsonNode = json(call(user, get("/v1/changes?since=0&limit=1000")))

    private fun rows(user: TestUser, table: String): List<JsonNode> =
        feed(user).path("changes").filter { it.path("table").asText() == table }.map { it.path("row") }

    private fun ids(user: TestUser, table: String): Set<String> = rows(user, table).map { it.path("id").asText() }.toSet()

    private fun gone(user: TestUser, table: String): Set<String> =
        feed(user).path("tombstones").filter { it.path("table").asText() == table }.map { it.path("id").asText() }.toSet()

    private fun count(sql: String): Long = TestDatabase.queryAsOwner(sql).toLong()

    private fun notices(user: TestUser, type: String): List<String> =
        TestDatabase.queryAsOwner("select coalesce(string_agg(title || ': ' || body, '|' order by created_at), '') from app.notification where user_id = '${user.id}' and type = '$type'")
            .split('|').filter { it.isNotEmpty() }

    private fun activity(group: UUID): List<String> =
        TestDatabase.queryAsOwner("select coalesce(string_agg(kind, ' ' order by created_at, version), '') from app.grp_activity where group_id = '$group'")
            .split(' ').filter { it.isNotEmpty() }

    @Test
    fun `AC-GRP-001-01 the creator owns the group and is its only member`() {
        val ana = registerUser()
        val home = group(ana)
        val row = rows(ana, "grp").single()
        assertEquals("Home", row.path("name").asText())
        assertEquals("#2E7D32", row.path("color").asText())
        assertEquals("owner", rows(ana, "membership").single { it.path("thing_id").asText() == home.toString() }.path("role").asText())
        assertEquals("error.br_grp_001", refused(run(ana, "CreateGroup", mapOf("id" to UUID.randomUUID(), "name" to "Bad", "color" to "red"))))
    }

    @Test
    fun `AC-GRP-001-02 at most five groups`() {
        val ana = registerUser()
        repeat(5) { group(ana, "G$it") }
        assertEquals("error.br_grp_004", refused(run(ana, "CreateGroup", mapOf("id" to UUID.randomUUID(), "name" to "Sixth", "color" to "#000000"))))
    }

    @Test
    fun `AC-GRP-002-01 an invited friend joins, and the join is in the activity`() {
        val ana = registerUser()
        val luis = registerUser()
        val home = group(ana)
        join(ana, home, luis)
        assertTrue(home.toString() in ids(luis, "grp"))
        assertEquals(listOf("joined"), activity(home))
    }

    @Test
    fun `AC-GRP-002-02 a full group refuses another invitation`() {
        val ana = registerUser()
        val home = group(ana)
        val people = List(9) { registerUser() }
        join(ana, home, *people.toTypedArray())
        val extra = registerUser()
        befriend(ana, extra)
        val refusal = call(ana, post("/v1/invitations"), mapOf("kind" to "group", "thingId" to home, "userIds" to listOf(extra.id)))
        assertEquals("error.br_shr_002.full", json(refusal).path("messageKey").asText())
    }

    @Test
    fun `BR-GRP-001 only the owner renames or deletes the group`() {
        val ana = registerUser()
        val luis = registerUser()
        val home = group(ana)
        join(ana, home, luis)
        assertEquals("error.br_shr_001", refused(run(luis, "UpdateGroup", mapOf("id" to home, "name" to "Mine", "color" to "#000000"))))
        assertEquals("error.br_shr_001", refused(run(luis, "DeleteGroup", mapOf("id" to home))))
        assertEquals("error.br_xct_008", refused(run(registerUser(), "UpdateGroup", mapOf("id" to home, "name" to "x", "color" to "#000000"))))
        ok(run(ana, "UpdateGroup", mapOf("id" to home, "name" to "House", "color" to "#1565c0")))
        assertEquals("House", rows(luis, "grp").single().path("name").asText())
    }

    @Test
    fun `AC-GRP-004-01 members see only the accounts shared with the group`() {
        val ana = registerUser()
        val luis = registerUser()
        val home = group(ana)
        join(ana, home, luis)
        val checking = account(ana, "Joint checking", 1_000_000)
        val savings = account(ana, "Savings", 5_000_000)
        val visible = expense(ana, checking, 10_000, "Groceries")
        val hidden = expense(ana, savings, 20_000)
        ok(run(ana, "ShareAccountWithGroup", mapOf("groupId" to home, "accountId" to checking)))
        assertEquals(setOf(checking.toString()), ids(luis, "account") - ids(luis, "account").filter { id -> rows(luis, "account").any { it.path("id").asText() == id && it.path("user_id").asText() == luis.id.toString() } }.toSet())
        assertTrue(visible.toString() in ids(luis, "transaction"))
        assertFalse(hidden.toString() in ids(luis, "transaction"))
        assertFalse(savings.toString() in ids(luis, "account"))
        // The shared account's own transactions keep their note; the group knows it is shared.
        assertEquals("Groceries", rows(luis, "transaction").single { it.path("id").asText() == visible.toString() }.path("note").asText())
        assertEquals(checking.toString(), rows(luis, "grp_shared_account").single().path("account_id").asText())
        // The feed says why Luis sees them: through a group, never as part of his own ledger.
        assertEquals("group", rows(luis, "account").single { it.path("id").asText() == checking.toString() }.path("access").asText())
        assertEquals("group", rows(luis, "transaction").single { it.path("id").asText() == visible.toString() }.path("access").asText())
        assertTrue(rows(ana, "account").single { it.path("id").asText() == checking.toString() }.path("access").isMissingNode)
        // FR-GRP-007: the activity lists new transactions of shared accounts only.
        expense(ana, checking, 1_000)
        expense(ana, savings, 1_000)
        assertEquals(listOf("joined", "transaction"), activity(home))
    }

    @Test
    fun `AC-GRP-004-02 a shared account is read only for the others`() {
        val ana = registerUser()
        val luis = registerUser()
        val home = group(ana)
        join(ana, home, luis)
        val checking = account(ana, "Joint checking", 1_000_000)
        ok(run(ana, "ShareAccountWithGroup", mapOf("groupId" to home, "accountId" to checking)))
        // Seen, never written: the ledger refuses an account the user cannot use, the account's own data is the owner's.
        assertEquals("rejected", run(luis, "RecordTransaction", mapOf("id" to UUID.randomUUID(), "type" to "expense", "amountMinor" to 100, "accountId" to checking, "categoryId" to category(luis), "paymentMethod" to "cash")).outcome)
        assertEquals("error.br_xct_008.not_found", refused(run(luis, "UpdateAccount", mapOf("id" to checking, "name" to "Mine", "description" to "x", "type" to "checking", "currency" to "COP", "color" to "#2E7D32", "initialBalanceMinor" to 1_000_000))))
        assertEquals("error.br_xct_008.not_found", refused(run(luis, "DeleteAccount", mapOf("id" to checking))))
        assertEquals(1_000_000, TestDatabase.queryAsOwner("select balance_minor from app.account where id = '$checking'").toLong())
        // Someone else's account, or one not in the group, cannot be shared.
        assertEquals("error.br_xct_008.not_found", refused(run(luis, "ShareAccountWithGroup", mapOf("groupId" to home, "accountId" to checking))))
        assertEquals("error.br_xct_008", refused(run(registerUser(), "ShareAccountWithGroup", mapOf("groupId" to home, "accountId" to checking))))
    }

    @Test
    fun `AC-GRP-004-03 stopping sharing hides the account`() {
        val ana = registerUser()
        val luis = registerUser()
        val home = group(ana)
        join(ana, home, luis)
        val checking = account(ana, "Joint checking", 1_000_000)
        val paid = expense(ana, checking, 1_000)
        ok(run(ana, "ShareAccountWithGroup", mapOf("groupId" to home, "accountId" to checking)))
        ok(run(ana, "StopSharingAccount", mapOf("groupId" to home, "accountId" to checking)))
        ok(run(ana, "StopSharingAccount", mapOf("groupId" to home, "accountId" to checking)))
        assertTrue(checking.toString() in gone(luis, "account"))
        assertTrue(paid.toString() in gone(luis, "transaction"))
        assertTrue(rows(luis, "grp_shared_account").isEmpty())
        assertFalse(checking.toString() in gone(ana, "account"))
    }

    @Test
    fun `BR-ACC-018 a joint account is not shared with a group`() {
        val ana = registerUser()
        val luis = registerUser()
        val home = group(ana)
        val house = account(ana, "House")
        befriend(ana, luis)
        val sent = call(ana, post("/v1/invitations"), mapOf("kind" to "account", "thingId" to house, "userIds" to listOf(luis.id)))
        assertEquals(201, sent.status)
        assertEquals(204, call(luis, post("/v1/invitations/${json(sent).path("ids")[0].asText()}/answer"), mapOf("accept" to true)).status)
        assertEquals("error.br_acc_018", refused(run(ana, "ShareAccountWithGroup", mapOf("groupId" to home, "accountId" to house))))
    }

    @Test
    fun `AC-ACC-016-03 an account shared with a group does not become joint`() {
        val ana = registerUser()
        val luis = registerUser()
        val home = group(ana)
        val wallet = account(ana, "Wallet")
        ok(run(ana, "ShareAccountWithGroup", mapOf("groupId" to home, "accountId" to wallet)))
        befriend(ana, luis)
        val refusal = call(ana, post("/v1/invitations"), mapOf("kind" to "account", "thingId" to wallet, "userIds" to listOf(luis.id)))
        assertEquals("error.br_acc_018.shared_with_group", json(refusal).path("messageKey").asText())
    }

    @Test
    fun `AC-GRP-003-01 leaving hides the member's shared accounts and what the group showed them`() {
        val ana = registerUser()
        val luis = registerUser()
        val home = group(ana)
        join(ana, home, luis)
        val wallet = account(luis, "Luis wallet", 1_000_000)
        val checking = account(ana, "Joint checking", 1_000_000)
        ok(run(luis, "ShareAccountWithGroup", mapOf("groupId" to home, "accountId" to wallet)))
        ok(run(ana, "ShareAccountWithGroup", mapOf("groupId" to home, "accountId" to checking)))
        assertTrue(wallet.toString() in ids(ana, "account"))
        assertEquals(204, call(luis, delete("/v1/memberships/group/$home")).status)
        assertTrue(wallet.toString() in gone(ana, "account"))
        assertTrue(checking.toString() in gone(luis, "account"))
        assertFalse(wallet.toString() in gone(luis, "account"))
        assertEquals(listOf("joined", "left"), activity(home))
    }

    @Test
    fun `AC-GRP-003-02 the owner leaves and the earliest member owns the group`() {
        val ana = registerUser()
        val luis = registerUser()
        val marta = registerUser()
        val home = group(ana)
        join(ana, home, luis, marta)
        assertEquals(204, call(ana, delete("/v1/memberships/group/$home")).status)
        assertEquals(luis.id.toString(), TestDatabase.queryAsOwner("select owner_id from app.grp where id = '$home'"))
    }

    private fun split(payer: TestUser, group: UUID, expense: UUID, mode: String, shares: List<Map<String, Any?>>, id: UUID = UUID.randomUUID()) =
        run(payer, "ProposeSplit", mapOf("id" to id, "groupId" to group, "transactionId" to expense, "mode" to mode, "shares" to shares))

    private fun shareOf(user: TestUser, split: UUID): UUID =
        UUID.fromString(TestDatabase.queryAsOwner("select id from app.split_share where split_id = '$split' and user_id = '${user.id}'"))

    private fun accept(user: TestUser, group: UUID, split: UUID, account: UUID, due: LocalDate = LocalDate.now().plusDays(30)) =
        run(user, "AnswerSplitShare", mapOf("groupId" to group, "shareId" to shareOf(user, split), "accept" to true, "accountId" to account, "dueDate" to due, "debtId" to UUID.randomUUID(), "payerDebtId" to UUID.randomUUID()))

    private fun debts(user: TestUser): List<String> = asUser(user) { db ->
        db.sql("select d.kind || ' ' || d.principal_minor || ' ' || c.first_name || ' ' || coalesce(c.linked_user_id::text, '-') from app.debt d join app.counterparty c on c.id = d.counterparty_id order by d.principal_minor, d.kind")
            .query(String::class.java).list()
    }

    /** Ana pays a dinner from her checking; Luis and Marta are in "Home". */
    private fun dinner(amount: Long = 15_000_000): Triple<List<TestUser>, UUID, UUID> {
        val ana = registerUser()
        val luis = registerUser()
        val marta = registerUser()
        val home = group(ana)
        join(ana, home, luis, marta)
        val checking = account(ana, "Checking", 50_000_000)
        return Triple(listOf(ana, luis, marta), home, expense(ana, checking, amount))
    }

    @Test
    fun `AC-GRP-006-01 equal split, and accepted shares become debts`() {
        val (people, home, paid) = dinner()
        val (ana, luis, marta) = people
        val id = UUID.randomUUID()
        ok(split(ana, home, paid, "equal", listOf(mapOf("userId" to ana.id), mapOf("userId" to luis.id), mapOf("userId" to marta.id)), id))
        assertEquals(1, notices(luis, "sharing").count { "Split expense" in it })
        val bank = account(luis, "Bank")
        val cash = account(marta, "Cash")
        ok(accept(luis, home, id, bank))
        ok(accept(marta, home, id, cash))
        assertEquals(listOf("lent 5000000 ${"Ana"} ${luis.id}", "lent 5000000 Ana ${marta.id}").size, debts(ana).size)
        assertTrue(debts(ana).all { it.startsWith("lent 5000000 ") })
        assertEquals(setOf(luis.id.toString(), marta.id.toString()), debts(ana).map { it.substringAfterLast(' ') }.toSet())
        assertEquals("borrowed 5000000", debts(luis).single().split(' ').take(2).joinToString(" "))
        assertEquals(ana.id.toString(), debts(luis).single().substringAfterLast(' '))
        // No money moved when the debts were created.
        assertEquals(35_000_000, TestDatabase.queryAsOwner("select balance_minor from app.account where user_id = '${ana.id}'").toLong())
        assertEquals(0, TestDatabase.queryAsOwner("select balance_minor from app.account where id = '$bank'").toLong())
        assertEquals(2, notices(ana, "sharing").count { "accepted" in it })
        assertEquals(listOf("joined", "joined", "split_proposed", "split_answered", "split_answered"), activity(home))
    }

    @Test
    fun `BR-GRP-006 a database from before the parts of a shared expense takes data sql with its debts in it`() {
        val (people, home, paid) = dinner()
        val (ana, luis, marta) = people
        val id = UUID.randomUUID()
        ok(split(ana, home, paid, "equal", listOf(mapOf("userId" to ana.id), mapOf("userId" to luis.id), mapOf("userId" to marta.id)), id))
        ok(accept(luis, home, id, account(luis, "Bank")))
        fun parts() = TestDatabase.queryAsOwner("select string_agg(kind || ' ' || shared_minor || ' ' || (shared_transaction_id is not null) || ' ' || (shared_at is not null), ', ' order by kind) from app.debt where user_id in ('${ana.id}', '${luis.id}')")
        val before = parts()
        TestDatabase.asOwner("alter table app.debt drop constraint debt_shared, drop constraint debt_shared_transaction_fk, drop constraint debt_shared_category_fk")
        TestDatabase.asOwner("update app.debt set shared_minor = null, shared_transaction_id = null, shared_at = null, shared_category_id = null")
        TestDatabase.asOwner("drop index app.debt_shared_transaction_idx")
        // The rates of then too (DEC-275): their change writes the table again, and each row counts as new for its checks.
        TestDatabase.asOwner("create domain app.interest_rate as numeric(5,2) check (value between 0 and 100)")
        TestDatabase.asOwner("alter table app.debt alter column monthly_rate type app.interest_rate")
        TestDatabase.reapply()
        assertEquals("borrowed 5000000 false true, lent 5000000 true false", before)
        assertEquals(before, parts())
    }

    @Test
    fun `AC-GRP-006-08 AC-GRP-006-09 AC-GRP-006-10 an expense is split with friends outside any group`() {
        val ana = registerUser()
        val luis = registerUser()
        val marta = registerUser()
        val pedro = registerUser()
        befriend(ana, luis)
        befriend(ana, marta)
        val checking = account(ana, "Checking", 50_000_000)
        val paid = expense(ana, checking, 10_000_000)
        fun friendSplit(who: List<TestUser>, id: UUID = UUID.randomUUID()) =
            run(ana, "ProposeSplit", mapOf("id" to id, "transactionId" to paid, "mode" to "equal", "shares" to (listOf(ana) + who).map { mapOf("userId" to it.id) }))
        // AC-GRP-006-09: only friends.
        assertEquals("error.br_shr_003.not_friend", refused(friendSplit(listOf(luis, pedro))))
        val id = UUID.randomUUID()
        ok(friendSplit(listOf(luis, marta), id))
        assertEquals("3333334", TestDatabase.queryAsOwner("select amount_minor from app.split_share where split_id = '$id' and user_id = '${ana.id}'"))
        assertEquals("3333333", TestDatabase.queryAsOwner("select amount_minor from app.split_share where split_id = '$id' and user_id = '${luis.id}'"))
        assertEquals(1, notices(luis, "sharing").count { it.startsWith("Split expense") && " in " !in it.substringBefore(":") })
        // The friend reads the split, with its currency, and their share.
        assertEquals("COP", rows(luis, "split").single { it.path("id").asText() == id.toString() }.path("currency").asText().trim())
        // Its notification opens the split.
        assertEquals("split:$id", TestDatabase.queryAsOwner("select target_type || ':' || target_id from app.notification where user_id = '${luis.id}' and type = 'sharing' order by created_at desc limit 1"))
        // AC-GRP-006-10: accepting creates both debts and moves no money.
        val cash = account(luis, "Cash", 8_000_000)
        val share = shareOf(luis, id)
        ok(run(luis, "AnswerSplitShare", mapOf("shareId" to share, "accept" to true, "accountId" to cash, "dueDate" to LocalDate.now().plusDays(30), "debtId" to UUID.randomUUID(), "payerDebtId" to UUID.randomUUID())))
        assertEquals("borrowed 3333333", debts(luis).single().split(' ').take(2).joinToString(" "))
        assertTrue(debts(ana).single().startsWith("lent 3333333 "))
        assertEquals(8_000_000, TestDatabase.queryAsOwner("select balance_minor from app.account where id = '$cash'").toLong())
        assertEquals(1, notices(ana, "sharing").count { "accepted" in it })
    }

    @Test
    fun `DEC-209 more than nine friends in a split without a group is refused`() {
        val ana = registerUser()
        val friends = (1..10).map { registerUser().also { f -> befriend(ana, f) } }
        val paid = expense(ana, account(ana, "Checking", 50_000_000), 10_000_000)
        assertEquals("error.br_grp_003.too_many", refused(run(ana, "ProposeSplit", mapOf("id" to UUID.randomUUID(), "transactionId" to paid, "mode" to "equal", "shares" to friends.map { mapOf("userId" to it.id) }))))
    }

    @Test
    fun `AC-GRP-006-02 rounding gives the cent to the payer`() {
        val (people, home, paid) = dinner(10_000_000)
        val (ana, luis, marta) = people
        val id = UUID.randomUUID()
        ok(split(ana, home, paid, "equal", listOf(mapOf("userId" to luis.id), mapOf("userId" to ana.id), mapOf("userId" to marta.id)), id))
        assertEquals("3333334 accepted", TestDatabase.queryAsOwner("select amount_minor || ' ' || state from app.split_share where split_id = '$id' and user_id = '${ana.id}'"))
        assertEquals("3333333", TestDatabase.queryAsOwner("select amount_minor from app.split_share where split_id = '$id' and user_id = '${luis.id}'"))
    }

    @Test
    fun `AC-GRP-006-03 shares must add up`() {
        val (people, home, paid) = dinner(10_000_000)
        val (ana, luis) = people
        assertEquals("error.br_grp_003", refused(split(ana, home, paid, "amounts", listOf(mapOf("userId" to ana.id, "amountMinor" to 6_000_000), mapOf("userId" to luis.id, "amountMinor" to 5_000_000)))))
        assertEquals("error.br_grp_003.not_member", refused(split(ana, home, paid, "equal", listOf(mapOf("userId" to registerUser().id)))))
        assertEquals("error.br_grp_003.mode", refused(split(ana, home, paid, "thirds", listOf(mapOf("userId" to luis.id)))))
        ok(split(ana, home, paid, "percentages", listOf(mapOf("userId" to ana.id, "percent" to "40"), mapOf("userId" to luis.id, "percent" to "60"))))
        assertEquals("error.br_grp_003.already_split", refused(split(ana, home, paid, "equal", listOf(mapOf("userId" to luis.id)))))
        assertEquals("error.br_xct_008.not_found", refused(split(luis, home, paid, "equal", listOf(mapOf("userId" to ana.id)))))
    }

    @Test
    fun `AC-GRP-006-04 a declined share creates no debt`() {
        val (people, home, paid) = dinner()
        val (ana, luis, marta) = people
        val id = UUID.randomUUID()
        ok(split(ana, home, paid, "equal", listOf(mapOf("userId" to ana.id), mapOf("userId" to luis.id), mapOf("userId" to marta.id)), id))
        ok(run(marta, "AnswerSplitShare", mapOf("groupId" to home, "shareId" to shareOf(marta, id), "accept" to false)))
        assertEquals(emptyList(), debts(marta))
        assertEquals(emptyList(), debts(ana))
        assertEquals(1, notices(ana, "sharing").count { "declined" in it })
        assertEquals("error.br_grp_003", refused(run(marta, "AnswerSplitShare", mapOf("groupId" to home, "shareId" to shareOf(marta, id), "accept" to false))))
    }

    @Test
    fun `AC-GRP-006-05 accepting asks for an account and a due date, and the counterparties are linked`() {
        val (people, home, paid) = dinner()
        val (ana, luis) = people
        val id = UUID.randomUUID()
        ok(split(ana, home, paid, "amounts", listOf(mapOf("userId" to ana.id, "amountMinor" to 10_000_000), mapOf("userId" to luis.id, "amountMinor" to 5_000_000)), id))
        val bank = account(luis, "Bank")
        val due = LocalDate.now().plusDays(15)
        assertEquals("error.br_dbt_005", refused(accept(luis, home, id, bank, recordingDay().minusDays(1))))
        assertEquals("error.br_xct_008.not_found", refused(accept(luis, home, id, account(ana, "Not his"))))
        // Luis already had Ana as a counterparty linked to her: it is used again.
        val existing = UUID.randomUUID()
        asUser(luis) { it.sql("insert into app.counterparty (id, user_id, first_name, last_name, linked_user_id) values (?, ?, 'Ana', 'P', ?)").params(existing, luis.id, ana.id).update() }
        ok(accept(luis, home, id, bank, due))
        assertEquals(existing.toString(), TestDatabase.queryAsOwner("select counterparty_id from app.debt where user_id = '${luis.id}'"))
        assertEquals("$due $due", TestDatabase.queryAsOwner("select string_agg(due_date::text, ' ') from app.debt where split_share_id in (select id from app.split_share where split_id = '$id')"))
        assertEquals(bank.toString(), TestDatabase.queryAsOwner("select account_id from app.debt where user_id = '${luis.id}'"))
        assertEquals(1, count("select count(*) from app.counterparty where user_id = '${ana.id}' and linked_user_id = '${luis.id}'"))
        assertTrue(rows(luis, "debt").isNotEmpty())
    }

    @Test
    fun `AC-GRP-006-06 the expense's currency is added to the member who accepts`() {
        val ana = registerUser("EUR")
        val luis = registerUser("COP")
        val home = group(ana)
        join(ana, home, luis)
        val checking = account(ana, "Checking", 100_000, "EUR")
        val paid = expense(ana, checking, 10_000)
        val id = UUID.randomUUID()
        ok(split(ana, home, paid, "equal", listOf(mapOf("userId" to ana.id), mapOf("userId" to luis.id)), id))
        assertEquals(0, count("select count(*) from app.user_currency where user_id = '${luis.id}' and code = 'EUR'"))
        ok(accept(luis, home, id, account(luis, "Bank")))
        assertEquals(1, count("select count(*) from app.user_currency where user_id = '${luis.id}' and code = 'EUR'"))
        assertEquals("EUR", TestDatabase.queryAsOwner("select currency from app.debt where user_id = '${luis.id}'").trim())
    }

    @Test
    fun `AC-GRP-006-07 the payer cancels a split only while nobody accepted`() {
        val (people, home, paid) = dinner()
        val (ana, luis, marta) = people
        val id = UUID.randomUUID()
        ok(split(ana, home, paid, "equal", listOf(mapOf("userId" to ana.id), mapOf("userId" to luis.id), mapOf("userId" to marta.id)), id))
        assertEquals("error.br_xct_008.not_found", refused(run(luis, "CancelSplit", mapOf("id" to id, "groupId" to home))))
        ok(run(ana, "CancelSplit", mapOf("id" to id, "groupId" to home)))
        assertEquals(0, count("select count(*) from app.split where id = '$id'"))
        assertTrue(id.toString() in gone(luis, "split"))
        assertEquals(1, notices(marta, "sharing").count { "cancelled" in it })
        assertFalse("split_proposed" in activity(home))
        // Proposed again and accepted by one: it stays.
        val again = UUID.randomUUID()
        ok(split(ana, home, paid, "equal", listOf(mapOf("userId" to ana.id), mapOf("userId" to luis.id)), again))
        ok(accept(luis, home, again, account(luis, "Bank")))
        assertEquals("error.br_grp_003", refused(run(ana, "CancelSplit", mapOf("id" to again, "groupId" to home))))
    }

    @Test
    fun `AC-GRP-003-03 debts of accepted splits remain when the member leaves`() {
        val (people, home, paid) = dinner()
        val (ana, luis, marta) = people
        val id = UUID.randomUUID()
        ok(split(ana, home, paid, "equal", listOf(mapOf("userId" to ana.id), mapOf("userId" to luis.id), mapOf("userId" to marta.id)), id))
        ok(accept(luis, home, id, account(luis, "Bank")))
        assertEquals(204, call(luis, delete("/v1/memberships/group/$home")).status)
        assertEquals(1, debts(luis).size)
        assertEquals(1, debts(ana).size)
        // Marta leaves with her share pending: it is cancelled (DEC-139).
        assertEquals(204, call(marta, delete("/v1/memberships/group/$home")).status)
        assertEquals("cancelled", TestDatabase.queryAsOwner("select state from app.split_share where id = '${shareOf(marta, id)}'"))
    }

    @Test
    fun `AC-GRP-003-06 the expenses a member attached stay in the group and its budgets after they leave`() {
        val (people, home, _) = dinner()
        val (ana, luis, marta) = people
        ok(budget(ana, home, 5_000))
        val groceries = expense(marta, account(marta, "Cash", 1_000_000), 10_000)
        ok(run(marta, "AttachExpenseToGroup", mapOf("transactionId" to groceries, "groupId" to home)))
        assertEquals(1, notices(luis, "budgets").size)
        assertEquals(204, call(marta, delete("/v1/memberships/group/$home")).status)
        assertEquals(home.toString(), TestDatabase.queryAsOwner("select group_id from app.transaction where id = '$groceries'"))
        assertTrue(groceries.toString() in ids(luis, "transaction"))
        assertFalse(groceries.toString() in gone(luis, "transaction"))
        assertFalse(groceries.toString() in gone(marta, "transaction"))
        // Gone from the group, Marta attaches nothing more to it.
        val later = expense(marta, account(marta, "Wallet", 1_000_000), 10_000)
        assertEquals("error.br_xct_008", refused(run(marta, "AttachExpenseToGroup", mapOf("transactionId" to later, "groupId" to home))))
    }

    @Test
    fun `AC-GRP-003-07 pending shares of someone who leaves or is removed are cancelled and the payer is told`() {
        val (people, home, paid) = dinner()
        val (ana, luis, marta) = people
        val id = UUID.randomUUID()
        ok(split(ana, home, paid, "equal", listOf(mapOf("userId" to ana.id), mapOf("userId" to luis.id), mapOf("userId" to marta.id)), id))
        assertEquals(204, call(marta, delete("/v1/memberships/group/$home")).status)
        assertEquals("cancelled", TestDatabase.queryAsOwner("select state from app.split_share where id = '${shareOf(marta, id)}'"))
        assertEquals(1, notices(ana, "sharing").count { "cancelled" in it })
        // Removed by the owner: the same.
        assertEquals(204, call(ana, delete("/v1/memberships/group/$home/members/${luis.id}")).status)
        assertEquals("cancelled", TestDatabase.queryAsOwner("select state from app.split_share where id = '${shareOf(luis, id)}'"))
        assertEquals(2, notices(ana, "sharing").count { "cancelled" in it })
        assertEquals(0, count("select count(*) from app.debt where split_share_id is not null and user_id = '${ana.id}'"))
        // A cancelled share is no longer answered.
        assertEquals("rejected", run(luis, "AnswerSplitShare", mapOf("groupId" to home, "shareId" to shareOf(luis, id), "accept" to false)).outcome)
    }

    @Test
    fun `AC-SHR-006-06 a split debt stays when the other person deletes the profile`() {
        val (people, home, paid) = dinner(4_000_000)
        val (ana, luis) = people
        val id = UUID.randomUUID()
        ok(split(ana, home, paid, "amounts", listOf(mapOf("userId" to ana.id, "amountMinor" to 2_000_000), mapOf("userId" to luis.id, "amountMinor" to 2_000_000)), id))
        ok(accept(luis, home, id, account(luis, "Bank")))
        val request = post("/v1/account-deletion").header(FakeTokenVerifier.HEADER, ana.firebaseUid)
            .header(FakeTokenVerifier.SIGNED_IN_AT_HEADER, Instant.now().minusSeconds(60).toString())
            .contentType(MediaType.APPLICATION_JSON).content("""{"scope":"profile"}""")
        assertEquals(204, mockMvc.perform(request).andReturn().response.status)
        assertEquals(listOf("borrowed 2000000 Ana -"), debts(luis).map { it.split(' ').let { parts -> "${parts[0]} ${parts[1]} ${parts[2].take(3)} ${parts.last()}" } })
    }

    @Test
    fun `AC-GRP-002-04 only friends are invited`() {
        val ana = registerUser()
        val marta = registerUser()
        val home = group(ana)
        val refusal = call(ana, post("/v1/invitations"), mapOf("kind" to "group", "thingId" to home, "userIds" to listOf(marta.id)))
        assertEquals("error.br_shr_003.not_friend", json(refusal).path("messageKey").asText())
    }

    @Test
    fun `FR-GRP-007 a repayment of a split debt is in the activity`() {
        val (people, home, paid) = dinner()
        val (ana, luis) = people
        val id = UUID.randomUUID()
        ok(split(ana, home, paid, "equal", listOf(mapOf("userId" to ana.id), mapOf("userId" to luis.id)), id))
        val bank = account(luis, "Bank", 10_000_000)
        ok(accept(luis, home, id, bank))
        val debt = UUID.fromString(TestDatabase.queryAsOwner("select id from app.debt where user_id = '${luis.id}'"))
        ok(run(luis, "AddDebtRecord", mapOf("id" to UUID.randomUUID(), "debtId" to debt, "transactionId" to UUID.randomUUID(), "action" to "repay", "accountId" to bank, "amountMinor" to 1_000_000)))
        assertEquals("repayment", activity(home).last())
    }

    @Test
    fun `AC-GRP-006-11 the repayment of a share waits for the payer`() {
        val (people, home, paid) = dinner()
        val (ana, luis) = people
        val id = UUID.randomUUID()
        ok(split(ana, home, paid, "equal", listOf(mapOf("userId" to ana.id), mapOf("userId" to luis.id)), id))
        val bank = account(luis, "Bank", 10_000_000)
        ok(accept(luis, home, id, bank))
        val debt = UUID.fromString(TestDatabase.queryAsOwner("select id from app.debt where user_id = '${luis.id}'"))
        assertEquals("accepted ${ana.id} ${luis.id}", TestDatabase.queryAsOwner("select state || ' ' || lender_id || ' ' || borrower_id from app.debt_link where borrower_debt_id = '$debt'"))
        ok(run(luis, "AddDebtRecord", mapOf("id" to UUID.randomUUID(), "debtId" to debt, "transactionId" to UUID.randomUUID(), "action" to "repay", "accountId" to bank, "amountMinor" to 1_000_000)))
        assertEquals("repayment pending 1000000", TestDatabase.queryAsOwner("select e.kind || ' ' || e.state || ' ' || e.amount_minor from app.debt_link_event e join app.debt_link l on l.id = e.link_id where l.lender_id = '${ana.id}'"))
    }

    private fun budget(user: TestUser, group: UUID, amount: Long, id: UUID = UUID.randomUUID(), exceeded: Boolean = true) =
        run(user, "SaveGroupBudget", mapOf("id" to id, "groupId" to group, "name" to "Groceries", "period" to "monthly", "amountMinor" to amount, "currency" to "COP", "exceededAlert" to exceeded))

    @Test
    fun `AC-GRP-005-01 attached expenses count and every member is told when the budget is exceeded`() {
        val ana = registerUser()
        val luis = registerUser()
        val home = group(ana)
        join(ana, home, luis)
        ok(budget(ana, home, 50_000_000))
        val anaPaid = expense(ana, account(ana, "Checking", 90_000_000), 30_000_000, "Market")
        val luisPaid = expense(luis, account(luis, "Bank", 90_000_000), 20_000_000)
        ok(run(ana, "AttachExpenseToGroup", mapOf("transactionId" to anaPaid, "groupId" to home)))
        ok(run(luis, "AttachExpenseToGroup", mapOf("transactionId" to luisPaid, "groupId" to home)))
        // 500,000.00 of 500,000.00: not exceeded yet.
        assertEquals(emptyList(), notices(ana, "budgets"))
        val more = expense(luis, account(luis, "Cash", 1_000), 100)
        ok(run(luis, "AttachExpenseToGroup", mapOf("transactionId" to more, "groupId" to home)))
        assertEquals(1, notices(ana, "budgets").size)
        assertEquals(1, notices(luis, "budgets").size)
        assertTrue(notices(ana, "budgets").single().contains("Groceries"))
        assertEquals("budget_exceeded", activity(home).last())
        // Once per crossing.
        val again = expense(ana, account(ana, "Wallet", 1_000), 100)
        ok(run(ana, "AttachExpenseToGroup", mapOf("transactionId" to again, "groupId" to home)))
        assertEquals(1, notices(ana, "budgets").size)
        // Members see the attached expense with amount, category and author, without its note.
        val seen = rows(luis, "transaction").single { it.path("id").asText() == anaPaid.toString() }
        assertTrue(seen.path("note").isNull)
        assertEquals(home.toString(), seen.path("group_id").asText())
        assertEquals("food_drinks_groceries", seen.path("category").path("default_key").asText())
    }

    @Test
    fun `AC-GRP-005-02 expenses not attached do not count and are not seen`() {
        val ana = registerUser()
        val luis = registerUser()
        val home = group(ana)
        join(ana, home, luis)
        ok(budget(ana, home, 100))
        val private = expense(ana, account(ana, "Checking", 1_000_000), 50_000)
        assertFalse(private.toString() in ids(luis, "transaction"))
        assertEquals(emptyList(), notices(ana, "budgets"))
        // Attached and detached again: the others no longer see it.
        ok(run(ana, "AttachExpenseToGroup", mapOf("transactionId" to private, "groupId" to home)))
        assertTrue(private.toString() in ids(luis, "transaction"))
        ok(run(ana, "AttachExpenseToGroup", mapOf("transactionId" to private, "groupId" to null)))
        assertTrue(private.toString() in gone(luis, "transaction"))
    }

    @Test
    fun `DEC-138 only one's own expenses are attached, to a group of one's own`() {
        val ana = registerUser()
        val luis = registerUser()
        val home = group(ana)
        val paid = expense(luis, account(luis, "Bank", 1_000), 100)
        assertEquals("error.br_xct_008.not_found", refused(run(ana, "AttachExpenseToGroup", mapOf("transactionId" to paid, "groupId" to home))))
        assertEquals("error.br_xct_008", refused(run(luis, "AttachExpenseToGroup", mapOf("transactionId" to paid, "groupId" to home))))
        val wallet = account(ana, "Wallet", 1_000)
        val moved = UUID.randomUUID()
        ok(run(ana, "RecordTransaction", mapOf("id" to moved, "type" to "transfer", "amountMinor" to 100, "sourceAccountId" to wallet, "destinationAccountId" to account(ana, "Other"), "paymentMethod" to "bank_transfer")))
        assertEquals("error.br_grp_002.not_expense", refused(run(ana, "AttachExpenseToGroup", mapOf("transactionId" to moved, "groupId" to home))))
    }

    @Test
    fun `DEC-138 a group budget keeps its creator's month start day and time zone`() {
        val ana = registerUser()
        val home = group(ana)
        asUser(ana) { it.sql("update app.app_user set month_start_day = 15, time_zone = 'Europe/Madrid' where id = ?").param(ana.id).update() }
        val id = UUID.randomUUID()
        ok(budget(ana, home, 1_000, id))
        assertEquals("15 Europe/Madrid", TestDatabase.queryAsOwner("select month_start_day || ' ' || time_zone from app.grp_budget where id = '$id'"))
        assertEquals("error.br_bud_001.currency", refused(run(ana, "SaveGroupBudget", mapOf("id" to UUID.randomUUID(), "groupId" to home, "name" to "x", "period" to "monthly", "amountMinor" to 1, "currency" to "XYZ"))))
        assertEquals("error.br_bud_001.period", refused(run(ana, "SaveGroupBudget", mapOf("id" to UUID.randomUUID(), "groupId" to home, "name" to "x", "period" to "daily", "amountMinor" to 1, "currency" to "COP"))))
        ok(run(ana, "SaveGroupBudget", mapOf("id" to id, "groupId" to home, "name" to "Food", "period" to "one_time", "startDate" to "2026-01-01", "endDate" to "2026-01-31", "amountMinor" to 5, "currency" to "COP")))
        assertEquals("Food one_time", TestDatabase.queryAsOwner("select name || ' ' || period from app.grp_budget where id = '$id'"))
        ok(run(ana, "DeleteGroupBudget", mapOf("id" to id, "groupId" to home)))
        assertEquals(0, count("select count(*) from app.grp_budget where id = '$id'"))
    }

    @Test
    fun `AC-GRP-007-01 the activity shows only what is shared`() {
        val ana = registerUser()
        val luis = registerUser()
        val home = group(ana)
        join(ana, home, luis)
        val checking = account(ana, "Joint checking", 1_000_000)
        val savings = account(ana, "Savings", 1_000_000)
        ok(run(ana, "ShareAccountWithGroup", mapOf("groupId" to home, "accountId" to checking)))
        val shared = expense(ana, checking, 1_000)
        expense(ana, savings, 1_000)
        val seen = rows(luis, "grp_activity").filter { it.path("kind").asText() == "transaction" }
        assertEquals(listOf(shared.toString()), seen.map { it.path("target_id").asText() })
    }

    @Test
    fun `FR-GRP-003 the owner deletes the group, members are told and debts remain`() {
        val (people, home, paid) = dinner()
        val (ana, luis) = people
        val id = UUID.randomUUID()
        ok(split(ana, home, paid, "equal", listOf(mapOf("userId" to ana.id), mapOf("userId" to luis.id)), id))
        ok(accept(luis, home, id, account(luis, "Bank")))
        val wallet = account(luis, "Wallet")
        ok(run(luis, "ShareAccountWithGroup", mapOf("groupId" to home, "accountId" to wallet)))
        ok(run(ana, "DeleteGroup", mapOf("id" to home)))
        assertTrue(home.toString() in gone(luis, "grp"))
        assertTrue(wallet.toString() in gone(ana, "account"))
        assertEquals(1, debts(luis).size)
        assertTrue(notices(luis, "sharing").any { "deleted" in it })
    }
    @Test
    fun `AC-GRP-005-03 only the owner creates, changes and deletes the group's budgets, and every member sees them`() {
        val ana = registerUser()
        val luis = registerUser()
        val home = group(ana)
        val other = group(ana, "Trip")
        join(ana, home, luis)
        val id = UUID.randomUUID()
        fun save(user: TestUser, groupId: UUID, vararg changes: Pair<String, Any?>) =
            run(user, "SaveGroupBudget", mapOf("id" to id, "groupId" to groupId, "name" to " Food ", "period" to "weekly", "amountMinor" to 500, "currency" to "cop") + changes)
        assertEquals("error.br_shr_001", refused(save(luis, home)))
        ok(save(ana, home, "description" to " Weekly market "))
        assertEquals("Food|Weekly market", TestDatabase.queryAsOwner("select name || '|' || description from app.grp_budget where id = '$id'"))
        assertTrue(id.toString() in ids(luis, "grp_budget"))
        assertEquals("error.br_shr_001", refused(save(luis, home, "name" to "Mine")))
        assertEquals("error.br_shr_001", refused(run(luis, "DeleteGroupBudget", mapOf("id" to id, "groupId" to home))))
        ok(save(ana, home, "description" to "  ", "tendencyAlert" to true))
        assertEquals("true", TestDatabase.queryAsOwner("select (description is null and tendency_alert)::text from app.grp_budget where id = '$id'"))
        ok(save(ana, home, "description" to "Shared", "period" to "one_time", "startDate" to "2026-01-01", "endDate" to "2026-01-31"))
        assertEquals("Shared 2026-01-01", TestDatabase.queryAsOwner("select description || ' ' || start_date from app.grp_budget where id = '$id'"))
        assertEquals("error.br_xct_008.not_found", refused(save(ana, other)))
        assertEquals("error.br_bud_001.currency", refused(save(ana, home, "currency" to null)))
        assertEquals("error.br_xct_008", refused(save(registerUser(), home)))
        assertEquals(400, run(ana, "SaveGroupBudget", mapOf("id" to id, "groupId" to home, "amountMinor" to "much")).status)
        // The database refuses a member's write too.
        val direct = runCatching { asUser(luis) { it.sql("update app.grp_budget set name = 'Mine' where id = ?").param(id).update() } }.getOrDefault(0)
        assertEquals(0, direct)
        ok(run(ana, "DeleteGroupBudget", mapOf("id" to id, "groupId" to home)))
        assertEquals(0, count("select count(*) from app.grp_budget where id = '$id'"))
    }

    @Test
    fun `BR-BUD-007 a group budget at risk tells every member once`() {
        val ana = registerUser()
        val luis = registerUser()
        val home = group(ana)
        join(ana, home, luis)
        val today = LocalDate.now()
        ok(run(ana, "SaveGroupBudget", mapOf("id" to UUID.randomUUID(), "groupId" to home, "name" to "Trip", "period" to "one_time", "startDate" to today.minusDays(10), "endDate" to today.plusDays(10), "amountMinor" to 1_000_000, "currency" to "COP", "tendencyAlert" to true)))
        val paid = expense(ana, account(ana, "Checking", 5_000_000), 600_000)
        ok(run(ana, "AttachExpenseToGroup", mapOf("transactionId" to paid, "groupId" to home)))
        assertEquals(1, notices(luis, "budgets").count { "at risk" in it })
        assertEquals("budget_at_risk", activity(home).last())
    }

    @Test
    fun `BR-BUD-005 an expense without a rate to the budget's currency does not count, and an unknown time zone reads as UTC`() {
        val ana = registerUser()
        val home = group(ana)
        asUser(ana) { it.sql("insert into app.user_currency (user_id, code) values (?, 'EUR')").param(ana.id).update() }
        asUser(ana) { it.sql("update app.app_user set time_zone = 'Nowhere/City' where id = ?").param(ana.id).update() }
        ok(run(ana, "SaveGroupBudget", mapOf("id" to UUID.randomUUID(), "groupId" to home, "name" to "Euros", "period" to "monthly", "amountMinor" to 1, "currency" to "EUR", "exceededAlert" to true)))
        TestDatabase.asOwner("delete from app.exchange_rate where rate_date >= current_date - 1")
        val paid = expense(ana, account(ana, "Checking", 5_000_000), 600_000)
        ok(run(ana, "AttachExpenseToGroup", mapOf("transactionId" to paid, "groupId" to home)))
        assertEquals(emptyList(), notices(ana, "budgets"))
    }

    @Test
    fun `BR-GRP-003 a split needs an expense, and equal is the default mode`() {
        val (people, home, paid) = dinner(1_000)
        val (ana, luis) = people
        val wallet = account(ana, "Wallet", 1_000)
        val moved = UUID.randomUUID()
        ok(run(ana, "RecordTransaction", mapOf("id" to moved, "type" to "transfer", "amountMinor" to 100, "sourceAccountId" to wallet, "destinationAccountId" to account(ana, "Other"), "paymentMethod" to "bank_transfer")))
        val shares = listOf(mapOf("userId" to ana.id), mapOf("userId" to luis.id))
        assertEquals("error.br_grp_003.not_expense", refused(run(ana, "ProposeSplit", mapOf("id" to UUID.randomUUID(), "groupId" to home, "transactionId" to moved, "shares" to shares))))
        val id = UUID.randomUUID()
        ok(run(ana, "ProposeSplit", mapOf("id" to id, "groupId" to home, "transactionId" to paid, "shares" to shares)))
        assertEquals("equal", TestDatabase.queryAsOwner("select mode from app.split where id = '$id'"))
        assertEquals(400, run(ana, "ProposeSplit", mapOf("id" to id, "groupId" to home, "transactionId" to paid, "shares" to "everyone")).status)
    }

    @Test
    fun `DEC-138 accepting needs the account, both debt ids and an expense that still exists`() {
        val (people, home, paid) = dinner(1_000)
        val (ana, luis) = people
        val id = UUID.randomUUID()
        ok(split(ana, home, paid, "equal", listOf(mapOf("userId" to ana.id), mapOf("userId" to luis.id)), id))
        val bank = account(luis, "Bank")
        val due = LocalDate.now().plusDays(5)
        fun answer(vararg fields: Pair<String, Any?>) = run(luis, "AnswerSplitShare", mapOf("groupId" to home, "shareId" to shareOf(luis, id), "accept" to true) + fields)
        assertEquals("error.br_dbt_009.account required", refused(answer("dueDate" to due)))
        assertEquals("error.br_xct_008.debt_id", refused(answer("accountId" to bank, "dueDate" to due)))
        assertEquals("error.br_xct_008.debt_id", refused(answer("accountId" to bank, "dueDate" to due, "debtId" to UUID.randomUUID())))
        assertEquals("error.br_xct_008.not_found", refused(run(luis, "AnswerSplitShare", mapOf("groupId" to home, "shareId" to UUID.randomUUID(), "accept" to false))))
        ok(run(ana, "DeleteTransaction", mapOf("id" to paid)))
        assertEquals("error.br_grp_003.expense_deleted", refused(accept(luis, home, id, bank)))
    }

    @Test
    fun `DEC-138 a share is not accepted when the payer no longer has the expense's account`() {
        val marta = registerUser()
        val ana = registerUser()
        val luis = registerUser()
        val home = group(ana)
        join(ana, home, luis)
        // Ana paid from Marta's joint account, and the split was proposed before that was refused (DEC-251).
        val house = account(marta, "House", 1_000_000)
        befriend(marta, ana)
        val sent = call(marta, post("/v1/invitations"), mapOf("kind" to "account", "thingId" to house, "userIds" to listOf(ana.id)))
        assertEquals(204, call(ana, post("/v1/invitations/${json(sent).path("ids")[0].asText()}/answer"), mapOf("accept" to true)).status)
        val paid = UUID.randomUUID()
        val body = mapOf(
            "commandId" to UUID.randomUUID(), "type" to "RecordTransaction", "recordedAt" to tick().toString(), "recordedZone" to "America/Bogota",
            "payload" to mapOf("id" to paid, "type" to "expense", "amountMinor" to 1_000, "accountId" to house, "categoryId" to category(ana), "paymentMethod" to "cash"),
        )
        assertEquals(200, call(ana, post("/v1/joint-accounts/$house/transactions"), body).status)
        val id = UUID.randomUUID()
        assertEquals("error.br_grp_003.joint_account", refused(split(ana, home, paid, "equal", listOf(mapOf("userId" to ana.id), mapOf("userId" to luis.id)), id)))
        TestDatabase.asOwner(
            """
            insert into app.split (id, user_id, group_id, transaction_id, mode) values ('$id', '${ana.id}', '$home', '$paid', 'equal');
            insert into app.split_share (id, split_id, user_id, amount_minor, state, decided_at) values
              (gen_random_uuid(), '$id', '${ana.id}', 500, 'accepted', now()), (gen_random_uuid(), '$id', '${luis.id}', 500, 'pending', null);
            """,
        )
        assertEquals("error.br_grp_003.payer_account", refused(accept(luis, home, id, account(luis, "Bank"))))
        // A joint account's expense attached to a group: its other member, who is not in the group, does not learn of the group.
        ok(run(ana, "AttachExpenseToGroup", mapOf("transactionId" to paid, "groupId" to home)))
        assertTrue(rows(marta, "transaction").single { it.path("id").asText() == paid.toString() }.path("group_id").isNull)
        assertEquals(204, call(ana, delete("/v1/memberships/account/$house")).status)
        assertEquals("error.br_grp_003.payer_account", refused(accept(luis, home, id, account(luis, "Checking"))))
    }
}
