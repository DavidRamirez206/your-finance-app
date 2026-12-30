package com.yourfinanceapp.backend.installments

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.yourfinanceapp.backend.common.security.FakeTokenVerifier
import com.yourfinanceapp.backend.support.CommandAnswer
import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestUser
import com.yourfinanceapp.rules.interest.PlanIds
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get

/** What a credit card already owed, put in installments (FR-ACC-038, BR-ACC-041, DEC-297). */
class CardDebtIT : IntegrationTest() {
    private data class Row(val due: String, val principal: Long, val interest: Long, val state: String) { val amount get() = principal + interest }

    private var clock: Instant = Instant.parse("2026-12-20T17:00:00Z")
    private fun tick(): Instant = clock.plusSeconds(60).also { clock = it }
    private fun run(user: TestUser, type: String, payload: Map<String, Any?>): CommandAnswer = command(user, type, payload, recordedAt = tick())
    private fun ok(answer: CommandAnswer) = answer.also { assertEquals("accepted", it.outcome, it.body.toString()) }
    private fun reason(answer: CommandAnswer): String = answer.also { assertEquals("rejected", it.outcome, it.body.toString()) }.body.path("messageKey").asText()

    private fun definition(id: UUID, name: String, type: String, balance: Long): Map<String, Any?> =
        mapOf("id" to id, "name" to name, "description" to "", "type" to type, "currency" to "COP", "color" to "#2E7D32", "initialBalanceMinor" to balance)
    private val terms = mapOf("creditLimitMinor" to 1_000_000_000L, "interestRate" to "2", "rateType" to "mv", "cashAdvanceRate" to "2.5", "cutoffDay" to 15, "paymentDay" to 5)

    private fun visa(user: TestUser, owed: Long, extra: Map<String, Any?> = emptyMap()): UUID = UUID.randomUUID().also { ok(run(user, "CreateAccount", definition(it, "Visa", "credit_card", -owed) + terms + extra)) }
    private fun checking(user: TestUser): UUID = UUID.randomUUID().also { ok(run(user, "CreateAccount", definition(it, "Checking", "checking", 5_000_000_00))) }

    private fun put(user: TestUser, card: UUID, amount: Long, vararg what: Pair<String, Any?>, id: UUID = UUID.randomUUID()) =
        run(user, "PutInInstallments", mapOf("id" to id, "accountId" to card, "amountMinor" to amount) + what)

    private fun buy(user: TestUser, card: UUID, amount: Long, installments: Int = 1, happened: String? = null): UUID = UUID.randomUUID().also { id ->
        val category = one(user, "select id::text from app.category where default_key = 'food_drinks_restaurant'")
        ok(run(user, "RecordTransaction", mapOf("id" to id, "type" to "expense", "amountMinor" to amount, "accountId" to card, "categoryId" to category, "note" to "Table", "paymentMethod" to "credit_card", "installments" to installments, "occurredOn" to happened)))
    }

    private fun one(user: TestUser, sql: String, vararg params: Any): String? = asUser(user) { it.sql(sql).params(*params).query(String::class.java).list().firstOrNull() }
    private fun balance(user: TestUser, account: UUID) = one(user, "select balance_minor::text from app.account where id = ?", account)!!.toLong()
    private fun rows(user: TestUser, plan: UUID): List<Row> = asUser(user) { db ->
        db.sql("select o.due_date::text, o.principal_minor, o.interest_minor, o.state from app.occurrence o join app.planned_payment p on p.id = o.planned_payment_id where p.installment_plan_id = ? order by o.due_date")
            .param(plan).query { rs, _ -> Row(rs.getString(1), rs.getLong(2), rs.getLong(3), rs.getString(4)) }.list()
    }
    private fun pay(user: TestUser, plan: UUID, from: UUID): CommandAnswer {
        val next = UUID.fromString(one(user, "select o.id::text from app.occurrence o join app.planned_payment p on p.id = o.planned_payment_id where p.installment_plan_id = ? and o.state = 'pending' order by o.due_date limit 1", plan))
        return ok(run(user, "ConfirmOccurrence", mapOf("occurrenceId" to next, "payingAccountId" to from, "transferId" to UUID.randomUUID(), "interestId" to UUID.randomUUID())))
    }
    private fun payment(plan: UUID) = UUID.fromString(PlanIds.payment(plan.toString()))
    private fun feed(user: TestUser): JsonNode = ObjectMapper().readTree(
        mockMvc.perform(get("/v1/changes?since=0&limit=1000").header(FakeTokenVerifier.HEADER, user.firebaseUid)).andReturn().response.contentAsString,
    )

    @Test
    fun `AC-ACC-038-01 from the last payment, and paid as any other installment`() {
        val user = registerUser()
        val card = visa(user, 449_129_25)
        val plan = UUID.randomUUID()
        ok(put(user, card, 449_129_25, "paidMinor" to 50_000_00, id = plan))
        assertEquals(List(10) { 50_000_00L }, rows(user, plan).map { it.amount })
        assertEquals("2027-01-05" to "2027-10-05", rows(user, plan).let { it.first().due to it.last().due })
        assertEquals(50_870_75, rows(user, plan).sumOf { it.interest })
        assertEquals(-449_129_25, balance(user, card))
        // Without a name it is that of the card, and follows it.
        assertEquals("Visa true 5000000", one(user, "select name || ' ' || name_auto || ' ' || amount_minor from app.planned_payment where id = ?", payment(plan)))
        val row = feed(user)["changes"].last { it["table"].asText() == "planned_payment" && it["row"]["id"].asText() == payment(plan).toString() }["row"]
        assertEquals("0.02 fixed_installment false", "${row["plan_rate"].asText().toBigDecimal().stripTrailingZeros().toPlainString()} ${row["plan_method"].asText()} ${row["plan_first_interest_free"].asBoolean()}")

        val from = checking(user)
        pay(user, plan, from)
        assertEquals(-449_129_25L + 41_017_41, balance(user, card))
        assertEquals(5_000_000_00L - 50_000_00, balance(user, from))
        // And ahead, like the rest of its plans.
        ok(run(user, "PrepayOccurrences", mapOf("plannedPaymentId" to payment(plan), "transactionId" to UUID.randomUUID(), "payingAccountId" to from, "amountMinor" to 100_000_00, "mode" to "fewer")))
        assertEquals(7, rows(user, plan).count { it.state == "pending" })
        assertEquals(17_790_50, 41_888_16 - rows(user, plan).filter { it.state == "pending" }.sumOf { it.interest })
    }

    @Test
    fun `AC-ACC-038-08 AC-ACC-038-09 AC-ACC-038-12 several debts, until nothing is left, and one taken back`() {
        val user = registerUser()
        val card = visa(user, 649_129_25)
        val laptop = UUID.randomUUID()
        val advance = UUID.randomUUID()
        ok(put(user, card, 449_129_25, "paidMinor" to 50_000_00, "name" to "  Laptop  ", id = laptop))
        ok(put(user, card, 100_000_00, "installments" to 36, "advance" to true, id = advance))
        assertEquals(listOf(4_245_16L, 52_825_59L), rows(user, advance).let { listOf(it.first().amount, it.sumOf { row -> row.interest }) })
        assertEquals("Laptop false", one(user, "select name || ' ' || name_auto from app.planned_payment where id = ?", payment(laptop)))
        assertEquals("error.br_acc_041.above_owed", reason(put(user, card, 100_000_01, "installments" to 4)))
        for (count in listOf(0, 61)) assertEquals("error.br_acc_041.installments", reason(put(user, card, 100_000_00, "installments" to count)))
        assertEquals("error.br_acc_041.installments", reason(put(user, card, 100_000_00)))
        assertEquals("error.br_acc_041.rate", reason(put(user, card, 100_000_00, "installments" to 4, "ratePercent" to "1.23456")))
        assertEquals("error.br_acc_040.only_interest", reason(put(user, card, 100_000_00, "paidMinor" to 2_000_00)))
        assertEquals("error.br_acc_040.one_payment", reason(put(user, card, 100_000_00, "paidMinor" to 300_000_00)))
        assertEquals("error.br_acc_041.already", reason(put(user, card, 100_000_00, "installments" to 4, id = advance)))
        assertEquals(-649_129_25, balance(user, card))

        ok(run(user, "TakeBackInstallments", mapOf("id" to advance)))
        assertEquals(emptyList(), rows(user, advance))
        assertTrue(feed(user).path("tombstones").any { it.path("id").asText() == payment(advance).toString() })
        // Owed without installments again: it can be said in another way.
        ok(put(user, card, 200_000_00, "installments" to 4))
        pay(user, laptop, checking(user))
        assertEquals("error.br_acc_041.paid", reason(run(user, "TakeBackInstallments", mapOf("id" to laptop))))
        assertEquals("BR-XCT-008", run(user, "TakeBackInstallments", mapOf("id" to advance)).ruleId)
        assertEquals("BR-XCT-008", run(registerUser(), "TakeBackInstallments", mapOf("id" to laptop)).ruleId)
    }

    @Test
    fun `AC-ACC-038-11 a purchase recorded in one installment`() {
        val user = registerUser()
        val card = visa(user, 0)
        val table = buy(user, card, 100_000_00)
        val free = buy(user, card, 60_000_00)
        ok(put(user, card, 100_000_00, "transactionId" to table, "installments" to 4))
        val plan = UUID.fromString(PlanIds.forTransaction(table.toString()))
        assertEquals(listOf(26_262_38L, 26_262_38L, 26_262_38L, 26_262_36L), rows(user, plan).map { it.amount })
        // It was bought after the cut of the 15th, so its first installment is not that of January.
        assertEquals("2027-02-05", rows(user, plan).first().due)
        assertEquals("4 false false 10000000", one(user, "select installments || ' ' || interest_free || ' ' || interest_in_one || ' ' || amount_minor from app.transaction where id = ?", table))
        assertEquals("Visa · Table true", one(user, "select name || ' ' || name_auto from app.planned_payment where id = ?", payment(plan)))
        assertEquals(-160_000_00, balance(user, card))
        assertEquals("error.br_acc_041.already", reason(put(user, card, 50_000_00, "transactionId" to table, "installments" to 2)))
        assertEquals("error.br_acc_041.above_owed", reason(put(user, card, 60_000_01, "transactionId" to free, "installments" to 2)))
        assertEquals("BR-XCT-008", put(user, card, 60_000_00, "transactionId" to UUID.randomUUID(), "installments" to 2).ruleId)

        ok(put(user, card, 60_000_00, "transactionId" to free, "installments" to 2, "ratePercent" to 0))
        assertEquals("2 true false", one(user, "select installments || ' ' || interest_free || ' ' || interest_in_one from app.transaction where id = ?", free))
        // A refund lowers it as that of any purchase in installments, and taking it back leaves it as it was bought.
        val refund = UUID.randomUUID()
        ok(run(user, "RefundExpense", mapOf("id" to refund, "expenseId" to table, "amountMinor" to 40_000_00)))
        assertEquals(60_000_00, rows(user, plan).sumOf { it.principal })
        ok(run(user, "TakeBackInstallments", mapOf("id" to plan)))
        assertEquals("1 false false", one(user, "select installments || ' ' || interest_free || ' ' || interest_in_one from app.transaction where id = ?", table))
        ok(put(user, card, 60_000_00, "transactionId" to table, "installments" to 1))
        assertEquals("1 false true", one(user, "select installments || ' ' || interest_free || ' ' || interest_in_one from app.transaction where id = ?", table))
        ok(run(user, "DeleteTransaction", mapOf("id" to refund)))
        assertEquals(listOf(61_200_00L), rows(user, plan).map { it.amount }, "the plan is not the one that the refund lowered")
    }

    @Test
    fun `BR-ACC-041 a purchase recorded later is of the day it happened`() {
        val user = registerUser()
        val card = visa(user, 0)
        // Recorded on December 20 and made on the 14th: it is in the statement of the 15th, paid on January 5.
        val table = buy(user, card, 90_000_00, happened = "2026-12-14")
        ok(put(user, card, 90_000_00, "transactionId" to table, "installments" to 3))
        assertEquals("2027-01-05", rows(user, UUID.fromString(PlanIds.forTransaction(table.toString()))).first().due)
        val chair = buy(user, card, 90_000_00)
        ok(put(user, card, 90_000_00, "transactionId" to chair, "installments" to 3))
        assertEquals("2027-02-05", rows(user, UUID.fromString(PlanIds.forTransaction(chair.toString()))).first().due)
    }

    @Test
    fun `AC-ACC-038-15 editing a purchase keeps its installments unless what they are made of changes`() {
        val user = registerUser()
        clock = Instant.parse("2026-10-16T17:00:00Z")
        val card = visa(user, 0)
        val table = buy(user, card, 100_000_00)
        clock = Instant.parse("2026-12-20T17:00:00Z")
        ok(put(user, card, 100_000_00, "transactionId" to table, "installments" to 4, "ratePercent" to "1.2"))
        val plan = UUID.fromString(PlanIds.forTransaction(table.toString()))
        val put = rows(user, plan)
        assertEquals("2027-01-05", put.first().due)
        val category = one(user, "select id::text from app.category where default_key = 'food_drinks_restaurant'")
        fun edit(amount: Long, note: String) = ok(run(user, "EditTransaction", mapOf("id" to table, "type" to "expense", "amountMinor" to amount, "accountId" to card, "categoryId" to category, "note" to note, "paymentMethod" to "credit_card", "installments" to 4)))
        edit(100_000_00, "Desk")
        assertEquals(put, rows(user, plan))
        assertEquals("Visa · Desk", one(user, "select name from app.planned_payment where id = ?", payment(plan)))
        edit(200_000_00, "Desk")
        assertEquals(200_000_00, rows(user, plan).sumOf { it.principal })
        assertEquals("2026-12-05", rows(user, plan).first().due, "calculated again as those of a purchase of its day")
    }

    @Test
    fun `AC-ACC-038-13 a card without transactions keeps its installments until its debt changes`() {
        val user = registerUser()
        val card = visa(user, 449_129_25)
        val plan = UUID.randomUUID()
        ok(put(user, card, 449_129_25, "paidMinor" to 50_000_00, id = plan))
        ok(run(user, "UpdateAccount", definition(card, "Gold", "credit_card", -449_129_25) + terms))
        assertEquals(10, rows(user, plan).size)
        ok(run(user, "UpdateAccount", definition(card, "Gold", "credit_card", -300_000_00) + terms))
        assertEquals(emptyList(), rows(user, plan))
        assertNull(one(user, "select id::text from app.installment_plan where id = ?", plan))
        ok(put(user, card, 300_000_00, "installments" to 3, id = plan))
        ok(run(user, "DeleteAccount", mapOf("id" to card)))
        assertNull(one(user, "select id::text from app.installment_plan where id = ?", plan))
    }

    @Test
    fun `BR-ACC-041 only the owner of an enabled credit card`() {
        val user = registerUser()
        val card = visa(user, 100_000_00)
        assertEquals("error.br_acc_041.credit_card_only", reason(put(user, checking(user), 100_00, "installments" to 2)))
        assertEquals("BR-XCT-008", put(registerUser(), card, 100_00, "installments" to 2).ruleId)
        assertEquals("BR-XCT-008", put(user, UUID.randomUUID(), 100_00, "installments" to 2).ruleId)
        val empty = visa(user, 0, mapOf("name" to "Empty"))
        assertEquals("error.br_acc_041.above_owed", reason(put(user, empty, 100_00, "installments" to 2)))
        ok(run(user, "DisableAccount", mapOf("id" to empty)))
        assertEquals("BR-ACC-026", put(user, empty, 100_00, "installments" to 2).ruleId)
    }

    @Test
    fun `AC-ACC-033-06 what a card already owed is charged again too`() {
        val user = registerUser()
        val card = visa(user, 900_000_00)
        ok(run(user, "SetCardCharging", mapOf("id" to card, "method" to "constant_principal")))
        val plan = UUID.randomUUID()
        ok(put(user, card, 900_000_00, "paidMinor" to 120_000_00, id = plan))
        assertEquals(listOf(118_000_00L, 116_000_00L), rows(user, plan).take(2).map { it.amount })
        ok(run(user, "SetCardCharging", mapOf("id" to card, "method" to "fixed_installment", "pendingToo" to true)))
        assertEquals(List(8) { 110_263_89L } + 110_263_92, rows(user, plan).map { it.amount })
    }
}
