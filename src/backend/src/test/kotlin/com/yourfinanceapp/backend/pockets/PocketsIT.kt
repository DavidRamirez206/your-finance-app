package com.yourfinanceapp.backend.pockets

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
import kotlin.test.assertTrue
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post

/** Pockets inside an account (DEC-253: FR-ACC-027, FR-ACC-028, BR-ACC-032) and goals that save in one (BR-GOL-009). */
class PocketsIT : IntegrationTest() {
    private var clock: Instant = Instant.now().minusSeconds(3_600)

    private fun run(user: TestUser, type: String, payload: Map<String, Any?>): CommandAnswer = command(user, type, payload, recordedAt = clock.plusSeconds(10).also { clock = it })
    private fun ok(answer: CommandAnswer): CommandAnswer = answer.also { assertEquals("accepted", it.outcome, it.body.toString()) }
    private fun refused(answer: CommandAnswer): String = answer.also { assertEquals("rejected", it.outcome, it.body.toString()) }.body.path("messageKey").asText()

    private fun data(id: UUID, type: String, balance: Long, currency: String = "COP") =
        mapOf("id" to id, "name" to "Nequi ${id.toString().take(6)}", "description" to "", "type" to type, "currency" to currency, "color" to "#2E7D32", "initialBalanceMinor" to balance)
    private fun account(user: TestUser, balance: Long = 50_000_000, type: String = "savings"): UUID = UUID.randomUUID().also { ok(run(user, "CreateAccount", data(it, type, balance))) }

    private fun data(id: UUID, account: UUID, name: String) = mapOf("id" to id, "accountId" to account, "name" to name, "color" to "#1565C0", "icon" to "nav_goals")
    private fun pocket(user: TestUser, account: UUID, name: String = "Trip", holds: Long = 0): UUID = UUID.randomUUID().also {
        ok(run(user, "CreatePocket", data(it, account, name)))
        if (holds > 0) ok(move(user, it, holds))
    }
    private fun move(user: TestUser, pocket: UUID, delta: Long) = run(user, "MovePocketMoney", mapOf("id" to UUID.randomUUID(), "pocketId" to pocket, "deltaMinor" to delta))

    private fun category(user: TestUser, key: String = "food_drinks_groceries"): UUID = asUser(user) { it.sql("select id from app.category where default_key = ?").param(key).query(UUID::class.java).single() }
    private fun transaction(user: TestUser, account: UUID, amount: Long, id: UUID = UUID.randomUUID(), type: String = "expense") = mapOf(
        "id" to id, "type" to type, "amountMinor" to amount, "accountId" to account, "categoryId" to category(user, if (type == "income") "income_salary" else "food_drinks_groceries"), "paymentMethod" to "cash")

    private fun balance(account: UUID) = TestDatabase.queryAsOwner("select balance_minor from app.account where id = '$account'").toLong()
    private fun changes(user: TestUser): JsonNode = mapper.readTree(mockMvc.perform(get("/v1/changes?since=0&limit=1000").header(FakeTokenVerifier.HEADER, user.firebaseUid)).andReturn().response.contentAsString)
    private fun rows(user: TestUser, table: String): List<JsonNode> = changes(user).path("changes").filter { it.path("table").asText() == table }.map { it.path("row") }

    @Test
    fun `AC-ACC-027-01 a pocket reaches every device, is changed and removed, and its money is available again`() {
        val ana = registerUser(); val luis = registerUser()
        val nequi = account(ana)
        val trip = pocket(ana, nequi, holds = 20_000_000)
        ok(run(ana, "UpdatePocket", data(trip, nequi, "Beach") + ("color" to "#00897b")))
        val row = rows(ana, "pocket").single()
        assertEquals(listOf("Beach", "#00897B", "nav_goals", "20000000", nequi.toString()), listOf("name", "color", "icon", "amount_minor", "account_id").map { row.path(it).asText() })
        assertEquals("error.br_acc_032.in_pockets", refused(run(ana, "RecordTransaction", transaction(ana, nequi, 30_000_001))))
        // Nobody else sees it nor touches it.
        assertTrue(rows(luis, "pocket").isEmpty())
        for (type in listOf("UpdatePocket", "DeletePocket")) assertEquals("error.br_xct_008.not_found", refused(run(luis, type, data(trip, nequi, "Mine"))))
        assertEquals("error.br_xct_008.not_found", refused(run(luis, "CreatePocket", data(UUID.randomUUID(), nequi, "Mine"))))
        assertEquals("error.br_xct_008.not_found", refused(move(luis, trip, -1)))
        // AC-ACC-027-06: what it holds goes back to the account first.
        assertEquals("error.br_acc_032.not_empty", refused(run(ana, "DeletePocket", mapOf("id" to trip, "onlyEmpty" to true))))
        ok(move(ana, trip, -20_000_000))
        ok(run(ana, "DeletePocket", mapOf("id" to trip, "onlyEmpty" to true)))
        assertTrue(changes(ana).path("tombstones").any { it.path("id").asText() == trip.toString() })
        ok(run(ana, "RecordTransaction", transaction(ana, nequi, 50_000_000)))
    }

    @Test
    fun `DEC-294 an app that has not been updated still deletes a pocket with money, and its other changes go up`() {
        val ana = registerUser()
        val nequi = account(ana)
        val trip = pocket(ana, nequi, holds = 20_000_000)
        ok(run(ana, "DeletePocket", mapOf("id" to trip)))
        assertEquals(50_000_000, balance(nequi))
        ok(run(ana, "RecordTransaction", transaction(ana, nequi, 50_000_000)))
        assertEquals(0, balance(nequi))
    }

    @Test
    fun `AC-ACC-027-02 only general, cash, checking and savings accounts of one person have pockets, up to 10`() {
        val ana = registerUser(); val luis = registerUser(); befriend(ana, luis)
        assertEquals("error.br_acc_032.type", refused(run(ana, "CreatePocket", data(UUID.randomUUID(), account(ana, type = "investment"), "Trip"))))
        pocket(ana, account(ana, type = "general"), holds = 1_000_000)
        val nequi = account(ana)
        repeat(10) { pocket(ana, nequi, "Pocket $it") }
        assertEquals("error.br_acc_032.too_many", refused(run(ana, "CreatePocket", data(UUID.randomUUID(), nequi, "One more"))))
        fun invite(account: UUID) = mockMvc.perform(post("/v1/invitations").header(FakeTokenVerifier.HEADER, ana.firebaseUid).contentType(MediaType.APPLICATION_JSON)
            .content(mapper.writeValueAsString(mapOf("kind" to "account", "thingId" to account, "userIds" to listOf(luis.id))))).andReturn().response
        val shared = invite(nequi)
        assertEquals(true, shared.contentAsString.contains("pockets"), shared.contentAsString)
        val house = account(ana)
        assertEquals(201, invite(house).status)
        val id = mapper.readTree(changes(ana).toString()).path("changes").first { it.path("table").asText() == "invitation" }.path("row").path("id").asText()
        mockMvc.perform(post("/v1/invitations/$id/answer").header(FakeTokenVerifier.HEADER, luis.firebaseUid).contentType(MediaType.APPLICATION_JSON).content("""{"accept":true}"""))
        assertEquals("error.br_acc_032.joint", refused(run(ana, "CreatePocket", data(UUID.randomUUID(), house, "Trip"))))
    }

    @Test
    fun `AC-ACC-027-03 a pocket has a name of its own in its account, a color and an icon`() {
        val ana = registerUser(); val nequi = account(ana)
        pocket(ana, nequi)
        assertEquals("error.br_acc_032.duplicate", refused(run(ana, "CreatePocket", data(UUID.randomUUID(), nequi, "trip"))))
        assertEquals("error.br_acc_032.color", refused(run(ana, "CreatePocket", data(UUID.randomUUID(), nequi, "Rent") + ("color" to "blue"))))
        assertEquals("error.br_acc_032.icon", refused(run(ana, "CreatePocket", data(UUID.randomUUID(), nequi, "Rent") + ("icon" to "none"))))
        assertEquals("error.br_xct_008.not_found", refused(run(ana, "CreatePocket", data(UUID.randomUUID(), nequi, "Rent") - "accountId")))
        pocket(ana, account(ana), "Trip")
    }

    @Test
    fun `AC-ACC-028-01 and AC-ACC-028-02 money goes in and out with its history, and the balance does not change`() {
        val ana = registerUser(); val nequi = account(ana); val trip = pocket(ana, nequi)
        assertEquals("error.br_acc_032.not_available", refused(move(ana, trip, 50_000_001)))
        ok(move(ana, trip, 20_000_000))
        assertEquals("error.br_acc_032.not_available", refused(move(ana, pocket(ana, nequi, "Rent"), 30_000_001)))
        ok(move(ana, trip, -5_000_000))
        assertEquals("error.br_acc_032.not_in_pocket", refused(move(ana, trip, -15_000_001)))
        assertEquals("error.br_trx_001", refused(move(ana, trip, 0)).take(16))
        assertEquals("rejected", move(ana, trip, Long.MIN_VALUE).outcome)
        assertEquals(50_000_000, balance(nequi))
        assertEquals(listOf("20000000 20000000", "-5000000 15000000"), rows(ana, "pocket_move").map { "${it.path("delta_minor").asText()} ${it.path("amount_after_minor").asText()}" })
        assertTrue(rows(ana, "transaction").isEmpty())
    }

    @Test
    fun `AC-ACC-028-03 what a pocket holds is not spent, transferred nor left without support by a change`() {
        val ana = registerUser(); val nequi = account(ana, 0); val cash = account(ana, 0, "cash")
        val salary = UUID.randomUUID()
        ok(run(ana, "RecordTransaction", transaction(ana, nequi, 50_000_000, salary, "income")))
        val trip = pocket(ana, nequi, holds = 20_000_000)
        val transfer = mapOf("id" to UUID.randomUUID(), "type" to "transfer", "amountMinor" to 30_000_001, "sourceAccountId" to nequi, "destinationAccountId" to cash, "paymentMethod" to "bank_transfer")
        val answer = run(ana, "RecordTransaction", transfer)
        assertEquals("error.br_acc_032.in_pockets", refused(answer))
        assertEquals("error.br_acc_004", refused(run(ana, "RecordTransaction", transfer + ("amountMinor" to 50_000_001))))
        assertEquals("error.br_acc_032.in_pockets", refused(run(ana, "EditTransaction", transaction(ana, nequi, 19_999_999, salary, "income"))))
        assertEquals("error.br_acc_032.in_pockets", refused(run(ana, "DeleteTransaction", mapOf("id" to salary))))
        ok(run(ana, "EditTransaction", transaction(ana, nequi, 20_000_000, salary, "income")))
        ok(move(ana, trip, -20_000_000))
        ok(run(ana, "DeleteTransaction", mapOf("id" to salary)))
    }

    @Test
    fun `AC-ACC-027-05 the account keeps what its pockets need, and they go with it`() {
        val ana = registerUser(); val nequi = account(ana); val trip = pocket(ana, nequi, holds = 20_000_000)
        asUser(ana) { it.sql("insert into app.user_currency (user_id, code) values (?, 'EUR')").param(ana.id).update() }
        fun update(type: String = "savings", balance: Long = 50_000_000, currency: String = "COP") = run(ana, "UpdateAccount", data(nequi, type, balance, currency))
        assertEquals("error.br_acc_032.type", refused(update("investment")))
        assertEquals("error.br_acc_032.currency", refused(update(currency = "EUR")))
        assertEquals("error.br_acc_032.in_pockets", refused(update(balance = 19_999_999)))
        ok(update("checking", 20_000_000))
        ok(run(ana, "DeleteAccount", mapOf("id" to nequi)))
        assertTrue(changes(ana).path("tombstones").any { it.path("id").asText() == trip.toString() })
    }

    @Test
    fun `AC-GOL-001-06 a goal saves in a pocket and is told when it is reached`() {
        val ana = registerUser(); val nequi = account(ana); val other = account(ana)
        val trip = pocket(ana, nequi)
        fun goal(id: UUID, accounts: List<UUID> = emptyList(), pockets: List<UUID>? = null) = mapOf("id" to id, "name" to "Goal ${id.toString().take(5)}", "targetMinor" to 20_000_000, "currency" to "COP",
            "desiredDate" to LocalDate.now().plusDays(90).toString(), "color" to "#2E7D32", "icon" to "nav_goals", "manualSavedMinor" to 5, "accountIds" to accounts) + if (pockets == null) emptyMap() else mapOf("pocketIds" to pockets)
        fun told() = TestDatabase.queryAsOwner("select coalesce(string_agg(title, '|' order by created_at), '') from app.notification where user_id = '${ana.id}' and type = 'goals'")
        val beach = UUID.randomUUID()
        assertEquals("error.br_gol_009.account_linked", refused(run(ana, "CreateGoal", goal(beach, listOf(nequi), listOf(trip)))))
        ok(run(ana, "CreateGoal", goal(beach, pockets = listOf(trip))))
        assertEquals(listOf(trip.toString()), rows(ana, "goal").single().path("pocket_ids").map { it.asText() })
        assertEquals("error.br_gol_009.linked", refused(run(ana, "CreateGoal", goal(UUID.randomUUID(), pockets = listOf(trip)))))
        assertEquals("error.br_gol_009.pocket_linked", refused(run(ana, "CreateGoal", goal(UUID.randomUUID(), listOf(nequi)))))
        assertEquals("error.br_xct_008.not_found", refused(run(ana, "CreateGoal", goal(UUID.randomUUID(), pockets = listOf(UUID.randomUUID())))))
        assertEquals("error.br_acc_032.goal", refused(run(ana, "DeletePocket", mapOf("id" to trip))))
        assertEquals("error.br_acc_009", refused(run(ana, "DeleteAccount", mapOf("id" to nequi))).take(16))
        // An older version of the app does not know the pockets, and leaves them.
        ok(run(ana, "UpdateGoal", goal(beach)))
        ok(move(ana, trip, 9_999_999))
        assertEquals("", told())
        ok(move(ana, trip, 10_000_000))
        assertEquals("Halfway there", told())
        ok(move(ana, trip, 1))
        assertEquals("Halfway there|Goal reached", told())
        ok(run(ana, "UpdateGoal", goal(beach, listOf(other), emptyList())))
        ok(run(ana, "CreateGoal", goal(UUID.randomUUID(), listOf(nequi))))
        ok(move(ana, trip, -20_000_000))
        ok(run(ana, "DeletePocket", mapOf("id" to trip)))
    }

    @Test
    fun `AC-ACC-028-05 money already in a pocket is not taken back when a repayment is rejected`() {
        val ana = registerUser(); val luis = registerUser(); befriend(ana, luis)
        val nequi = account(ana, 20_000_000); val bank = account(luis)
        val debt = UUID.randomUUID(); val contact = UUID.randomUUID()
        ok(run(ana, "CreateCounterparty", mapOf("id" to contact, "firstName" to "Luis", "lastName" to "G", "linkedUserId" to luis.id)))
        TestDatabase.asOwner("update app.counterparty set linked_user_id = '${luis.id}' where id = '$contact'")
        ok(run(ana, "CreateDebt", mapOf("id" to debt, "transactionId" to UUID.randomUUID(), "kind" to "lent", "counterpartyId" to contact, "accountId" to nequi, "amountMinor" to 20_000_000,
            "dueDate" to LocalDate.now().plusDays(30).toString(), "linked" to true)))
        val link = TestDatabase.queryAsOwner("select id from app.debt_link where lender_id = '${ana.id}'")
        ok(run(luis, "AnswerLinkedDebt", mapOf("linkId" to link, "accept" to true, "accountId" to bank, "debtId" to UUID.randomUUID(), "transactionId" to UUID.randomUUID())))
        ok(run(ana, "AddDebtRecord", mapOf("id" to UUID.randomUUID(), "debtId" to debt, "transactionId" to UUID.randomUUID(), "action" to "repay", "accountId" to nequi, "amountMinor" to 5_000_000)))
        pocket(ana, nequi, holds = 5_000_000)
        val event = TestDatabase.queryAsOwner("select id from app.debt_link_event where link_id = '$link'")
        ok(run(luis, "AnswerLinkedRepayment", mapOf("eventId" to event, "confirm" to false)))
        assertEquals(5_000_000, balance(nequi))
        assertEquals("20000000", TestDatabase.queryAsOwner("select outstanding_minor from app.debt where id = '$debt'"))
        assertEquals("1", TestDatabase.queryAsOwner("select count(*) from app.transaction where user_id = '${ana.id}' and rejected_repayment"))
    }

    private fun saver(user: TestUser, account: UUID, percent: Any, name: String = "Trip"): UUID =
        UUID.randomUUID().also { ok(run(user, "CreatePocket", data(it, account, name) + ("incomePercent" to percent))) }
    private fun held(pocket: UUID) = TestDatabase.queryAsOwner("select amount_minor from app.pocket where id = '$pocket'").toLong()

    @Test
    fun `AC-ACC-031-01 a new income leaves its part in the pockets, and nothing else does`() {
        val ana = registerUser(); val nequi = account(ana, 0); val other = account(ana)
        val trip = saver(ana, nequi, 10); val rent = saver(ana, nequi, "33.33", "Rent"); val still = pocket(ana, nequi, "Still")
        val salary = UUID.randomUUID()
        ok(run(ana, "RecordTransaction", transaction(ana, nequi, 100_000_000, salary, "income")))
        assertEquals(listOf(10_000_000L, 33_330_000L, 0L, 100_000_000L), listOf(held(trip), held(rent), held(still), balance(nequi)))
        val move = rows(ana, "pocket_move").single { it.path("pocket_id").asText() == trip.toString() }
        assertEquals(listOf(salary.toString(), "10.00", "10000000"), listOf(move.path("transaction_id").asText(), move.path("income_percent").asText().let { java.math.BigDecimal(it).setScale(2).toString() }, move.path("delta_minor").asText()))
        assertEquals(com.yourfinanceapp.rules.account.Pockets.moveId(salary.toString(), trip.toString(), 0), move.path("id").asText())
        // A transfer that arrives is not an income, nor is an expense.
        ok(run(ana, "RecordTransaction", mapOf("id" to UUID.randomUUID(), "type" to "transfer", "amountMinor" to 1_000_000, "sourceAccountId" to other, "destinationAccountId" to nequi, "paymentMethod" to "bank_transfer")))
        ok(run(ana, "RecordTransaction", transaction(ana, nequi, 1_000)))
        assertEquals(10_000_000L to 33_330_000L, held(trip) to held(rent))
        // What it set aside is not spent.
        assertEquals("error.br_acc_032.in_pockets", refused(run(ana, "RecordTransaction", transaction(ana, nequi, 60_000_000))))
    }

    @Test
    fun `AC-ACC-031-02 the percentage is valid, adds up to 100 at most, and stays when an older app does not send it`() {
        val ana = registerUser(); val nequi = account(ana, 0)
        val trip = saver(ana, nequi, 60)
        for (wrong in listOf(-1, 101, "0.001")) assertEquals("error.br_acc_035.percent", refused(run(ana, "CreatePocket", data(UUID.randomUUID(), nequi, "Rent") + ("incomePercent" to wrong))))
        assertEquals("error.br_acc_035.total", refused(run(ana, "CreatePocket", data(UUID.randomUUID(), nequi, "Rent") + ("incomePercent" to "40.01"))))
        saver(ana, nequi, 40, "Rent")
        fun stored() = TestDatabase.queryAsOwner("select coalesce(income_percent::text, 'none') from app.pocket where id = '$trip'")
        ok(run(ana, "UpdatePocket", data(trip, nequi, "Beach")))
        assertEquals("60.00", stored())
        ok(run(ana, "UpdatePocket", data(trip, nequi, "Beach") + ("incomePercent" to 0)))
        assertEquals("none", stored())
        ok(run(ana, "RecordTransaction", transaction(ana, nequi, 1_000, type = "income")))
        assertEquals(0L, held(trip))
    }

    @Test
    fun `AC-ACC-031-03 correcting or deleting the income corrects what it left in the pocket`() {
        val ana = registerUser(); val nequi = account(ana, 0); val cash = account(ana, 0)
        val before = UUID.randomUUID()
        ok(run(ana, "RecordTransaction", transaction(ana, nequi, 100_000, before, "income")))
        val trip = saver(ana, nequi, 10)
        // One from before the pocket took its part is not shared when it is corrected.
        ok(run(ana, "EditTransaction", transaction(ana, nequi, 200_000, before, "income")))
        assertEquals(0L, held(trip))
        val salary = UUID.randomUUID()
        ok(run(ana, "RecordTransaction", transaction(ana, nequi, 100_000, salary, "income")))
        // It keeps the percentage it was shared with.
        ok(run(ana, "UpdatePocket", data(trip, nequi, "Trip") + ("incomePercent" to 50)))
        ok(run(ana, "EditTransaction", transaction(ana, nequi, 300_000, salary, "income")))
        assertEquals(30_000L, held(trip))
        ok(run(ana, "EditTransaction", transaction(ana, nequi, 50_000, salary, "income")))
        assertEquals(5_000L, held(trip))
        // In another account it is no longer an income of this one.
        ok(run(ana, "EditTransaction", transaction(ana, cash, 50_000, salary, "income")))
        assertEquals(0L to 200_000L, held(trip) to balance(nequi))
        ok(run(ana, "EditTransaction", transaction(ana, nequi, 50_000, salary, "income")))
        assertEquals(5_000L, held(trip))
        ok(run(ana, "EditTransaction", transaction(ana, nequi, 50_000, salary, "expense")))
        assertEquals(0L, held(trip))
        ok(run(ana, "EditTransaction", transaction(ana, nequi, 50_000, salary, "income")))
        ok(move(ana, trip, -2_000))
        ok(run(ana, "DeleteTransaction", mapOf("id" to salary)))
        assertEquals(0L to 200_000L, held(trip) to balance(nequi))
        assertEquals("0", TestDatabase.queryAsOwner("select sum(delta_minor) from app.pocket_move where pocket_id = '$trip'"))
    }
}
