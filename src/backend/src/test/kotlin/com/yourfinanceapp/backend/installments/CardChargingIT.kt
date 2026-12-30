package com.yourfinanceapp.backend.installments

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.yourfinanceapp.backend.common.security.FakeTokenVerifier
import com.yourfinanceapp.backend.support.CommandAnswer
import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestUser
import com.yourfinanceapp.rules.interest.PrepaidPlan
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get

/** How a credit card charges what is paid in installments (FR-ACC-033, FR-ACC-034, BR-ACC-037, DEC-295). */
class CardChargingIT : IntegrationTest() {
    private data class Row(val due: String, val principal: Long, val interest: Long, val state: String) { val amount get() = principal + interest }

    private var clock: Instant = Instant.parse("2026-01-15T17:00:00Z")
    private fun tick(): Instant = clock.plusSeconds(60).also { clock = it }
    private fun run(user: TestUser, type: String, payload: Map<String, Any?>): CommandAnswer = command(user, type, payload, recordedAt = tick())
    private fun ok(answer: CommandAnswer) = answer.also { assertEquals("accepted", it.outcome, it.body.toString()) }
    private fun reason(answer: CommandAnswer): String = answer.also { assertEquals("rejected", it.outcome, it.body.toString()) }.body.path("messageKey").asText()

    private fun account(user: TestUser, name: String, type: String, vararg extra: Pair<String, Any?>): UUID = UUID.randomUUID().also { id ->
        ok(run(user, "CreateAccount", definition(id, name, type) + extra))
    }

    private fun definition(id: UUID, name: String, type: String): Map<String, Any?> =
        mapOf("id" to id, "name" to name, "description" to "", "type" to type, "currency" to "COP", "color" to "#2E7D32", "initialBalanceMinor" to 0L)

    private val terms = arrayOf<Pair<String, Any?>>("creditLimitMinor" to 1_000_000_000, "interestRate" to "2", "rateType" to "mv", "cashAdvanceRate" to "2.5")
    private fun visa(user: TestUser) = account(user, "Visa", "credit_card", *terms)
    private fun charging(user: TestUser, card: UUID, vararg what: Pair<String, Any?>) = run(user, "SetCardCharging", mapOf("id" to card) + what)

    private fun purchase(user: TestUser, card: UUID, amount: Long, installments: Int, vararg extra: Pair<String, Any?>): UUID = UUID.randomUUID().also { id ->
        val category = one(user, "select id::text from app.category where default_key = 'food_drinks_restaurant'")
        ok(run(user, "RecordTransaction", mapOf("id" to id, "type" to "expense", "amountMinor" to amount, "accountId" to card, "categoryId" to category,
            "paymentMethod" to "credit_card", "installments" to installments) + extra))
    }

    private fun one(user: TestUser, sql: String, vararg params: Any): String? = asUser(user) { it.sql(sql).params(*params).query(String::class.java).list().firstOrNull() }

    private fun rows(user: TestUser, origin: UUID): List<Row> = asUser(user) { db ->
        db.sql("select o.due_date::text, o.principal_minor, o.interest_minor, o.state from app.occurrence o join app.planned_payment p on p.id = o.planned_payment_id join app.installment_plan i on i.id = p.installment_plan_id where i.origin_transaction_id = ? order by o.due_date")
            .param(origin).query { rs, _ -> Row(rs.getString(1), rs.getLong(2), rs.getLong(3), rs.getString(4)) }.list()
    }

    private fun payment(user: TestUser, origin: UUID): UUID =
        UUID.fromString(one(user, "select p.id::text from app.planned_payment p join app.installment_plan i on i.id = p.installment_plan_id where i.origin_transaction_id = ?", origin))

    private fun next(user: TestUser, origin: UUID): UUID =
        UUID.fromString(one(user, "select id::text from app.occurrence where planned_payment_id = ? and state = 'pending' order by due_date limit 1", payment(user, origin)))

    private fun pay(user: TestUser, origin: UUID, from: UUID, vararg extra: Pair<String, Any?>) =
        run(user, "ConfirmOccurrence", mapOf("occurrenceId" to next(user, origin), "payingAccountId" to from, "transferId" to UUID.randomUUID(), "interestId" to UUID.randomUUID()) + extra)

    private fun prepay(user: TestUser, origin: UUID, from: UUID, amount: Long, mode: String = "fewer", id: UUID = UUID.randomUUID()) = id.also {
        ok(run(user, "PrepayOccurrences", mapOf("plannedPaymentId" to payment(user, origin), "transactionId" to id, "payingAccountId" to from, "amountMinor" to amount, "mode" to mode)))
    }

    private fun plan(user: TestUser, origin: UUID) = one(user, "select method || ' ' || first_interest_free || ' ' || status from app.installment_plan where origin_transaction_id = ?", origin)

    private fun changes(user: TestUser): JsonNode = ObjectMapper().readTree(
        mockMvc.perform(get("/v1/changes?since=0&limit=1000").header(FakeTokenVerifier.HEADER, user.firebaseUid)).andReturn().response.contentAsString,
    )["changes"]

    private fun row(user: TestUser, table: String, id: UUID): JsonNode = changes(user).last { it["table"].asText() == table && it["row"]["id"].asText() == id.toString() }["row"]

    @Test
    fun `AC-ACC-014-11 AC-ACC-034-04 a card that never said it charges the same every month, and what was there still goes down`() {
        val user = registerUser()
        val card = visa(user)
        ok(charging(user, card, "method" to "constant_principal"))
        val before = purchase(user, card, 1_200_000_00, 3)
        ok(charging(user, card))
        val tv = purchase(user, card, 600_000_00, 6)
        assertEquals(List(5) { 107_115_49L } + 107_115_46L, rows(user, tv).map { it.amount })
        assertEquals(95_115_49L to 12_000_00L, rows(user, tv).first().let { it.principal to it.interest })
        assertEquals("fixed_installment false active", plan(user, tv))
        assertEquals(listOf(424_000_00L, 416_000_00L, 408_000_00L), rows(user, before).map { it.amount })
        assertEquals("107115.49", one(user, "select (amount_minor / 100.0)::numeric(12,2)::text from app.planned_payment where id = ?", payment(user, tv)))
    }

    @Test
    fun `AC-ACC-014-12 AC-ACC-014-13 the first payment of a purchase has no interest, and that of a cash advance does`() {
        val user = registerUser()
        val card = visa(user)
        val cash = account(user, "Wallet", "cash")
        ok(charging(user, card, "method" to "fixed_installment", "firstInterestFree" to true))
        val tv = purchase(user, card, 600_000_00, 6)
        assertEquals(listOf(95_115_49L to 0L, 119_115_49L to 22_097_69L, 107_115_49L to 8_157_33L), rows(user, tv).take(3).map { it.amount to it.interest })
        assertEquals(42_692_91L, rows(user, tv).sumOf { it.interest })
        assertEquals("fixed_installment true active", plan(user, tv))
        val advance = UUID.randomUUID()
        ok(run(user, "RecordTransaction", mapOf("id" to advance, "type" to "transfer", "amountMinor" to 400_000_00, "sourceAccountId" to card, "destinationAccountId" to cash, "paymentMethod" to "bank_transfer", "installments" to 36)))
        assertEquals(16_980_63L to 10_000_00L, rows(user, advance).first().let { it.amount to it.interest })
        assertEquals("fixed_installment false active", plan(user, advance))
        // One in a single installment with interest, and one free of interest, are as in any card.
        val once = purchase(user, card, 300_000_00, 1, "interestInOne" to true)
        assertEquals(listOf(306_000_00L), rows(user, once).map { it.amount })
        val free = purchase(user, card, 300_000_00, 3, "interestFree" to true)
        assertEquals(List(3) { 100_000_00L to 0L }, rows(user, free).map { it.amount to it.interest })
    }

    @Test
    fun `AC-ACC-033-03 only the owner of an enabled credit card, from 1 to 60 installments`() {
        val user = registerUser()
        val card = visa(user)
        val savings = account(user, "Savings", "savings")
        for (what in listOf("advanceInstallments", "abroadInstallments", "purchaseInstallments")) {
            for (n in listOf(0, 61)) assertEquals("error.br_acc_037.installments", reason(charging(user, card, what to n)))
            for (n in listOf(1, 60)) ok(charging(user, card, what to n))
        }
        assertEquals("error.br_acc_037.method", reason(charging(user, card, "method" to "other")))
        assertEquals("error.br_acc_037.credit_card_only", reason(charging(user, savings, "interestInOne" to true)))
        assertEquals("BR-XCT-008", charging(user, UUID.randomUUID()).ruleId)
        assertEquals("BR-XCT-008", charging(registerUser(), card).ruleId)
        ok(charging(user, card, "advanceInstallments" to 36, "interestInOne" to true))
        ok(run(user, "DisableAccount", mapOf("id" to card)))
        assertEquals("BR-ACC-026", charging(user, card).ruleId)
        assertEquals("36 true", one(user, "select advance_installments || ' ' || interest_in_one from app.account where id = ?", card))
        // What a phone from before sends says nothing about it: it stays. Only a card has it.
        ok(run(user, "EnableAccount", mapOf("id" to card)))
        ok(run(user, "UpdateAccount", definition(card, "Visa Gold", "credit_card") + terms))
        assertEquals("36 true", one(user, "select advance_installments || ' ' || interest_in_one from app.account where id = ?", card))
        val received = row(user, "account", card)
        assertEquals(listOf("36", "true", "null"), listOf("advance_installments", "interest_in_one", "installment_method").map { received[it].asText() })
        ok(run(user, "UpdateAccount", definition(card, "Visa Gold", "savings")))
        assertEquals("true", one(user, "select (advance_installments is null and not interest_in_one)::text from app.account where id = ?", card))
    }

    @Test
    fun `AC-ACC-033-05 AC-ACC-033-06 what comes next, or also what is pending`() {
        val user = registerUser()
        val card = visa(user)
        val checking = account(user, "Checking", "checking", "initialBalanceMinor" to 900_000_000L)
        ok(charging(user, card, "method" to "constant_principal"))
        val laptop = purchase(user, card, 1_200_000_00, 12)
        val free = purchase(user, card, 400_000_00, 4, "interestFree" to true)
        repeat(3) { ok(pay(user, laptop, checking)) }
        val before = rows(user, laptop)
        ok(charging(user, card, "method" to "fixed_installment"))
        assertEquals(before, rows(user, laptop))
        assertEquals("constant_principal false active", plan(user, laptop))

        assertEquals(1, ok(charging(user, card, "method" to "fixed_installment", "pendingToo" to true)).body.path("result").path("plans").asInt())
        val after = rows(user, laptop)
        assertEquals(before.take(3), after.take(3))
        assertEquals(before.map { it.due }, after.map { it.due })
        assertEquals(List(8) { 110_263_89L } + 110_263_92L, after.drop(3).map { it.amount })
        assertEquals(900_000_00L, after.drop(3).sumOf { it.principal })
        assertEquals("fixed_installment false active", plan(user, laptop))
        assertEquals(List(4) { 100_000_00L to 0L }, rows(user, free).map { it.amount to it.interest })
        // Each device receives the plan with its new way, and the balances never moved.
        val received = row(user, "planned_payment", payment(user, laptop))
        assertEquals(listOf("fixed_installment", "false", "11026389"), listOf("plan_method", "plan_first_interest_free", "amount_minor").map { received[it].asText() })
        assertEquals("-130000000", one(user, "select balance_minor::text from app.account where id = ?", card))
        // The next installment is paid as any other.
        ok(pay(user, laptop, checking))
        assertEquals("-120773611", one(user, "select balance_minor::text from app.account where id = ?", card))
    }

    @Test
    fun `AC-ACC-033-07 what a payment ahead and a refund replaced returns charged in the new way`() {
        val user = registerUser()
        val card = visa(user)
        val checking = account(user, "Checking", "checking", "initialBalanceMinor" to 900_000_000L)
        ok(charging(user, card, "method" to "constant_principal"))
        val laptop = purchase(user, card, 1_200_000_00, 12)
        repeat(3) { ok(pay(user, laptop, checking)) }
        val ahead = prepay(user, laptop, checking, 200_000_00)
        val back = UUID.randomUUID()
        ok(run(user, "RefundExpense", mapOf("id" to back, "expenseId" to laptop, "amountMinor" to 70_000_00)))
        assertEquals(List(7) { 90_000_00L }, rows(user, laptop).filter { it.state == "pending" }.map { it.principal })

        ok(charging(user, card, "method" to "fixed_installment", "pendingToo" to true))
        val left = rows(user, laptop).filter { it.state == "pending" }
        assertEquals(7 to 630_000_00L, left.size to left.sumOf { it.principal })
        assertEquals(1, left.dropLast(1).map { it.amount }.distinct().size)
        val kept = PrepaidPlan.decode(row(user, "transaction", ahead)["prepaid_plan"].asText()).single()
        assertEquals(110_263_89L to List(8) { 110_263_89L } + 110_263_92L, kept.amountMinor to kept.installments.map { it.amountMinor })

        ok(run(user, "DeleteTransaction", mapOf("id" to back)))
        assertEquals(7 to 700_000_00L, rows(user, laptop).filter { it.state == "pending" }.let { r -> r.size to r.sumOf { it.principal } })
        ok(run(user, "DeleteTransaction", mapOf("id" to ahead)))
        assertEquals(List(8) { 110_263_89L } + 110_263_92L, rows(user, laptop).drop(3).map { it.amount })
        // Everything paid ahead leaves nothing pending, and what returns has the new way too.
        val all = prepay(user, laptop, checking, 900_000_00)
        assertEquals("fixed_installment false completed", plan(user, laptop))
        ok(charging(user, card, "method" to "constant_principal", "pendingToo" to true))
        ok(run(user, "DeleteTransaction", mapOf("id" to all)))
        assertEquals(listOf(118_000_00L, 116_000_00L), rows(user, laptop).drop(3).take(2).map { it.amount })
        assertEquals("constant_principal false active", plan(user, laptop))
    }

    @Test
    fun `AC-ACC-024-11 the interest of the first month that was waiting is paid alone, and returns when it is deleted`() {
        val user = registerUser()
        val card = visa(user)
        val checking = account(user, "Checking", "checking", "initialBalanceMinor" to 900_000_000L)
        val dollars = account(user, "Dollars", "savings", "currency" to "USD", "initialBalanceMinor" to 500_00L)
        ok(charging(user, card, "firstInterestFree" to true))
        val tv = purchase(user, card, 600_000_00, 6)
        ok(pay(user, tv, checking))
        val some = prepay(user, tv, checking, 200_000_00, "lower")
        assertEquals(6_097_69L + 12_000_00L, rows(user, tv)[1].interest)
        ok(run(user, "DeleteTransaction", mapOf("id" to some)))
        val all = prepay(user, tv, checking, 504_884_51)
        assertEquals(listOf(0L to 12_000_00L), rows(user, tv).filter { it.state == "pending" }.map { it.principal to it.interest })
        assertEquals("active" to "0", one(user, "select status from app.installment_plan where origin_transaction_id = ?", tv) to one(user, "select balance_minor::text from app.account where id = ?", card))
        assertEquals("error.br_acc_029", reason(run(user, "PrepayOccurrences", mapOf("plannedPaymentId" to payment(user, tv), "transactionId" to UUID.randomUUID(), "payingAccountId" to checking, "amountMinor" to 1, "mode" to "fewer"))))

        // From an account in another currency only the interest is converted.
        assertEquals("BR-PLN-010", pay(user, tv, dollars).ruleId)
        val interest = UUID.randomUUID()
        val paid = ok(pay(user, tv, dollars, "interestId" to interest, "paidInterestMinor" to 3_00))
        assertEquals("expense 300 financial_expenses_loans_interest", one(user, "select t.type || ' ' || t.amount_minor || ' ' || c.default_key from app.transaction t join app.category c on c.id = t.category_id where t.id = ?", interest))
        assertTrue(paid.body.path("result").path("transferId").let { it.isMissingNode || it.isNull })
        assertEquals("completed" to "49700", one(user, "select status from app.installment_plan where origin_transaction_id = ?", tv) to one(user, "select balance_minor::text from app.account where id = ?", dollars))
        ok(run(user, "DeleteTransaction", mapOf("id" to interest)))
        assertEquals(listOf(0L to 12_000_00L), rows(user, tv).filter { it.state == "pending" }.map { it.principal to it.interest })
        assertEquals("50000", one(user, "select balance_minor::text from app.account where id = ?", dollars))
        ok(run(user, "DeleteTransaction", mapOf("id" to all)))
        assertEquals(22_097_69L, rows(user, tv)[1].interest)
    }
}
