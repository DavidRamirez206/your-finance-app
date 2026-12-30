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
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get

/** Other installments for what a credit card has in them (FR-ACC-039, BR-ACC-042, DEC-298). */
class CardPlansIT : IntegrationTest() {
    private data class Row(val due: String, val principal: Long, val interest: Long, val state: String) { val amount get() = principal + interest }

    private var clock: Instant = Instant.parse("2026-10-10T17:00:00Z")
    private fun tick(): Instant = clock.plusSeconds(60).also { clock = it }
    private fun on(day: String) { clock = Instant.parse("${day}T17:00:00Z") }
    private fun run(user: TestUser, type: String, payload: Map<String, Any?>): CommandAnswer = command(user, type, payload, recordedAt = tick())
    private fun ok(answer: CommandAnswer) = answer.also { assertEquals("accepted", it.outcome, it.body.toString()) }
    private fun reason(answer: CommandAnswer): String = answer.also { assertEquals("rejected", it.outcome, it.body.toString()) }.body.path("messageKey").asText()

    private fun account(user: TestUser, name: String, type: String, balance: Long, vararg extra: Pair<String, Any?>): UUID = UUID.randomUUID().also {
        ok(run(user, "CreateAccount", mapOf("id" to it, "name" to name, "description" to "", "type" to type, "currency" to "COP", "color" to "#2E7D32", "initialBalanceMinor" to balance) + extra))
    }
    private fun visa(user: TestUser, owed: Long = 0): UUID =
        account(user, "Visa", "credit_card", -owed, "creditLimitMinor" to 1_000_000_000L, "interestRate" to "2", "rateType" to "mv", "cashAdvanceRate" to "2.5", "cutoffDay" to 15, "paymentDay" to 5)

    private fun buy(user: TestUser, card: UUID, amount: Long, installments: Int, free: Boolean = false): UUID = UUID.randomUUID().also { id ->
        val category = one(user, "select id::text from app.category where default_key = 'food_drinks_restaurant'")
        ok(run(user, "RecordTransaction", mapOf("id" to id, "type" to "expense", "amountMinor" to amount, "accountId" to card, "categoryId" to category, "note" to "Laptop", "paymentMethod" to "credit_card", "installments" to installments, "interestFree" to free)))
    }
    /** With interest unless [rate] is 0: that of the plan, or of the card when it has none, or [rate]. */
    private fun change(user: TestUser, plan: UUID, installments: Int, rate: String? = null) =
        run(user, "ChangeInstallments", mapOf("id" to plan, "installments" to installments, "interest" to (rate != "0"), "ratePercent" to rate?.takeIf { it != "0" }))

    private fun one(user: TestUser, sql: String, vararg params: Any): String? = asUser(user) { it.sql(sql).params(*params).query(String::class.java).list().firstOrNull() }
    private fun balance(user: TestUser, account: UUID) = one(user, "select balance_minor::text from app.account where id = ?", account)!!.toLong()
    private fun says(user: TestUser, purchase: UUID) = one(user, "select installments || ' ' || interest_free || ' ' || interest_in_one from app.transaction where id = ?", purchase)
    private fun rows(user: TestUser, plan: UUID): List<Row> = asUser(user) { db ->
        db.sql("select o.due_date::text, o.principal_minor, o.interest_minor, o.state from app.occurrence o join app.planned_payment p on p.id = o.planned_payment_id where p.installment_plan_id = ? order by o.due_date")
            .param(plan).query { rs, _ -> Row(rs.getString(1), rs.getLong(2), rs.getLong(3), rs.getString(4)) }.list()
    }
    private fun left(user: TestUser, plan: UUID) = rows(user, plan).filter { it.state == "pending" }
    private fun pay(user: TestUser, plan: UUID, from: UUID) {
        val next = UUID.fromString(one(user, "select o.id::text from app.occurrence o join app.planned_payment p on p.id = o.planned_payment_id where p.installment_plan_id = ? and o.state = 'pending' order by o.due_date limit 1", plan))
        ok(run(user, "ConfirmOccurrence", mapOf("occurrenceId" to next, "payingAccountId" to from, "transferId" to UUID.randomUUID(), "interestId" to UUID.randomUUID())))
    }
    private fun planOf(purchase: UUID) = UUID.fromString(PlanIds.forTransaction(purchase.toString()))
    private fun payment(plan: UUID) = UUID.fromString(PlanIds.payment(plan.toString()))
    private fun planned(user: TestUser, plan: UUID): JsonNode = ObjectMapper().readTree(
        mockMvc.perform(get("/v1/changes?since=0&limit=1000").header(FakeTokenVerifier.HEADER, user.firebaseUid)).andReturn().response.contentAsString,
    )["changes"].last { it["table"].asText() == "planned_payment" && it["row"]["id"].asText() == payment(plan).toString() }["row"]

    /** The laptop of the specification: 528,767.06 in 12 of 50,000.00, with the first [paid] of them paid when they fall due. */
    private fun laptop(user: TestUser, card: UUID, from: UUID, day: String = "2026-10-10", paid: List<String> = listOf("2026-11-05", "2026-12-05")): UUID {
        on(day)
        val purchase = buy(user, card, 528_767_06, 12)
        paid.forEach { on(it); pay(user, planOf(purchase), from) }
        return purchase
    }

    @Test
    fun `AC-ACC-039-01 AC-ACC-039-16 more installments, with their numbers and what the phones receive`() {
        val user = registerUser()
        val card = visa(user)
        val from = account(user, "Checking", "checking", 5_000_000_00)
        val purchase = laptop(user, card, from)
        val plan = planOf(purchase)
        on("2026-12-14")
        assertEquals(20, ok(change(user, plan, 20)).body["result"]["installments"].asInt())
        val left = left(user, plan)
        assertEquals(List(19) { 27_467_27L } + 27_467_29, left.map { it.amount })
        assertEquals("2027-01-05" to "2028-08-05", left.first().due to left.last().due)
        assertEquals(100_216_17, left.sumOf { it.interest })
        assertEquals(-449_129_25, balance(user, card))
        assertEquals("12 false false", says(user, purchase), "with two paid it keeps what it was recorded in")
        assertEquals("22 active", one(user, "select installments || ' ' || status from app.installment_plan where id = ?", plan))
        assertEquals("1,2,3,22", one(user, "select string_agg(number::text, ',' order by number) from app.installment where plan_id = ? and number in (1, 2, 3, 22)", plan))
        assertEquals(27_467_27, planned(user, plan)["amount_minor"].asLong())
        // One by one, they are paid as before.
        on("2026-12-15")
        pay(user, plan, from)
        assertEquals(19, left(user, plan).size)
        assertEquals(-449_129_25 + left.first().principal, balance(user, card))
    }

    @Test
    fun `AC-ACC-039-03 AC-ACC-039-10 what was charged or is overdue stays`() {
        val user = registerUser()
        val card = visa(user)
        val from = account(user, "Checking", "checking", 5_000_000_00)
        val plan = planOf(laptop(user, card, from))
        on("2026-12-20")
        ok(change(user, plan, 20))
        assertEquals(listOf(50_000_00L) + List(19) { 24_958_78L } + 24_958_80, left(user, plan).map { it.amount })
        assertEquals(listOf("2027-01-05", "2027-02-05"), left(user, plan).take(2).map { it.due })

        // Someone who only paid that of November, and did it late.
        val other = registerUser()
        val late = planOf(laptop(other, visa(other), account(other, "Checking", "checking", 5_000_000_00), paid = listOf("2026-12-14")))
        ok(change(other, late, 20))
        assertEquals(listOf("2026-12-05" to 50_000_00L, "2027-01-05" to 27_467_27L), left(other, late).take(2).map { it.due to it.amount })
        assertEquals(21, left(other, late).size)
    }

    @Test
    fun `AC-ACC-039-11 nothing left to change`() {
        val user = registerUser()
        on("2026-10-20")
        val from = account(user, "Checking", "checking", 5_000_000_00)
        val plan = planOf(buy(user, visa(user), 100_000_00, 2))
        on("2026-12-20")
        pay(user, plan, from)
        assertEquals("error.br_acc_042.nothing_left", reason(change(user, plan, 6)))
        pay(user, plan, from)
        assertEquals("BR-XCT-008", change(user, plan, 6).ruleId, "its last installment was paid")
    }

    @Test
    fun `AC-ACC-039-04 AC-ACC-039-05 AC-ACC-039-13 a purchase free of interest gets it, and ends without installments`() {
        val user = registerUser()
        val card = visa(user)
        on("2026-12-14")
        val purchase = buy(user, card, 400_000_00, 4, free = true)
        val plan = planOf(purchase)
        assertEquals("4 true false", says(user, purchase))
        ok(change(user, plan, 4))
        assertEquals(List(4) { 105_049_50L }, left(user, plan).map { it.amount })
        assertEquals("4 false false", says(user, purchase))
        ok(change(user, plan, 12))
        assertEquals(53_886_06, left(user, plan).sumOf { it.interest })
        assertEquals("12 false false", says(user, purchase))
        assertEquals("0.02", planned(user, plan)["plan_rate"].asText().toBigDecimal().stripTrailingZeros().toPlainString())
        ok(change(user, plan, 1))
        assertEquals(listOf(408_000_00L), left(user, plan).map { it.amount })
        assertEquals("1 false true", says(user, purchase))
        ok(change(user, plan, 6, "0"))
        assertEquals("6 true false", says(user, purchase))

        assertEquals(0, ok(change(user, plan, 1, "0")).body["result"]["installments"].asInt())
        assertEquals("1 false false", says(user, purchase))
        assertEquals(emptyList(), rows(user, plan))
        assertNull(one(user, "select id::text from app.installment_plan where id = ?", plan))
        assertEquals(-400_000_00, balance(user, card))
    }

    @Test
    fun `AC-ACC-039-09 deleting a payment ahead gives back the plan with the change`() {
        val user = registerUser()
        val card = visa(user)
        val from = account(user, "Checking", "checking", 5_000_000_00)
        val plan = planOf(laptop(user, card, from, day = "2026-09-10", paid = listOf("2026-10-05", "2026-11-05", "2026-12-05")))
        on("2026-12-14")
        val ahead = UUID.randomUUID()
        ok(run(user, "PrepayOccurrences", mapOf("plannedPaymentId" to payment(plan), "transactionId" to ahead, "payingAccountId" to from, "amountMinor" to 100_000_00, "mode" to "lower")))
        assertEquals(37_748_46, left(user, plan).first().amount)
        ok(change(user, plan, 20))
        assertEquals(List(20) { 18_843_11L }, left(user, plan).map { it.amount })
        assertEquals(68_750_36, left(user, plan).sumOf { it.interest })
        ok(run(user, "DeleteTransaction", mapOf("id" to ahead)))
        assertEquals(List(19) { 24_958_78L } + 24_958_80, left(user, plan).map { it.amount })
        assertEquals(24_958_78, planned(user, plan)["amount_minor"].asLong())
        assertEquals(-408_111_84, balance(user, card))
        // The payment of December can still be undone too, and is pending again as it was.
        val last = one(user, "select transaction_id::text from app.occurrence where planned_payment_id = ? and due_date = '2026-12-05'", payment(plan))
        ok(run(user, "DeleteTransaction", mapOf("id" to last)))
        assertEquals(listOf("2026-12-05" to 50_000_00L, "2027-01-05" to 24_958_78L), left(user, plan).take(2).map { it.due to it.amount })
        assertEquals(-449_129_25, balance(user, card))
    }

    @Test
    fun `AC-ACC-039-15 a cash advance and another part of the debt, and BR-ACC-015 the rate of the card is not theirs`() {
        val user = registerUser()
        on("2026-12-14")
        val card = visa(user, 449_129_25)
        val part = UUID.randomUUID()
        ok(run(user, "PutInInstallments", mapOf("id" to part, "accountId" to card, "amountMinor" to 449_129_25, "paidMinor" to 50_000_00)))
        ok(change(user, part, 20))
        assertEquals(List(19) { 27_467_27L } + 27_467_29, left(user, part).map { it.amount })
        val advance = UUID.randomUUID()
        val to = account(user, "Savings", "savings", 0)
        ok(run(user, "RecordTransaction", mapOf("id" to advance, "type" to "transfer", "amountMinor" to 100_000_00, "sourceAccountId" to card, "destinationAccountId" to to, "paymentMethod" to "bank_transfer", "installments" to 36)))
        ok(change(user, planOf(advance), 12))
        assertEquals(List(11) { 9_748_71L } + 9_748_73, left(user, planOf(advance)).map { it.amount })
        assertEquals("12 false false", says(user, advance))
        // Another rate is only of that plan.
        ok(change(user, part, 10, "1.2"))
        assertEquals(30_172_79, left(user, part).sumOf { it.interest })
        assertEquals("2", one(user, "select trim_scale(interest_rate)::text from app.account where id = ?", card))
        assertEquals(16_984_54, left(user, planOf(advance)).sumOf { it.interest })
    }

    @Test
    fun `AC-ACC-039-12 BR-ACC-042 out of range, of another account or of another user`() {
        val user = registerUser()
        on("2026-12-14")
        val card = visa(user)
        val plan = planOf(buy(user, card, 400_000_00, 4))
        val before = rows(user, plan)
        for (count in listOf(0, 61)) assertEquals("error.br_acc_042.installments", reason(change(user, plan, count)))
        assertEquals("error.br_acc_042.rate", reason(change(user, plan, 6, "100.5")))
        assertEquals("BR-XCT-008", change(registerUser(), plan, 6).ruleId)
        assertEquals("BR-XCT-008", change(user, UUID.randomUUID(), 6).ruleId)
        val loan = account(user, "Loan", "loan", -1_000_000_00, "creditLimitMinor" to 1_000_000_00, "interestRate" to "1", "rateType" to "mv", "termMonths" to 12)
        assertEquals("error.br_acc_042.credit_card_only", reason(change(user, UUID.fromString(PlanIds.forAccount(loan.toString())), 6)))
        ok(change(user, plan, 4))
        assertEquals(before, rows(user, plan))
    }
}
