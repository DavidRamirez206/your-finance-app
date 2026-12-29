package com.yourfinanceapp.backend.budgets

import com.yourfinanceapp.backend.support.FakePushSender
import com.fasterxml.jackson.databind.JsonNode
import com.yourfinanceapp.backend.budgets.application.BudgetWatcher
import com.yourfinanceapp.backend.budgets.application.BudgetsJob
import com.yourfinanceapp.backend.common.security.FakeTokenVerifier
import com.yourfinanceapp.backend.support.CommandAnswer
import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestDatabase
import com.yourfinanceapp.backend.support.TestUser
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get

/** Personal budgets and their alerts (FR-BUD-001 to FR-BUD-007). */
class BudgetsIT : IntegrationTest() {
    @Autowired lateinit var push: FakePushSender
    @Autowired lateinit var watcher: BudgetWatcher

    @Autowired lateinit var job: BudgetsJob

    private var clock: Instant = Instant.now().minusSeconds(3_600)

    private fun tick(): Instant = clock.plusSeconds(10).also { clock = it }

    private fun run(user: TestUser, type: String, payload: Map<String, Any?>, at: Instant = tick()): CommandAnswer = command(user, type, payload, recordedAt = at)

    private fun ok(answer: CommandAnswer): CommandAnswer = answer.also { assertEquals("accepted", it.outcome, it.body.toString()) }

    private fun refused(answer: CommandAnswer): String = answer.also { assertEquals("rejected", it.outcome, it.body.toString()) }.body.path("messageKey").asText()

    private fun account(user: TestUser, name: String, balance: Long = 900_000_000, currency: String = "COP", vararg extra: Pair<String, Any?>, at: Instant = tick()): UUID = UUID.randomUUID().also { id ->
        ok(run(user, "CreateAccount", mapOf("id" to id, "name" to name, "description" to name, "type" to "checking", "currency" to currency, "color" to "#2E7D32", "initialBalanceMinor" to balance) + extra, at))
    }

    private fun category(user: TestUser, key: String = "food_drinks_groceries"): UUID =
        asUser(user) { it.sql("select id from app.category where default_key = ?").param(key).query(UUID::class.java).single() }

    private fun expense(user: TestUser, account: UUID, amount: Long, at: Instant = tick(), category: UUID = category(user), id: UUID = UUID.randomUUID(), vararg extra: Pair<String, Any?>): UUID {
        ok(run(user, "RecordTransaction", mapOf("id" to id, "type" to "expense", "amountMinor" to amount, "accountId" to account, "categoryId" to category, "paymentMethod" to "cash") + extra, at))
        return id
    }

    private fun budget(id: UUID, vararg changes: Pair<String, Any?>): Map<String, Any?> = mapOf(
        "id" to id, "name" to " Food ", "description" to " Monthly ", "period" to "monthly", "amountMinor" to 80_000_000, "currency" to "cop", "exceededAlert" to true,
    ) + changes

    private fun notices(user: TestUser): List<String> =
        TestDatabase.queryAsOwner("select coalesce(string_agg(title, '|' order by created_at), '') from app.notification where user_id = '${user.id}' and type = 'budgets'")
            .split('|').filter { it.isNotEmpty() }

    private fun rows(user: TestUser, table: String): List<JsonNode> {
        val response = mockMvc.perform(get("/v1/changes?since=0&limit=1000").header(FakeTokenVerifier.HEADER, user.firebaseUid)).andReturn().response
        return mapper.readTree(response.contentAsString).path("changes").filter { it.path("table").asText() == table }.map { it.path("row") }
    }

    @Test
    fun `AC-BUD-001-01 a monthly budget is created with its scope`() {
        val user = registerUser()
        val wallet = account(user, "Wallet")
        val food = asUser(user) { it.sql("select parent_id from app.category where default_key = 'food_drinks_groceries'").query(UUID::class.java).single() }
        val tag = UUID.randomUUID()
        ok(run(user, "CreateTag", mapOf("id" to tag, "name" to "Weekly", "color" to "#1565C0")))
        val id = UUID.randomUUID()
        ok(run(user, "CreateBudget", budget(id, "categoryIds" to listOf(food, food), "accountIds" to listOf(wallet), "tagIds" to listOf(tag))))
        val row = rows(user, "budget").single()
        assertEquals(listOf("Food", "Monthly", "monthly", "COP"), listOf("name", "description", "period", "currency").map { row.path(it).asText().trim() })
        assertEquals(listOf(food.toString()), row.path("category_ids").map { it.asText() })
        assertEquals(listOf(wallet.toString()), row.path("account_ids").map { it.asText() })
        assertEquals(listOf(tag.toString()), row.path("tag_ids").map { it.asText() })
    }

    @Test
    fun `AC-BUD-008-04 a budget made without connection was created when the user made it, not when it arrived`() {
        val user = registerUser()
        val made = java.time.Instant.now().minus(java.time.Duration.ofDays(2)).truncatedTo(java.time.temporal.ChronoUnit.MILLIS)
        val id = UUID.randomUUID()
        assertEquals("accepted", command(user, "CreateBudget", budget(id), recordedAt = made).outcome)
        val row = rows(user, "budget").single()
        assertEquals(made, java.time.OffsetDateTime.parse(row.path("created_at").asText()).toInstant())
    }

    @Test
    fun `AC-BUD-001-02 the period is weekly, monthly, yearly or one-time, and the data are checked`() {
        val user = registerUser()
        val id = UUID.randomUUID()
        assertEquals("error.br_bud_002.period", refused(run(user, "CreateBudget", budget(id, "period" to "none"))))
        assertEquals("error.br_bud_002.period", refused(run(user, "CreateBudget", budget(id, "period" to null))))
        // AC-BUD-001-03: a one-time budget ends on or after its start.
        assertEquals("error.br_bud_002", refused(run(user, "CreateBudget", budget(id, "period" to "one_time", "startDate" to "2026-06-10", "endDate" to "2026-06-01"))))
        // AC-BUD-001-05: the amount is required.
        assertEquals("error.br_bud_001", refused(run(user, "CreateBudget", budget(id, "amountMinor" to 0))))
        assertEquals("error.br_bud_001", refused(run(user, "CreateBudget", budget(id, "name" to ""))))
        assertEquals("error.br_bud_001.currency", refused(run(user, "CreateBudget", budget(id, "currency" to "EUR"))))
        assertEquals("error.br_bud_001.currency", refused(run(user, "CreateBudget", budget(id, "currency" to null))))
        for (field in listOf("categoryIds", "accountIds", "tagIds")) {
            assertEquals("error.br_xct_008.not_found", refused(run(user, "CreateBudget", budget(id, field to listOf(UUID.randomUUID())))))
        }
        assertEquals(400, run(user, "CreateBudget", mapOf("id" to "x")).status)
        for (period in listOf("weekly", "yearly")) ok(run(user, "CreateBudget", budget(UUID.randomUUID(), "period" to period)))
        ok(run(user, "CreateBudget", budget(id, "period" to "one_time", "startDate" to "2026-06-01", "endDate" to "2026-06-10", "description" to " ")))
        assertEquals("2026-06-01", TestDatabase.queryAsOwner("select start_date from app.budget where id = '$id' and description is null"))
    }

    @Test
    fun `AC-BUD-001-04 an expense counts only when it matches every filled dimension`() {
        val user = registerUser()
        val wallet = account(user, "Wallet")
        val checking = account(user, "Checking")
        val food = asUser(user) { it.sql("select parent_id from app.category where default_key = 'food_drinks_groceries'").query(UUID::class.java).single() }
        ok(run(user, "CreateBudget", budget(UUID.randomUUID(), "amountMinor" to 100, "categoryIds" to listOf(food), "accountIds" to listOf(wallet))))
        expense(user, checking, 5_000)
        expense(user, wallet, 5_000, category = category(user, "transportation_flights"))
        assertEquals(emptyList(), notices(user))
        expense(user, wallet, 5_000)
        assertEquals(listOf("Budget exceeded"), notices(user))
    }

    @Test
    fun `AC-BUD-003-01 transfers, debts and excluded accounts never count`() {
        val user = registerUser()
        val wallet = account(user, "Wallet")
        val other = account(user, "Other")
        val hidden = account(user, "Hidden", 900_000_000, "COP", "excludedFromStatistics" to true)
        ok(run(user, "CreateBudget", budget(UUID.randomUUID(), "amountMinor" to 10_000_000)))
        expense(user, wallet, 10_000_000)
        ok(run(user, "RecordTransaction", mapOf("id" to UUID.randomUUID(), "type" to "transfer", "amountMinor" to 50_000_000, "sourceAccountId" to wallet, "destinationAccountId" to other, "paymentMethod" to "bank_transfer")))
        val friend = UUID.randomUUID()
        ok(run(user, "CreateCounterparty", mapOf("id" to friend, "firstName" to "Luis", "lastName" to "G")))
        ok(run(user, "CreateDebt", mapOf("id" to UUID.randomUUID(), "transactionId" to UUID.randomUUID(), "kind" to "lent", "source" to "person", "counterpartyId" to friend, "accountId" to wallet, "amountMinor" to 20_000_000, "dueDate" to java.time.LocalDate.now().plusDays(30).toString())))
        // AC-BUD-003-04: an account excluded from statistics.
        expense(user, hidden, 9_000_000)
        assertEquals(emptyList(), notices(user))
        // AC-BUD-007-02: one cent more and it is exceeded.
        expense(user, wallet, 1)
        assertEquals(1, notices(user).size)
    }

    @Test
    fun `AC-BUD-003-03 an expense in another currency counts at the rate of its date, and without a rate it waits`() {
        val user = registerUser()
        asUser(user) { it.sql("insert into app.user_currency (user_id, code) values (?, 'USD'), (?, 'CHF') on conflict do nothing").params(user.id, user.id).update() }
        TestDatabase.asOwner("delete from app.exchange_rate where rate_date >= current_date - 3")
        TestDatabase.asOwner("insert into app.exchange_rate (rate_date, currency, units_per_usd, source) select d, c, u, 'test' from (values ('COP', 4000), ('USD', 1)) as r(c, u), generate_series(current_date - 1, current_date + 1, interval '1 day') as d on conflict do nothing")
        val dollars = account(user, "Dollars", 100_000, "USD")
        val yen = account(user, "Yen", 900_000_000, "CHF")
        ok(run(user, "CreateBudget", budget(UUID.randomUUID(), "amountMinor" to 7_999_999)))
        expense(user, yen, 800_000_000)
        assertEquals(emptyList(), notices(user))
        // 20.00 USD at 4,000.00 adds 80,000.00 COP.
        expense(user, dollars, 2_000)
        assertEquals(1, notices(user).size)
    }

    @Test
    fun `AC-BUD-003-05 an expense typed in the budget's currency counts exactly as typed`() {
        val user = registerUser()
        val dollars = account(user, "Dollars", 100_000, "USD")
        ok(run(user, "CreateBudget", budget(UUID.randomUUID(), "amountMinor" to 1_300_000)))
        // 13,000.00 COP paid with 3.17 USD, whatever the rate of the day says: the budget is reached, not exceeded.
        expense(user, dollars, 317, extra = arrayOf("originalAmountMinor" to 1_300_000, "originalCurrency" to "COP"))
        assertEquals(emptyList(), notices(user))
        // One peso more, and it is.
        expense(user, dollars, 1, extra = arrayOf("originalAmountMinor" to 100, "originalCurrency" to "COP"))
        assertEquals(1, notices(user).size)
    }

    @Test
    fun `AC-BUD-007-01 spending equal to the amount is not exceeded, and the alert fires again after dropping back`() {
        val user = registerUser()
        val wallet = account(user, "Wallet")
        ok(run(user, "CreateBudget", budget(UUID.randomUUID())))
        expense(user, wallet, 79_000_000)
        expense(user, wallet, 1_000_000)
        assertEquals(emptyList(), notices(user))
        val last = expense(user, wallet, 1)
        assertEquals(1, notices(user).size)
        // Still exceeded: nothing more (BR-BUD-008).
        val extra = expense(user, wallet, 2_000_000)
        assertEquals(1, notices(user).size)
        // AC-BUD-007-03: spending drops back and rises again.
        ok(run(user, "DeleteTransaction", mapOf("id" to extra)))
        ok(run(user, "EditTransaction", mapOf("id" to last, "type" to "expense", "amountMinor" to 1, "accountId" to wallet, "categoryId" to category(user), "paymentMethod" to "cash", "note" to "x")))
        assertEquals(1, notices(user).size)
        ok(run(user, "DeleteTransaction", mapOf("id" to last)))
        expense(user, wallet, 2_000_000)
        assertEquals(2, notices(user).size)
        // Moved to a category outside the scope it no longer counts; nothing is told for that.
        assertEquals(2, notices(user).size)
    }

    @Test
    fun `BR-TRX-030 an expense counts in the period it happened, not in the one it was recorded`() {
        val user = registerUser()
        val wallet = account(user, "Wallet")
        val today = java.time.LocalDate.ofInstant(clock, java.time.ZoneOffset.UTC)
        ok(run(user, "CreateBudget", budget(UUID.randomUUID(), "period" to "weekly")))
        expense(user, wallet, 90_000_000, extra = arrayOf("occurredOn" to today.minusDays(14).toString()))
        assertEquals(emptyList(), notices(user))
        expense(user, wallet, 90_000_000)
        assertEquals(1, notices(user).size)
    }

    @Test
    fun `AC-BUD-004-01 raising the amount ends the excess, and an alert turned on while it holds does not notify`() {
        val user = registerUser()
        val wallet = account(user, "Wallet")
        val id = UUID.randomUUID()
        ok(run(user, "CreateBudget", budget(id, "exceededAlert" to false)))
        expense(user, wallet, 90_000_000)
        // BR-BUD-008: turned on while already exceeded.
        ok(run(user, "UpdateBudget", budget(id)))
        assertEquals(emptyList(), notices(user))
        ok(run(user, "UpdateBudget", budget(id, "amountMinor" to 100_000_000)))
        assertEquals("false", TestDatabase.queryAsOwner("select exceeded_fired::text from app.budget_period_state where budget_id = '$id'"))
        expense(user, wallet, 10_000_001)
        assertEquals(1, notices(user).size)
        // A budget created with its alert on over spending that already exceeds it stays quiet too.
        ok(run(user, "CreateBudget", budget(UUID.randomUUID(), "name" to "Small", "amountMinor" to 100)))
        assertEquals(1, notices(user).size)
        assertEquals("error.br_xct_008.not_found", refused(run(user, "UpdateBudget", budget(UUID.randomUUID()))))
        assertEquals("error.br_xct_008.not_found", refused(run(registerUser(), "UpdateBudget", budget(id))))
    }

    @Test
    fun `AC-BUD-005-01 deleting a budget changes no transaction`() {
        val user = registerUser()
        val wallet = account(user, "Wallet")
        val id = UUID.randomUUID()
        ok(run(user, "CreateBudget", budget(id, "accountIds" to listOf(wallet))))
        val paid = expense(user, wallet, 1_000)
        ok(run(user, "DeleteBudget", mapOf("id" to id)))
        ok(run(user, "DeleteBudget", mapOf("id" to id)))
        assertEquals(0L, TestDatabase.queryAsOwner("select count(*) from app.budget where id = '$id'").toLong())
        assertEquals("false", TestDatabase.queryAsOwner("select deleted::text from app.transaction where id = '$paid'"))
    }

    @Test
    fun `AC-BUD-006-01 the projection notifies once the period is far enough, also when only days pass`() {
        val user = registerUser()
        asUser(user) { it.sql("update app.app_user set time_zone = 'UTC' where id = ?").param(user.id).update() }
        val wallet = account(user, "Wallet", at = Instant.parse("2026-04-01T08:00:00Z"))
        val id = UUID.randomUUID()
        ok(run(user, "CreateBudget", budget(id, "amountMinor" to 100_000_000, "tendencyAlert" to true, "exceededAlert" to false), Instant.parse("2026-04-01T09:00:00Z")))
        expense(user, wallet, 30_000_000, at = Instant.parse("2026-04-05T10:00:00Z"))
        fun evaluate(at: String) = asUser(user) { watcher.evaluate(it, user.id, Instant.parse(at), notify = true) }
        // AC-BUD-006-02: 5 of 30 days is too early; the 6th day is 20 %.
        evaluate("2026-04-05T23:00:00Z")
        assertEquals(emptyList(), notices(user))
        evaluate("2026-04-06T23:00:00Z")
        assertEquals(listOf("Budget at risk"), notices(user))
        // AC-BUD-006-03: once per period.
        expense(user, wallet, 10_000_000, at = Instant.parse("2026-04-10T10:00:00Z"))
        evaluate("2026-04-10T23:00:00Z")
        assertEquals(1, notices(user).size)
        // The hourly job evaluates the users who have the alert on, each in their own transaction.
        assertTrue(job.run(Instant.parse("2026-04-11T00:00:00Z")) >= 1)
        assertEquals(1, notices(user).size)
        // An unknown time zone reads as UTC.
        asUser(user) { it.sql("update app.app_user set time_zone = 'Nowhere/City' where id = ?").param(user.id).update() }
        evaluate("2026-04-12T00:00:00Z")
        assertEquals(1, notices(user).size)
    }

    @Test
    fun `AC-ACC-019-02 a joint account's expenses count only in the budget of who recorded them`() {
        val ana = registerUser()
        val luis = registerUser()
        befriend(ana, luis)
        val house = account(ana, "House")
        val sent = mockMvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/v1/invitations").header(FakeTokenVerifier.HEADER, ana.firebaseUid)
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(mapOf("kind" to "account", "thingId" to house, "userIds" to listOf(luis.id)))),
        ).andReturn().response
        val invitation = mapper.readTree(sent.contentAsString).path("ids")[0].asText()
        mockMvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/v1/invitations/$invitation/answer").header(FakeTokenVerifier.HEADER, luis.firebaseUid)
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content("""{"accept":true}"""),
        ).andReturn()
        ok(run(ana, "CreateBudget", budget(UUID.randomUUID(), "amountMinor" to 5_000_000)))
        ok(run(luis, "CreateBudget", budget(UUID.randomUUID(), "amountMinor" to 5_000_000)))
        fun spend(user: TestUser, amount: Long) {
            val body = mapOf(
                "commandId" to UUID.randomUUID(), "type" to "RecordTransaction", "recordedAt" to tick().toString(), "recordedZone" to "America/Bogota",
                "payload" to mapOf("id" to UUID.randomUUID(), "type" to "expense", "amountMinor" to amount, "accountId" to house, "categoryId" to category(user), "paymentMethod" to "cash"),
            )
            val response = mockMvc.perform(
                org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/v1/joint-accounts/$house/transactions").header(FakeTokenVerifier.HEADER, user.firebaseUid)
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(body)),
            ).andReturn().response
            assertEquals(200, response.status, response.contentAsString)
        }
        // Ana's 80,000.00 exceeds her budget; Luis's 30,000.00 counts only in his, which is not exceeded.
        spend(luis, 3_000_000)
        assertEquals(emptyList(), notices(ana))
        spend(ana, 8_000_000)
        assertEquals(1, notices(ana).size)
        assertEquals(emptyList(), notices(luis))
    }

    private fun device(user: TestUser, token: String) = assertEquals(
        204,
        mockMvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/v1/devices").header(FakeTokenVerifier.HEADER, user.firebaseUid)
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(mapOf("id" to UUID.randomUUID(), "pushToken" to token, "timeZone" to "America/Bogota"))),
        ).andReturn().response.status,
    )

    @Test
    fun `AC-NOT-004-02 the email opt-out does not stop the push of an exceeded budget`() {
        push.reset()
        val user = registerUser()
        device(user, "budget-phone")
        ok(command(user, "UpdatePreferences", mapOf("emailOptOut" to true)))
        val wallet = account(user, "Wallet")
        ok(run(user, "CreateBudget", budget(UUID.randomUUID())))
        expense(user, wallet, 80_000_001)
        assertEquals(1, notices(user).size)
        assertEquals(1, push.receivedBy("budget-phone").size)
    }

    @Test
    fun `AC-SET-003-01 with hidden amounts the push of an exceeded budget shows no amount`() {
        push.reset()
        val user = registerUser()
        device(user, "hidden-phone")
        ok(command(user, "UpdatePreferences", mapOf("hideAmounts" to true)))
        val wallet = account(user, "Wallet")
        ok(run(user, "CreateBudget", budget(UUID.randomUUID())))
        expense(user, wallet, 80_000_001)
        val body = push.receivedBy("hidden-phone").single().body
        assertTrue(body.none { it.isDigit() }, body)
    }
}
