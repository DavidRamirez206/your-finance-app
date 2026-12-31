package com.yourfinanceapp.backend.joint

import com.fasterxml.jackson.databind.JsonNode
import com.yourfinanceapp.backend.common.security.FakeTokenVerifier
import com.yourfinanceapp.backend.support.CommandAnswer
import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestDatabase
import com.yourfinanceapp.backend.support.TestUser
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put

/** Joint accounts (FR-ACC-016 to FR-ACC-021, ADR-0027) and their activity (FR-SHR-007). */
class JointAccountsIT : IntegrationTest() {
    private var clock: Instant = Instant.now().minusSeconds(3_600)

    @org.springframework.beans.factory.annotation.Autowired lateinit var push: com.yourfinanceapp.backend.support.FakePushSender

    private fun tick(): Instant = clock.plusSeconds(10).also { clock = it }

    private fun call(user: TestUser, builder: MockHttpServletRequestBuilder, body: Any? = null): MockHttpServletResponse {
        val request = builder.header(FakeTokenVerifier.HEADER, user.firebaseUid)
        if (body != null) request.contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(body))
        return mockMvc.perform(request).andReturn().response
    }

    private fun json(response: MockHttpServletResponse): JsonNode = mapper.readTree(response.contentAsString.ifEmpty { "{}" })

    private fun ok(answer: CommandAnswer): CommandAnswer = answer.also { assertEquals("accepted", it.outcome, it.body.toString()) }

    private fun rule(answer: CommandAnswer): String? = answer.also { assertEquals("rejected", it.outcome, it.body.toString()) }.ruleId

    private fun account(user: TestUser, name: String, balance: Long = 0, type: String = "checking", vararg extra: Pair<String, Any?>): UUID = UUID.randomUUID().also { id ->
        ok(
            command(
                user, "CreateAccount",
                mapOf("id" to id, "name" to name, "description" to name, "type" to type, "currency" to "COP", "color" to "#2E7D32", "initialBalanceMinor" to balance) + extra,
                recordedAt = tick(),
            ),
        )
    }

    private fun invite(owner: TestUser, account: UUID, vararg users: TestUser) =
        call(owner, post("/v1/invitations"), mapOf("kind" to "account", "thingId" to account, "userIds" to users.map { it.id }))

    /** Each member joins the way the app does: friendship, invitation, acceptance. */
    private fun share(owner: TestUser, account: UUID, vararg members: TestUser) {
        for (member in members) {
            befriend(owner, member)
            val sent = invite(owner, account, member)
            assertEquals(201, sent.status, sent.contentAsString)
            val answered = call(member, post("/v1/invitations/${json(sent).path("ids")[0].asText()}/answer"), mapOf("accept" to true))
            assertEquals(204, answered.status, answered.contentAsString)
        }
    }

    private fun online(user: TestUser, account: UUID, type: String, payload: Map<String, Any?>, commandId: UUID = UUID.randomUUID(), at: Instant = tick()): CommandAnswer {
        val body = mapOf("commandId" to commandId, "type" to type, "recordedAt" to at.toString(), "recordedZone" to "America/Bogota", "payload" to payload)
        val response = call(user, post("/v1/joint-accounts/$account/transactions"), body)
        return CommandAnswer(response.status, json(response))
    }

    private fun category(user: TestUser, key: String = "food_drinks_groceries"): UUID =
        asUser(user) { it.sql("select id from app.category where default_key = ?").param(key).query(UUID::class.java).single() }

    private fun expense(user: TestUser, account: UUID, amount: Long, id: UUID = UUID.randomUUID(), vararg extra: Pair<String, Any?>) = mapOf(
        "id" to id, "type" to "expense", "amountMinor" to amount, "accountId" to account, "categoryId" to category(user), "paymentMethod" to "cash",
    ) + extra

    private fun transfer(from: UUID, to: UUID, amount: Long, id: UUID = UUID.randomUUID()) = mapOf(
        "id" to id, "type" to "transfer", "amountMinor" to amount, "sourceAccountId" to from, "destinationAccountId" to to, "paymentMethod" to "bank_transfer",
    )

    private fun balance(user: TestUser, account: UUID): Long =
        asUser(user) { it.sql("select balance_minor from app.account where id = ?").param(account).query(Long::class.java).single() }

    private fun feed(user: TestUser): JsonNode = json(call(user, get("/v1/changes?since=0&limit=1000")))

    private fun rows(user: TestUser, table: String): List<JsonNode> =
        feed(user).path("changes").filter { it.path("table").asText() == table }.map { it.path("row") }

    private fun gone(user: TestUser, table: String): List<String> =
        feed(user).path("tombstones").filter { it.path("table").asText() == table }.map { it.path("id").asText() }

    private fun notices(user: TestUser, type: String = "joint_account_activity"): List<String> =
        TestDatabase.queryAsOwner("select coalesce(string_agg(body, '|' order by created_at), '') from app.notification where user_id = '${user.id}' and type = '$type'")
            .split('|').filter { it.isNotEmpty() }

    /** The entries of the account's activity, as `event amount author`. */
    private fun activity(account: UUID): List<String> =
        TestDatabase.queryAsOwner(
            """
            select coalesce(string_agg(m.event || ' ' || coalesce(m.amount_minor::text, '-') || ' ' || coalesce(m.author_name, '-'), '|' order by m.received_at, m.version), '')
            from app.chat_message m join app.conversation c on c.id = m.conversation_id where c.thing_id = '$account'
            """,
        ).split('|').filter { it.isNotEmpty() }

    private fun count(sql: String): Long = TestDatabase.queryAsOwner(sql).toLong()

    /** Ana owns "House" with [balance]; Luis is a member. */
    private fun house(balance: Long = 0): Triple<TestUser, TestUser, UUID> {
        val ana = registerUser()
        val luis = registerUser()
        val house = account(ana, "House", balance)
        share(ana, house, luis)
        return Triple(ana, luis, house)
    }

    @Test
    fun `AC-ACC-016-01 an existing account is shared with its whole history`() {
        val ana = registerUser()
        val luis = registerUser()
        val house = account(ana, "House", 10_000_000, "savings")
        repeat(12) { ok(command(ana, "RecordTransaction", expense(ana, house, 10_000, UUID.randomUUID(), "paymentMethod" to "bank_transfer"), recordedAt = tick())) }
        share(ana, house, luis)
        val seen = rows(luis, "account").single { it.path("id").asText() == house.toString() }
        assertEquals(9_880_000, seen.path("balance_minor").asLong())
        assertEquals(12, rows(luis, "transaction").count { it.path("account_id").asText() == house.toString() })
        assertEquals(12, rows(luis, "account_entry").count { it.path("account_id").asText() == house.toString() })
        assertEquals(listOf("joined - Ana Pérez"), activity(house))
    }

    @Test
    fun `AC-ACC-016-02 a credit card is not shared`() {
        val ana = registerUser()
        val luis = registerUser()
        befriend(ana, luis)
        val visa = account(ana, "Visa", 0, "credit_card", "creditLimitMinor" to 1_000_000, "interestRate" to "24.00", "rateType" to "namv")
        assertEquals("BR-ACC-018", json(invite(ana, visa, luis)).path("ruleId").asText())
        assertEquals(0, count("select count(*) from app.membership where thing_id = '$visa'"))
    }

    @Test
    fun `AC-ACC-016-04 an investment can be joint, a mortgage cannot`() {
        val ana = registerUser()
        val luis = registerUser()
        befriend(ana, luis)
        val fund = account(ana, "Fund", 0, "investment")
        val flat = account(ana, "Flat", -50_000_000, "mortgage", "interestRate" to "12.00", "rateType" to "ea", "termMonths" to 120)
        assertEquals(201, invite(ana, fund, luis).status)
        assertEquals("error.br_acc_018.debt_account", json(invite(ana, flat, luis)).path("messageKey").asText())
    }

    @Test
    fun `AC-ACC-016-03 an account shared with a group does not become joint`() {
        val ana = registerUser()
        val luis = registerUser()
        befriend(ana, luis)
        val wallet = account(ana, "Wallet")
        val family = UUID.randomUUID()
        asUser(ana) { it.sql("insert into app.grp (id, owner_id, name, color) values (?, ?, 'Family', '#2E7D32')").params(family, ana.id).update() }
        asUser(ana) { it.sql("insert into app.grp_shared_account (group_id, user_id, account_id) values (?, ?, ?)").params(family, ana.id, wallet).update() }
        assertEquals("error.br_acc_018.shared_with_group", json(invite(ana, wallet, luis)).path("messageKey").asText())
    }

    @Test
    fun `AC-ACC-017-01 a transfer in is confirmed by the server and seen by both`() {
        val (ana, luis, house) = house()
        val wallet = account(ana, "Wallet", 30_000_000)
        val id = UUID.randomUUID()
        ok(online(ana, house, "RecordTransaction", transfer(wallet, house, 10_000_000, id)))
        assertEquals(10_000_000, balance(luis, house))
        assertEquals(20_000_000, balance(ana, wallet))
        val row = rows(luis, "transaction").single { it.path("id").asText() == id.toString() }
        assertEquals(ana.id.toString(), row.path("author_id").asText())
        assertEquals("joint", row.path("access").asText())
        assertEquals("joint", rows(luis, "account").single { it.path("id").asText() == house.toString() }.path("access").asText())
        // FR-NOT-006: the others are told; BR-SHR-010: money coming in is not in the activity.
        assertEquals(listOf("Ana Pérez recorded a transaction in House"), notices(luis))
        assertEquals(emptyList(), notices(ana))
        assertEquals(listOf("joined - Ana Pérez"), activity(house))
    }

    @Test
    fun `AC-ACC-017-05 a joint account is never written through the outbox`() {
        val (ana, luis, house) = house(50_000_000)
        val wallet = account(luis, "Wallet", 30_000_000)
        assertEquals("BR-ACC-020", rule(command(luis, "RecordTransaction", transfer(wallet, house, 100), recordedAt = tick())))
        assertEquals("BR-ACC-020", rule(command(ana, "RecordTransaction", expense(ana, house, 100), recordedAt = tick())))
        assertEquals(50_000_000, balance(ana, house))
        // The endpoint of one account writes only what touches it.
        val mine = account(luis, "Mine", 1_000)
        assertEquals("BR-XCT-008", rule(online(luis, house, "RecordTransaction", transfer(wallet, mine, 100))))
        assertEquals(400, online(luis, house, "CreateTag", mapOf("id" to UUID.randomUUID(), "name" to "x", "color" to "#000000")).status)
    }

    @Test
    fun `AC-ACC-017-03 a later write is recorded after the other, an earlier one is refused`() {
        val (ana, luis, house) = house(50_000_000)
        val wallet = account(ana, "Wallet", 30_000_000)
        val bank = account(luis, "Bank", 30_000_000)
        val luisAt = tick()
        val anaAt = luisAt.minusSeconds(5)
        ok(online(luis, house, "RecordTransaction", transfer(bank, house, 1_000), at = luisAt))
        assertEquals("BR-XCT-007", rule(online(ana, house, "RecordTransaction", transfer(wallet, house, 1_000), at = anaAt)))
        ok(online(ana, house, "RecordTransaction", transfer(wallet, house, 1_000)))
        assertEquals(50_002_000, balance(ana, house))
    }

    @Test
    fun `AC-ACC-017-06 an outflow is recorded at once, posted and told`() {
        val (ana, luis, house) = house(50_000_000)
        val marta = registerUser()
        share(ana, house, marta)
        ok(online(ana, house, "RecordTransaction", expense(ana, house, 12_000_000)))
        assertEquals(38_000_000, balance(luis, house))
        assertEquals("spent 12000000 Ana Pérez", activity(house).last())
        for (other in listOf(luis, marta)) assertTrue(notices(other).single().startsWith("Ana Pérez spent "), notices(other).toString())
        assertEquals(emptyList(), notices(ana))
    }

    @Test
    fun `BR-SHR-010 a withdrawal to one's own account is in the activity`() {
        val (ana, luis, house) = house(50_000_000)
        val wallet = account(ana, "Wallet")
        ok(online(ana, house, "RecordTransaction", transfer(house, wallet, 5_000_000)))
        assertEquals("withdrew 5000000 Ana Pérez", activity(house).last())
        assertTrue(notices(luis).single().contains("withdrew"))
    }

    @Test
    fun `AC-ACC-017-07 an income goes straight into a joint account, and the others are told`() {
        val (ana, luis, house) = house()
        val salary = category(luis, "income_salary")
        ok(online(luis, house, "RecordTransaction", expense(luis, house, 5_000_000, UUID.randomUUID(), "type" to "income", "categoryId" to salary)))
        assertEquals(5_000_000, balance(ana, house))
        assertTrue(notices(ana).single().contains("recorded an income"), notices(ana).toString())
        // Money coming in is not in the activity, as a transfer in (BR-ACC-019).
        assertTrue(activity(house).none { "5000000" in it })
        // Offline it is refused, as everything in a joint account.
        assertEquals("BR-ACC-020", rule(command(luis, "RecordTransaction", expense(luis, house, 1, UUID.randomUUID(), "type" to "income", "categoryId" to salary), recordedAt = tick())))
    }

    @Test
    fun `AC-GRP-008-03 an expense of a joint account of another person is split only by its owner`() {
        val (ana, luis, house) = house(50_000_000)
        fun split(user: TestUser, spent: UUID, other: TestUser) = command(user, "ProposeSplit", mapOf("id" to UUID.randomUUID(), "transactionId" to spent, "mode" to "equal",
            "shares" to listOf(mapOf("userId" to user.id), mapOf("userId" to other.id))), recordedAt = tick())
        val hers = UUID.randomUUID(); val his = UUID.randomUUID(); val person = UUID.randomUUID()
        ok(online(luis, house, "RecordTransaction", expense(luis, house, 1_000_000, his)))
        ok(online(ana, house, "RecordTransaction", expense(ana, house, 1_000_000, hers)))
        ok(command(luis, "CreateCounterparty", mapOf("id" to person, "firstName" to "Marta", "lastName" to "G"), recordedAt = tick()))
        val alone = split(luis, his, ana)
        assertEquals("BR-GRP-003", rule(alone))
        assertEquals("error.br_grp_003.joint_account", alone.body.path("messageKey").asText())
        val part = mapOf("id" to UUID.randomUUID(), "transactionId" to his, "counterpartyId" to person, "amountMinor" to 1_000, "dueDate" to java.time.LocalDate.now().plusDays(30).toString())
        assertEquals("error.br_grp_003.joint_account", command(luis, "ShareWithPerson", part, recordedAt = tick()).also { rule(it) }.body.path("messageKey").asText())
        ok(split(ana, hers, luis))
    }

    @Test
    fun `AC-ACC-017-08 an outflow without balance posts nothing`() {
        val (ana, luis, house) = house(10_000_000)
        val bank = account(luis, "Bank")
        assertEquals("BR-ACC-004", rule(online(luis, house, "RecordTransaction", transfer(house, bank, 15_000_000))))
        assertEquals(listOf("joined - Ana Pérez"), activity(house))
        assertEquals(emptyList(), notices(ana))
    }

    @Test
    fun `AC-ACC-018-01 only the author edits or deletes`() {
        val (ana, luis, house) = house()
        val bank = account(luis, "Bank", 1_000_000)
        val id = UUID.randomUUID()
        ok(online(luis, house, "RecordTransaction", transfer(bank, house, 1_000, id)))
        assertEquals("BR-ACC-021", rule(online(ana, house, "DeleteTransaction", mapOf("id" to id))))
        assertEquals("BR-ACC-021", rule(online(ana, house, "EditTransaction", transfer(bank, house, 2_000, id))))
        assertEquals("BR-ACC-021", rule(online(ana, house, "ReclassifyTransaction", mapOf("id" to id, "note" to "mine"))))
        ok(online(luis, house, "DeleteTransaction", mapOf("id" to id)))
        assertEquals(0, balance(ana, house))
    }

    @Test
    fun `AC-ACC-018-02 the latest-transaction rule, and the note still changes`() {
        val (ana, luis, house) = house()
        val wallet = account(ana, "Wallet", 1_000_000)
        val bank = account(luis, "Bank", 1_000_000)
        val mine = UUID.randomUUID()
        ok(online(ana, house, "RecordTransaction", transfer(wallet, house, 1_000, mine)))
        ok(online(luis, house, "RecordTransaction", transfer(bank, house, 1_000)))
        assertEquals("BR-TRX-010", rule(online(ana, house, "EditTransaction", transfer(wallet, house, 5_000, mine))))
        // Changing the note does not change balances, but touches the joint account: online only.
        assertEquals("BR-ACC-020", rule(command(ana, "ReclassifyTransaction", mapOf("id" to mine, "note" to "Rent share"), recordedAt = tick())))
        ok(online(ana, house, "ReclassifyTransaction", mapOf("id" to mine, "note" to "Rent share")))
        assertEquals("Rent share", rows(luis, "transaction").single { it.path("id").asText() == mine.toString() }.path("note").asText())
    }

    @Test
    fun `AC-ACC-019-01 a joint account counts in every member's total`() {
        val (ana, luis, house) = house(40_000_000)
        account(ana, "Wallet", 10_000_000)
        account(luis, "Bank", 5_000_000)
        fun total(user: TestUser) = rows(user, "account").sumOf { it.path("balance_minor").asLong() }
        assertEquals(50_000_000, total(ana))
        assertEquals(45_000_000, total(luis))
        assertTrue(house.toString() in rows(luis, "account").map { it.path("id").asText() })
    }

    @Test
    fun `AC-ACC-019-03 another member's category is read only, without tags`() {
        val (ana, luis, house) = house(10_000_000)
        val market = UUID.randomUUID()
        ok(command(ana, "CreateCategory", mapOf("id" to market, "type" to "expense", "name" to "Market", "nature" to "need", "icon" to "cat_food_groceries"), recordedAt = tick()))
        val weekly = UUID.randomUUID()
        ok(command(ana, "CreateTag", mapOf("id" to weekly, "name" to "Weekly", "color" to "#1565C0"), recordedAt = tick()))
        val id = UUID.randomUUID()
        ok(online(ana, house, "RecordTransaction", expense(ana, house, 1_000, id, "categoryId" to market, "tagIds" to listOf(weekly), "note" to "Fruit")))
        val row = rows(luis, "transaction").single { it.path("id").asText() == id.toString() }
        assertEquals("Market", row.path("category").path("name").asText())
        assertEquals("cat_food_groceries", row.path("category").path("icon").asText())
        assertEquals(0, row.path("tag_ids").size())
        // The rate it keeps is to the author's local currency: it says nothing to the reader (BR-CUR-002).
        assertTrue(row.path("local_rate").isNull, row.toString())
        assertTrue(row.path("counterparty_id").isNull)
        // Ana still sees her own tag.
        assertEquals(listOf(weekly.toString()), rows(ana, "transaction").single { it.path("id").asText() == id.toString() }.path("tag_ids").map { it.asText() })
        // Luis cannot change it.
        assertEquals("BR-ACC-021", rule(online(luis, house, "ReclassifyTransaction", mapOf("id" to id, "categoryId" to category(luis)))))
    }

    @Test
    fun `AC-ACC-020-01 each member's own alerts`() {
        val (ana, luis, house) = house(10_000_100)
        // Ana is the owner here: Luis sets a minimum of 100,000.00; Ana sets none.
        assertEquals(204, call(luis, put("/v1/joint-accounts/$house/alerts"), mapOf("minAlertEnabled" to true, "minAlertThresholdMinor" to 10_000_000)).status)
        assertEquals(204, call(luis, put("/v1/joint-accounts/$house/alerts"), mapOf("minAlertEnabled" to true, "minAlertThresholdMinor" to 10_000_000)).status)
        ok(online(ana, house, "RecordTransaction", expense(ana, house, 1_000_100)))
        assertEquals(1, notices(luis, "accounts").size)
        assertEquals(emptyList(), notices(ana, "accounts"))
        // The owner's alerts are the account's; a member's threshold follows BR-ACC-007.
        assertEquals("BR-SHR-001", json(call(ana, put("/v1/joint-accounts/$house/alerts"), mapOf("minAlertEnabled" to false))).path("ruleId").asText())
        assertEquals("BR-ACC-007", json(call(luis, put("/v1/joint-accounts/$house/alerts"), mapOf("maxAlertEnabled" to true))).path("ruleId").asText())
        assertEquals("BR-ACC-006", json(call(luis, put("/v1/joint-accounts/$house/alerts"), mapOf("minAlertEnabled" to true, "minAlertThresholdMinor" to -1))).path("ruleId").asText())
        assertEquals(404, call(registerUser(), put("/v1/joint-accounts/$house/alerts"), mapOf("minAlertEnabled" to false)).status)
    }

    @Test
    fun `FR-ACC-020 the owner's alerts also fire for a joint account`() {
        val ana = registerUser()
        val luis = registerUser()
        val house = account(ana, "House", 10_000_100, "checking", "minAlertEnabled" to true, "minAlertThresholdMinor" to 10_000_000)
        share(ana, house, luis)
        ok(online(luis, house, "RecordTransaction", expense(luis, house, 1_000_100)))
        assertEquals(1, notices(ana, "accounts").size)
        assertEquals(emptyList(), notices(luis, "accounts"))
        // Members do not read the owner's alert settings.
        val seen = rows(luis, "account").single { it.path("id").asText() == house.toString() }
        assertFalse(seen.path("min_alert_enabled").asBoolean())
        assertTrue(seen.path("min_alert_threshold_minor").isNull)
    }

    @Test
    fun `AC-ACC-021-01 only the owner edits or deletes the account`() {
        val (_, luis, house) = house()
        val payload = mapOf("id" to house, "name" to "Mine", "description" to "x", "type" to "checking", "currency" to "COP", "color" to "#2E7D32", "initialBalanceMinor" to 0)
        assertEquals("BR-SHR-001", rule(command(luis, "UpdateAccount", payload, recordedAt = tick())))
        assertEquals("BR-SHR-001", rule(command(luis, "DeleteAccount", mapOf("id" to house), recordedAt = tick())))
    }

    @Test
    fun `AC-ACC-021-02 the owner leaves and the oldest member owns the account`() {
        val (ana, luis, house) = house(10_000_000)
        val marta = registerUser()
        share(ana, house, marta)
        val wallet = account(ana, "Wallet", 1_000_000)
        ok(online(ana, house, "RecordTransaction", transfer(wallet, house, 1_000)))
        assertEquals(204, call(ana, delete("/v1/memberships/account/$house")).status)
        assertEquals(luis.id.toString(), rows(luis, "account").single { it.path("id").asText() == house.toString() }.path("user_id").asText())
        assertTrue(house.toString() in gone(ana, "account"))
        assertEquals(10_001_000, balance(luis, house))
        assertEquals("left - Ana Pérez", activity(house).last())
        // Marta stays a member; Luis owns and edits it.
        ok(online(marta, house, "RecordTransaction", expense(marta, house, 1_000)))
        val payload = mapOf("id" to house, "name" to "Home", "description" to "x", "type" to "checking", "currency" to "COP", "color" to "#2E7D32", "initialBalanceMinor" to 10_000_000)
        ok(command(luis, "UpdateAccount", payload, recordedAt = tick()))
    }

    @Test
    fun `AC-ACC-021-07 the account received keeps a unique name and its currency`() {
        val ana = registerUser()
        val luis = registerUser("USD")
        val house = account(ana, "House", 1_000)
        account(luis, "House", 0, "checking", "currency" to "USD")
        assertEquals(0, count("select count(*) from app.user_currency where user_id = '${luis.id}' and code = 'COP'"))
        share(ana, house, luis)
        assertEquals(204, call(ana, delete("/v1/memberships/account/$house")).status)
        assertEquals("House (2)", rows(luis, "account").single { it.path("id").asText() == house.toString() }.path("name").asText())
        assertEquals(1, count("select count(*) from app.user_currency where user_id = '${luis.id}' and code = 'COP'"))
    }

    @Test
    fun `AC-SHR-003-03 the last member leaves and the account is ordinary again`() {
        val (ana, luis, house) = house(10_000_000)
        val bank = account(luis, "Bank", 1_000_000)
        ok(online(luis, house, "RecordTransaction", transfer(bank, house, 1_000)))
        assertEquals(204, call(luis, delete("/v1/memberships/account/$house")).status)
        assertEquals(0, count("select count(*) from app.membership where thing_id = '$house'"))
        assertFalse(house.toString() in gone(ana, "account"))
        // Ana keeps her account's side of Luis's transfer; his own account's side stays his.
        assertEquals(1, rows(ana, "account_entry").size)
        // Ordinary again: written through the outbox.
        ok(command(ana, "RecordTransaction", expense(ana, house, 1_000), recordedAt = tick()))
        assertEquals("left - Ana Pérez", activity(house).last())
    }

    @Test
    fun `FR-SHR-003 the owner alone with a pending invitation stops sharing by leaving`() {
        val ana = registerUser()
        val luis = registerUser()
        befriend(ana, luis)
        val house = account(ana, "House")
        assertEquals(201, invite(ana, house, luis).status)
        assertEquals(204, call(ana, delete("/v1/memberships/account/$house")).status)
        assertEquals(0, count("select count(*) from app.membership where thing_id = '$house'"))
        assertEquals("cancelled", TestDatabase.queryAsOwner("select state from app.invitation where thing_id = '$house'"))
        assertTrue(house.toString() in rows(ana, "account").map { it.path("id").asText() })
    }

    @Test
    fun `AC-ACC-021-03 an account with transactions is not deleted, leaving is offered`() {
        val (ana, luis, house) = house(1_000_000)
        val bank = account(luis, "Bank", 1_000_000)
        ok(online(luis, house, "RecordTransaction", transfer(bank, house, 1_000)))
        assertEquals("BR-ACC-009", rule(command(ana, "DeleteAccount", mapOf("id" to house), recordedAt = tick())))
    }

    @Test
    fun `AC-ACC-021-04 an unused joint account is deleted for both and the member is told`() {
        val (ana, luis, trip) = house()
        ok(command(ana, "DeleteAccount", mapOf("id" to trip), recordedAt = tick()))
        assertTrue(trip.toString() in gone(luis, "account"))
        assertTrue(notices(luis, "sharing").any { "House" in it && "deleted" in it }, notices(luis, "sharing").toString())
        assertEquals(0, count("select count(*) from app.conversation where thing_id = '$trip'"))
    }

    @Test
    fun `BR-ACC-009 a member's planned payment keeps the account, without naming it`() {
        val (ana, luis, house) = house()
        ok(command(luis, "CreatePlannedPayment", planned(luis, house), recordedAt = tick()))
        val answer = command(ana, "DeleteAccount", mapOf("id" to house), recordedAt = tick())
        assertEquals("BR-ACC-009", rule(answer))
        assertEquals(1, answer.body.path("details").path("memberPlannedPayments").asInt())
    }

    private fun planned(user: TestUser, account: UUID, id: UUID = UUID.randomUUID()) = mapOf(
        "id" to id, "type" to "expense", "name" to "Gas", "categoryId" to category(user), "accountId" to account, "amountMinor" to 5_000,
        "currency" to "COP", "paymentMethod" to "cash", "paymentDate" to java.time.LocalDate.now().plusDays(3).toString(), "reminder" to "none", "recurrence" to null,
    )

    @Test
    fun `BR-ACC-022 a member's planned payment on the joint account is confirmed online by them`() {
        val (ana, luis, house) = house(1_000_000)
        val payment = UUID.randomUUID()
        ok(command(luis, "CreatePlannedPayment", planned(luis, house, payment), recordedAt = tick()))
        val occurrence = asUser(luis) { it.sql("select id from app.occurrence where planned_payment_id = ?").param(payment).query(UUID::class.java).single() }
        val confirm = mapOf("occurrenceId" to occurrence, "transactionId" to UUID.randomUUID())
        assertEquals("BR-ACC-020", rule(command(luis, "ConfirmOccurrence", confirm, recordedAt = tick())))
        ok(online(luis, house, "ConfirmOccurrence", confirm))
        assertEquals(995_000, balance(ana, house))
        assertEquals("spent 5000 Ana Pérez", activity(house).last())
        // Only Luis has the planned payment and its reminders.
        assertEquals(0, count("select count(*) from app.planned_payment where user_id = '${ana.id}'"))
    }

    @Test
    fun `AC-ACC-021-05 nobody leaves with active planned payments on the account`() {
        val (_, luis, house) = house()
        ok(command(luis, "CreatePlannedPayment", planned(luis, house), recordedAt = tick()))
        val refused = call(luis, delete("/v1/memberships/account/$house"))
        assertEquals("error.br_acc_026.planned_payments", json(refused).path("messageKey").asText())
        assertEquals(1, json(refused).path("details").path("plannedPayments").asInt())
        assertEquals(2, count("select count(*) from app.membership where thing_id = '$house'"))
    }

    @Test
    fun `AC-ACC-021-06 a removed member's planned payments on the account end`() {
        val (ana, luis, house) = house(1_000_000)
        val budget = UUID.randomUUID()
        val pending = UUID.randomUUID()
        val confirmed = UUID.randomUUID()
        ok(command(luis, "CreatePlannedPayment", planned(luis, house, pending), recordedAt = tick()))
        ok(command(luis, "CreatePlannedPayment", planned(luis, house, confirmed) + ("recurrence" to mapOf("unit" to "month", "every" to 1, "monthlyMode" to "by_day", "monthDay" to 1, "end" to "never")), recordedAt = tick()))
        val first = asUser(luis) { it.sql("select id from app.occurrence where planned_payment_id = ? order by due_date limit 1").param(confirmed).query(UUID::class.java).single() }
        ok(online(luis, house, "ConfirmOccurrence", mapOf("occurrenceId" to first, "transactionId" to UUID.randomUUID())))
        asUser(luis) { db ->
            db.sql("insert into app.budget (id, user_id, name, period, amount_minor, currency) values (?, ?, 'Home', 'monthly', 100, 'COP')").params(budget, luis.id).update()
            db.sql("insert into app.budget_account (user_id, budget_id, account_id) values (?, ?, ?)").params(luis.id, budget, house).update()
        }
        assertEquals(204, call(ana, delete("/v1/memberships/account/$house/members/${luis.id}")).status)
        assertEquals(0, count("select count(*) from app.planned_payment where id = '$pending'"))
        assertEquals("until_date", TestDatabase.queryAsOwner("select rec_end from app.planned_payment where id = '$confirmed'"))
        assertEquals(0, count("select count(*) from app.occurrence where planned_payment_id = '$confirmed' and state = 'pending'"))
        assertEquals(0, count("select count(*) from app.budget_account where budget_id = '$budget'"))
        assertTrue(house.toString() in gone(luis, "account"))
        assertEquals("left - Ana Pérez", activity(house).last())
    }

    @Test
    fun `BR-ACC-022 a member uses the joint account in budgets, goals and the home card`() {
        val (_, luis, house) = house()
        val budget = UUID.randomUUID()
        asUser(luis) { db ->
            db.sql("insert into app.budget (id, user_id, name, period, amount_minor, currency) values (?, ?, 'Home', 'monthly', 100, 'COP')").params(budget, luis.id).update()
            db.sql("insert into app.budget_account (user_id, budget_id, account_id) values (?, ?, ?)").params(luis.id, budget, house).update()
        }
        assertEquals(1, count("select count(*) from app.budget_account where account_id = '$house'"))
        // Someone else's account that is not joint with them is refused by the database.
        val marta = registerUser()
        val other = account(marta, "Other")
        val refused = runCatching { asUser(luis) { it.sql("insert into app.budget_account (user_id, budget_id, account_id) values (?, ?, ?)").params(luis.id, budget, other).update() } }
        assertTrue(refused.isFailure)
    }

    @Test
    fun `AC-SHR-006-07 a member's transactions stay when they delete their data`() {
        val (luis, ana, house) = house(20_000_000)
        val wallet = account(ana, "Wallet", 1_000_000)
        val groceries = UUID.randomUUID()
        val moved = UUID.randomUUID()
        ok(online(ana, house, "RecordTransaction", expense(ana, house, 3_000_000, groceries, "note" to "Groceries")))
        ok(online(ana, house, "RecordTransaction", transfer(wallet, house, 1_000, moved)))
        deleteData(ana, "data")
        assertEquals(17_001_000, balance(luis, house))
        val row = rows(luis, "transaction").single { it.path("id").asText() == groceries.toString() }
        assertTrue(row.path("author_id").isNull)
        assertTrue(row.path("category_id").isNull)
        assertTrue(row.path("payment_method").isNull)
        assertEquals("Groceries", row.path("note").asText())
        assertEquals(3_000_000, row.path("amount_minor").asLong())
        assertEquals(luis.id.toString(), row.path("user_id").asText())
        // The transfer keeps its joint side only.
        val transferRow = rows(luis, "transaction").single { it.path("id").asText() == moved.toString() }
        assertTrue(transferRow.path("source_account_id").isNull)
        assertEquals(house.toString(), transferRow.path("destination_account_id").asText())
        assertEquals(0, count("select count(*) from app.membership where thing_id = '$house'"))
    }

    @Test
    fun `AC-SHR-007-03 BR-SHR-006 the owner deletes the profile and the joint account passes on`() {
        val (ana, luis, house) = house(20_000_000)
        ok(online(ana, house, "RecordTransaction", expense(ana, house, 1_000)))
        deleteData(ana, "profile")
        assertEquals(luis.id.toString(), TestDatabase.queryAsOwner("select user_id from app.account where id = '$house'"))
        assertEquals(19_999_000, balance(luis, house))
        assertEquals(1, rows(luis, "transaction").count { it.path("author_id").isNull })
        // BR-SHR-010: the deleted user's events stay, without their name.
        // Luis joined and keeps his name; Ana's outflow stays without hers.
        assertEquals(listOf("joined - Ana Pérez", "spent 1000 -"), activity(house))
    }

    private fun deleteData(user: TestUser, scope: String) {
        val request = post("/v1/account-deletion").header(FakeTokenVerifier.HEADER, user.firebaseUid)
            .header(FakeTokenVerifier.SIGNED_IN_AT_HEADER, Instant.now().minusSeconds(60).toString())
            .contentType(MediaType.APPLICATION_JSON).content("""{"scope":"$scope"}""")
        assertEquals(204, mockMvc.perform(request).andReturn().response.status)
    }

    @Test
    fun `AC-SHR-007-01 AC-SOC-006-02 joining, spending and leaving are in the activity, and a block changes nothing in it`() {
        val ana = registerUser()
        val luis = registerUser()
        val house = account(ana, "House", 10_000_000)
        // Marta stays: an account back to one person is ordinary again and shows no activity (BR-ACC-025).
        share(ana, house, registerUser(), luis)
        assertEquals(204, call(ana, put("/v1/blocks/${luis.id}")).status)
        ok(online(luis, house, "RecordTransaction", expense(luis, house, 4_000_000)))
        assertEquals(3, rows(ana, "membership").count { it.path("thing_id").asText() == house.toString() })
        assertEquals(204, call(luis, delete("/v1/memberships/account/$house")).status)
        val seen = rows(ana, "chat_message").sortedBy { it.path("position").asLong() }
        assertEquals(listOf("joined", "joined", "spent", "left"), seen.map { it.path("event").asText() })
        assertEquals(4_000_000L, seen[2].path("amount_minor").asLong())
        assertTrue(seen.all { it.path("body").isNull })
    }

    @Test
    fun `AC-NOT-006-04 joint account activity stays on with sharing notifications off`() {
        val (ana, luis, house) = house(10_000_000)
        ok(command(luis, "UpdateNotificationPreferences", mapOf("preferences" to mapOf("sharing" to false))))
        ok(online(ana, house, "RecordTransaction", expense(ana, house, 4_000_000)))
        assertEquals(1, notices(luis).size)
    }

    @Test
    fun `AC-SHR-007-02 only members read the activity, and leaving hides it`() {
        val (ana, luis, house) = house(1_000_000)
        val marta = registerUser()
        ok(online(ana, house, "RecordTransaction", expense(ana, house, 1_000)))
        assertEquals(2, rows(luis, "chat_message").size)
        assertEquals(1, rows(luis, "conversation").size)
        assertEquals(emptyList(), rows(marta, "chat_message"))
        assertEquals(emptyList(), rows(marta, "account"))
        assertEquals(emptyList(), rows(marta, "transaction"))
        assertEquals(204, call(luis, delete("/v1/memberships/account/$house")).status)
        assertEquals(emptyList(), rows(luis, "chat_message"))
        assertEquals(emptyList(), rows(luis, "conversation"))
    }

    @Test
    fun `ADR-0027 a retried write answers the same and tells nobody twice`() {
        val (ana, luis, house) = house(1_000_000)
        val command = UUID.randomUUID()
        val payload = expense(ana, house, 1_000)
        val at = tick()
        ok(online(ana, house, "RecordTransaction", payload, command, at))
        assertEquals(true, ok(online(ana, house, "RecordTransaction", payload, command, at)).body.path("replayed").asBoolean())
        assertEquals(999_000, balance(ana, house))
        assertEquals(1, notices(luis).size)
        // DEC-140: a refusal is kept under its key too, and answered the same even when it would now pass.
        val refusedKey = UUID.randomUUID()
        val tooMuch = expense(ana, house, 5_000_000)
        assertEquals("BR-ACC-004", rule(online(ana, house, "RecordTransaction", tooMuch, refusedKey, at)))
        ok(online(ana, house, "RecordTransaction", transfer(account(ana, "Wallet", 9_000_000), house, 9_000_000)))
        val again = online(ana, house, "RecordTransaction", tooMuch, refusedKey, at)
        assertEquals("BR-ACC-004", rule(again))
        assertEquals(true, again.body.path("replayed").asBoolean())
        assertEquals(9_999_000, balance(ana, house))
    }

    @Test
    fun `BR-ACC-021 nobody but the owner changes the account's own data in the database`() {
        val (_, luis, house) = house(1_000_000)
        val refused = runCatching { asUser(luis) { it.sql("update app.account set name = 'Mine' where id = ?").param(house).update() } }
        assertTrue(refused.isFailure)
        assertEquals("House", TestDatabase.queryAsOwner("select name from app.account where id = '$house'"))
    }

    @Test
    fun `FR-SHR-003 a member's departure is in the activity, and the owner of an ordinary account keeps it`() {
        val (ana, luis, house) = house()
        assertNull(rows(ana, "membership").firstOrNull { it.path("thing_id").asText() != house.toString() })
        assertEquals(204, call(ana, delete("/v1/memberships/account/$house/members/${luis.id}")).status)
        assertTrue(house.toString() in gone(luis, "account"))
        assertFalse(house.toString() in gone(ana, "account"))
        assertTrue(notices(luis, "sharing").any { "House" in it })
    }
    @Test
    fun `BR-ACC-019 money coming in from another currency is told with the amount that arrived`() {
        val (ana, luis, house) = house()
        asUser(ana) { it.sql("insert into app.user_currency (user_id, code) values (?, 'EUR')").param(ana.id).update() }
        val euros = account(ana, "Euros", 100_000, "checking", "currency" to "EUR")
        ok(online(ana, house, "RecordTransaction", transfer(euros, house, 10_000) + ("destinationAmountMinor" to 45_000_000)))
        assertEquals(45_000_000, balance(luis, house))
        assertEquals(1, notices(luis).size)
    }

    @Test
    fun `BR-ACC-022 a loan installment is paid online from the joint account and posted`() {
        val (ana, luis, house) = house(500_000_000)
        val loan = account(ana, "Car loan", -100_000_000, "loan", "interestRate" to "1.00", "rateType" to "mv", "termMonths" to 12)
        val occurrence = asUser(ana) {
            it.sql("select o.id from app.occurrence o join app.planned_payment p on p.id = o.planned_payment_id where p.account_id = ? order by o.due_date limit 1")
                .param(loan).query(UUID::class.java).single()
        }
        val confirm = mapOf("occurrenceId" to occurrence, "payingAccountId" to house, "transferId" to UUID.randomUUID(), "interestId" to UUID.randomUUID())
        assertEquals("BR-ACC-020", rule(command(ana, "ConfirmOccurrence", confirm, recordedAt = tick())))
        ok(online(ana, house, "ConfirmOccurrence", confirm))
        assertTrue(balance(luis, house) < 500_000_000)
        assertEquals(listOf("withdrew", "spent"), activity(house).takeLast(2).map { it.substringBefore(' ') })
        assertEquals(2, notices(luis).size)
        // BR-PLN-013: it is deleted online too, whole.
        val delete = mapOf("id" to confirm["interestId"])
        assertEquals("BR-ACC-020", rule(command(ana, "DeleteTransaction", delete, recordedAt = tick())))
        ok(online(ana, house, "DeleteTransaction", delete))
        assertEquals(listOf(500_000_000L, -100_000_000L), listOf(balance(luis, house), balance(ana, loan)))
        assertEquals(0, count("select count(*) from app.occurrence where id = '$occurrence' and state <> 'pending'"))
    }

    @Test
    fun `BR-ACC-022 BR-ACC-045 a credit card is paid online from the joint account and posted`() {
        val (ana, luis, house) = house(500_000_000)
        val card = account(ana, "Visa", 0, "credit_card", "creditLimitMinor" to 1_000_000_000L, "interestRate" to "2", "rateType" to "mv")
        ok(command(ana, "RecordTransaction", mapOf("id" to UUID.randomUUID(), "type" to "expense", "amountMinor" to 60_000_000, "accountId" to card, "categoryId" to category(ana), "paymentMethod" to "credit_card", "installments" to 6), recordedAt = tick()))
        val pay = mapOf("id" to UUID.randomUUID(), "accountId" to card, "payingAccountId" to house, "amountMinor" to 10_711_549, "askedMinor" to 10_711_549)
        assertEquals("BR-ACC-020", rule(command(ana, "PayCard", pay, recordedAt = tick())))
        assertEquals("BR-XCT-008", rule(online(luis, house, "PayCard", pay)))
        ok(online(ana, house, "PayCard", pay))
        assertEquals(500_000_000 - 10_711_549, balance(luis, house))
        assertEquals(listOf("withdrew", "spent"), activity(house).takeLast(2).map { it.substringBefore(' ') })
        val delete = mapOf("id" to com.yourfinanceapp.rules.account.CardPaymentIds.transfer(pay["id"].toString()))
        assertEquals("BR-ACC-020", rule(command(ana, "DeleteTransaction", delete, recordedAt = tick())))
        ok(online(ana, house, "DeleteTransaction", delete))
        assertEquals(listOf(500_000_000L, -60_000_000L), listOf(balance(luis, house), balance(ana, card)))
        assertEquals(0, count("select count(*) from app.transaction where origin_ref = '${pay["id"]}' and not deleted"))
    }

    @Test
    fun `FR-ACC-020 a member's maximum alert, and alerts turned off`() {
        val (ana, luis, house) = house(1_000)
        val wallet = account(ana, "Wallet", 10_000_000)
        assertEquals(204, call(luis, put("/v1/joint-accounts/$house/alerts"), mapOf("maxAlertEnabled" to true, "maxAlertThresholdMinor" to 5_000_000)).status)
        ok(online(ana, house, "RecordTransaction", transfer(wallet, house, 6_000_000)))
        assertEquals(1, notices(luis, "accounts").size)
        // Once per crossing; turned off, nothing more.
        ok(online(ana, house, "RecordTransaction", transfer(wallet, house, 1_000)))
        assertEquals(1, notices(luis, "accounts").size)
        assertEquals(204, call(luis, put("/v1/joint-accounts/$house/alerts"), mapOf("minAlertEnabled" to true, "minAlertThresholdMinor" to 100)).status)
        assertEquals(204, call(luis, put("/v1/joint-accounts/$house/alerts"), mapOf("minAlertEnabled" to false, "maxAlertEnabled" to false)).status)
        ok(online(ana, house, "RecordTransaction", transfer(house, wallet, 6_001_000)))
        assertEquals(1, notices(luis, "accounts").size)
        assertEquals("false false", TestDatabase.queryAsOwner("select min_alert_enabled || ' ' || max_alert_enabled from app.account_member_setting where account_id = '$house'"))
    }

    @Test
    fun `BR-SHR-001 only the owner invites to a joint account, and an unknown account is not there`() {
        val (_, luis, house) = house()
        val marta = registerUser()
        befriend(luis, marta)
        assertEquals("BR-SHR-001", json(invite(luis, house, marta)).path("ruleId").asText())
        val nowhere = call(luis, post("/v1/invitations"), mapOf("kind" to "account", "thingId" to UUID.randomUUID(), "userIds" to listOf(marta.id)))
        assertEquals(404, nowhere.status)
    }

    @Test
    fun `BR-ACC-024 nobody changes a deleted member's transaction`() {
        val (luis, ana, house) = house(20_000_000)
        val groceries = UUID.randomUUID()
        ok(online(ana, house, "RecordTransaction", expense(ana, house, 3_000_000, groceries)))
        deleteData(ana, "data")
        assertEquals("BR-ACC-021", rule(command(luis, "ReclassifyTransaction", mapOf("id" to groceries, "note" to "mine"), recordedAt = tick())))
        assertEquals("BR-ACC-021", rule(command(luis, "DeleteTransaction", mapOf("id" to groceries), recordedAt = tick())))
    }

    @Test
    fun `AC-ACC-018-01 the author edits the latest transaction without changing its amount, and deletes it once`() {
        val (ana, luis, house) = house()
        val wallet = account(ana, "Wallet", 1_000_000)
        val id = UUID.randomUUID()
        ok(online(ana, house, "RecordTransaction", transfer(wallet, house, 1_000, id)))
        ok(online(ana, house, "EditTransaction", transfer(wallet, house, 1_000, id) + ("note" to "Rent")))
        assertEquals(1_000, balance(luis, house))
        ok(online(ana, house, "DeleteTransaction", mapOf("id" to id)))
        assertEquals("BR-XCT-008", rule(online(ana, house, "DeleteTransaction", mapOf("id" to id))))
        assertEquals("BR-XCT-008", rule(online(ana, house, "ReclassifyTransaction", mapOf("id" to UUID.randomUUID(), "note" to "x"))))
        assertEquals(400, online(ana, house, "RecordTransaction", mapOf("id" to "not-an-id")).status)
        assertEquals(400, command(ana, "DeleteAccount", mapOf("id" to "not-an-id")).status)
    }

    private fun device(user: TestUser): String = ("joint-" + UUID.randomUUID()).also { token ->
        assertEquals(204, call(user, post("/v1/devices"), mapOf("id" to UUID.randomUUID(), "pushToken" to token, "timeZone" to "America/Bogota")).status)
    }

    @Test
    fun `AC-NOT-006-01 a transfer into the joint account is told to the others, not to its author`() {
        push.reset()
        val (ana, luis, house) = house()
        val anaPhone = device(ana)
        val luisPhone = device(luis)
        val wallet = account(ana, "Wallet", 30_000_000)
        ok(online(ana, house, "RecordTransaction", transfer(wallet, house, 10_000_000)))
        assertEquals(listOf("Ana Pérez recorded a transaction in House"), notices(luis))
        assertEquals(1, push.receivedBy(luisPhone).size)
        assertEquals(emptyList(), notices(ana))
        assertEquals(emptyList(), push.receivedBy(anaPhone))
    }

    @Test
    fun `AC-NOT-006-02 joint account activity turned off sends no push and no inbox entry`() {
        push.reset()
        val (ana, luis, house) = house()
        val luisPhone = device(luis)
        ok(command(luis, "UpdateNotificationPreferences", mapOf("preferences" to mapOf("joint_account_activity" to false)), recordedAt = tick()))
        val wallet = account(ana, "Wallet", 30_000_000)
        ok(online(ana, house, "RecordTransaction", transfer(wallet, house, 10_000_000)))
        assertEquals(emptyList(), notices(luis))
        assertEquals(emptyList(), push.receivedBy(luisPhone))
    }

    @Test
    fun `AC-NOT-006-03 with every type off the change still reaches the device, and nothing is shown`() {
        push.reset()
        val (ana, luis, house) = house(50_000_000)
        val luisPhone = device(luis)
        val everyType = listOf("usage_reminder", "weekly_summary", "accounts", "unsynced", "budgets", "planned_payments", "debts", "goals", "sharing", "joint_account_activity", "friends", "warranties")
        ok(command(luis, "UpdateNotificationPreferences", mapOf("preferences" to everyType.associateWith { false }), recordedAt = tick()))
        val before = count("select count(*) from app.notification where user_id = '${luis.id}'")
        push.reset()
        ok(online(ana, house, "RecordTransaction", expense(ana, house, 4_000_000)))
        assertTrue(push.noticesTo(luisPhone) >= 1)
        assertEquals(emptyList(), push.receivedBy(luisPhone))
        assertEquals(before, count("select count(*) from app.notification where user_id = '${luis.id}'"))
    }

    @Test
    fun `BR-NOT-008 joint account activity is on by default`() {
        val (ana, luis, house) = house(50_000_000)
        ok(online(ana, house, "RecordTransaction", expense(ana, house, 4_000_000)))
        assertEquals(1, notices(luis).size)
    }

    @Test
    fun `AC-SOC-005-01 removing a friend keeps both in the joint account, and either can leave`() {
        val (ana, luis, house) = house(10_000_000)
        assertEquals(204, call(ana, delete("/v1/friends/${luis.id}")).status)
        assertEquals(1L, count("select count(*) from app.membership where thing_id = '$house' and user_id = '${luis.id}'"))
        assertEquals(10_000_000, balance(luis, house))
        val bank = account(luis, "Bank", 1_000_000)
        ok(online(luis, house, "RecordTransaction", transfer(bank, house, 1_000)))
        assertEquals(204, call(luis, delete("/v1/memberships/account/$house")).status)
        assertEquals(0L, count("select count(*) from app.membership where thing_id = '$house'"))
    }

    @Test
    fun `AC-SOC-005-02 once the friendship ends neither can invite the other`() {
        val (ana, luis, _) = house(10_000_000)
        assertEquals(204, call(ana, delete("/v1/friends/${luis.id}")).status)
        listOf(ana to luis, luis to ana).forEach { (from, to) ->
            val mine = account(from, "Savings", 1_000_000)
            val refusal = call(from, post("/v1/invitations"), mapOf("kind" to "account", "thingId" to mine, "userIds" to listOf(to.id)))
            assertEquals("error.br_shr_003.not_friend", json(refusal).path("messageKey").asText())
        }
    }

    @Test
    fun `DEC-285 a movement corrected into a private account is no longer seen through the joint one`() {
        val (ana, luis) = registerUser() to registerUser()
        val house = account(ana, "House", 10_000_000); val wallet = account(ana, "Wallet", 5_000_000)
        share(ana, house, luis)
        val gift = UUID.randomUUID()
        ok(online(ana, house, "RecordTransaction", expense(ana, house, 2_000_000, gift)))
        assertTrue(rows(luis, "transaction").any { it.path("id").asText() == gift.toString() })
        ok(online(ana, house, "EditTransaction", expense(ana, wallet, 2_000_000, gift)))
        assertFalse(rows(luis, "transaction").any { it.path("id").asText() == gift.toString() })
        assertTrue(gift.toString() in gone(luis, "transaction"))
        assertTrue(rows(ana, "transaction").any { it.path("id").asText() == gift.toString() })
        assertFalse(gift.toString() in gone(ana, "transaction"))
        // It moves back: the joint account is the one it goes to.
        ok(online(ana, house, "EditTransaction", expense(ana, house, 2_000_000, gift)))
        assertTrue(rows(luis, "transaction").any { it.path("id").asText() == gift.toString() })
        assertEquals(8_000_000 to 5_000_000, balance(luis, house).toInt() to balance(ana, wallet).toInt())
    }
}
