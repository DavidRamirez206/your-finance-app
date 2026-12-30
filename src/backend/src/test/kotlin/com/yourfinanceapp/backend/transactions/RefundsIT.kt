package com.yourfinanceapp.backend.transactions

import com.yourfinanceapp.backend.support.CommandAnswer
import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestDatabase
import com.yourfinanceapp.backend.support.TestUser
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Refunds, cashback (FR-TRX-031) and installments without interest (FR-TRX-032) on the server. */
class RefundsIT : IntegrationTest() {
    private var clock: Instant = Instant.now().minusSeconds(7_200)
    private fun tick(): Instant = clock.plusSeconds(10).also { clock = it }
    private fun run(user: TestUser, type: String, payload: Map<String, Any?>): CommandAnswer = command(user, type, payload, recordedAt = tick())
    private fun ok(answer: CommandAnswer) = answer.also { assertEquals("accepted", it.outcome, it.body.toString()) }
    private fun refused(answer: CommandAnswer): String = answer.also { assertEquals("rejected", it.outcome, it.body.toString()) }.body.path("messageKey").asText()

    private fun account(user: TestUser, type: String = "checking", balance: Long = 500_000_00, vararg extra: Pair<String, Any?>): UUID = UUID.randomUUID().also { id ->
        ok(run(user, "CreateAccount", mapOf("id" to id, "name" to "A${id.toString().take(8)}", "description" to "x", "type" to type, "currency" to "COP", "color" to "#2E7D32", "initialBalanceMinor" to balance) + extra))
    }

    private fun card(user: TestUser) = account(user, "credit_card", 0, "creditLimitMinor" to 500_000_000, "interestRate" to "24.00", "rateType" to "namv")

    private fun category(user: TestUser, key: String = "food_drinks_groceries"): UUID =
        asUser(user) { it.sql("select id from app.category where default_key = ?").param(key).query(UUID::class.java).single() }

    private fun expense(user: TestUser, account: UUID, amount: Long, vararg extra: Pair<String, Any?>): UUID = UUID.randomUUID().also { id ->
        ok(run(user, "RecordTransaction", mapOf("id" to id, "type" to "expense", "amountMinor" to amount, "accountId" to account, "categoryId" to category(user), "paymentMethod" to "bank_transfer") + extra))
    }

    private fun refund(user: TestUser, expense: UUID, amount: Long, id: UUID = UUID.randomUUID(), cashback: Boolean = false) =
        run(user, "RefundExpense", mapOf("id" to id, "expenseId" to expense, "amountMinor" to amount, "cashback" to cashback))

    private fun delete(user: TestUser, id: UUID) = run(user, "DeleteTransaction", mapOf("id" to id))
    private fun one(user: TestUser, sql: String, vararg params: Any): String = asUser(user) { it.sql(sql).params(*params).query(String::class.java).single() }
    private fun balance(user: TestUser, account: UUID) = one(user, "select balance_minor::text from app.account where id = ?", account).toLong()
    private fun refunded(user: TestUser, expense: UUID) = one(user, "select refunded_minor::text from app.transaction where id = ?", expense).toLong()

    private fun installments(user: TestUser, card: UUID): List<Pair<Long, Long>> = asUser(user) { db ->
        db.sql("select o.principal_minor, o.interest_minor from app.occurrence o join app.planned_payment p on p.id = o.planned_payment_id where p.account_id = ? and p.installment_plan_id is not null order by o.due_date")
            .param(card).query { rs, _ -> rs.getLong(1) to rs.getLong(2) }.list()
    }

    @Test
    fun `AC-TRX-031-01 part of an expense returns to its account and the expense keeps how much`() {
        val user = registerUser()
        val account = account(user)
        val shoes = expense(user, account, 100_000_00, "note" to "Shoes")
        val back = UUID.randomUUID()
        ok(refund(user, shoes, 40_000_00, back))
        assertEquals(440_000_00L, balance(user, account))
        assertEquals(40_000_00L, refunded(user, shoes))
        assertEquals("income refund bank_transfer Shoes true", one(user, "select type || ' ' || origin || ' ' || payment_method || ' ' || note || ' ' || (category_id = ?)::text from app.transaction where id = ?", category(user), back))
        assertEquals("error.br_trx_031.above", refused(refund(user, shoes, 60_000_01)))
        ok(refund(user, shoes, 60_000_00, cashback = true))
        assertEquals("error.br_trx_031.all_back", refused(refund(user, shoes, 1)))
        assertEquals(500_000_00L, balance(user, account))
    }

    @Test
    fun `AC-TRX-031-02 the refund is now the latest of the account and the expense is not`() {
        val user = registerUser()
        val account = account(user)
        val shoes = expense(user, account, 100_000_00)
        val back = UUID.randomUUID()
        ok(refund(user, shoes, 40_000_00, back))
        assertTrue(refused(delete(user, shoes)).startsWith("error.br_trx_010"))
        assertEquals("rejected", run(user, "EditTransaction", mapOf("id" to shoes, "type" to "expense", "amountMinor" to 1, "accountId" to account, "categoryId" to category(user), "paymentMethod" to "bank_transfer")).outcome)
        assertEquals("rejected", run(user, "EditTransaction", mapOf("id" to back, "type" to "income", "amountMinor" to 1, "accountId" to account, "categoryId" to category(user), "paymentMethod" to "bank_transfer")).outcome)
        // Its category and note are the expense's.
        assertEquals("error.br_trx_031.follows", refused(run(user, "ReclassifyTransaction", mapOf("id" to back, "categoryId" to category(user)))))
        val restaurant = category(user, "food_drinks_restaurant")
        ok(run(user, "ReclassifyTransaction", mapOf("id" to shoes, "categoryId" to restaurant, "note" to "Dinner")))
        assertEquals("$restaurant Dinner", one(user, "select category_id::text || ' ' || note from app.transaction where id = ?", back))
        // Undone, the expense is the latest again.
        ok(delete(user, back))
        assertEquals(0L to 400_000_00L, refunded(user, shoes) to balance(user, account))
        ok(delete(user, shoes))
        assertEquals(500_000_00L, balance(user, account))
    }

    @Test
    fun `AC-TRX-031-06 a refund already spent cannot be deleted`() {
        val user = registerUser()
        val account = account(user, balance = 100_00)
        val shoes = expense(user, account, 100_00)
        val back = UUID.randomUUID()
        ok(refund(user, shoes, 100_00, back))
        val again = expense(user, account, 100_00)
        assertEquals("rejected", delete(user, back).outcome)
        ok(delete(user, again))
        ok(delete(user, back))
        assertEquals(0L, balance(user, account))
    }

    @Test
    fun `AC-TRX-031-05 a card purchase in installments is refunded with its pending installments, and back`() {
        val user = registerUser()
        val card = card(user)
        val tv = expense(user, card, 120_000_000, "paymentMethod" to "credit_card", "installments" to 3)
        val before = installments(user, card)
        val half = UUID.randomUUID()
        ok(refund(user, tv, 60_000_000, half))
        assertEquals(-60_000_000L, balance(user, card))
        assertEquals(listOf(20_805_280L to 1_200_000L, 20_805_280L to 807_894L, 20_805_281L to 407_947L), installments(user, card).map { (principal, interest) -> principal + interest to interest })
        val rest = UUID.randomUUID()
        ok(refund(user, tv, 60_000_000, rest))
        assertEquals(0L, balance(user, card))
        assertTrue(installments(user, card).isEmpty())
        ok(delete(user, rest))
        ok(delete(user, half))
        assertEquals(before, installments(user, card))
        assertEquals(-120_000_000L, balance(user, card))
        // Cashback on a purchase of one installment: the card owes less.
        val lunch = expense(user, card, 50_000_00, "paymentMethod" to "credit_card")
        ok(refund(user, lunch, 1_000_00, cashback = true))
        assertEquals(-120_000_000L - 49_000_00, balance(user, card))
    }

    @Test
    fun `AC-TRX-031-04 what cannot be refunded, and an expense with a refund is not divided`() {
        val user = registerUser()
        val account = account(user)
        val salary = UUID.randomUUID()
        ok(run(user, "RecordTransaction", mapOf("id" to salary, "type" to "income", "amountMinor" to 100, "accountId" to account, "categoryId" to category(user, "income_vouchers"), "paymentMethod" to "bank_transfer")))
        assertEquals("error.br_trx_031.not_expense", refused(refund(user, salary, 1)))
        assertEquals("error.br_xct_008.not_found", refused(refund(user, UUID.randomUUID(), 1)))
        val other = registerUser()
        assertEquals("rejected", refund(other, expense(user, account, 100), 1).outcome)
        val marta = UUID.randomUUID()
        ok(run(user, "CreateCounterparty", mapOf("id" to marta, "firstName" to "Marta", "lastName" to "Ruiz")))
        fun part(expense: UUID, amount: Long) = mapOf("id" to UUID.randomUUID(), "transactionId" to expense, "counterpartyId" to marta, "amountMinor" to amount, "dueDate" to java.time.LocalDate.now().plusMonths(1).toString())
        val dinner = expense(user, account, 100_00)
        ok(run(user, "ShareWithPerson", part(dinner, 50_00)))
        assertEquals("error.br_trx_031.shared", refused(refund(user, dinner, 10_00)))
        val taxi = expense(user, account, 100_00)
        ok(refund(user, taxi, 10_00))
        assertEquals("error.br_trx_031.divide", refused(run(user, "ShareWithPerson", part(taxi, 50_00))))
        assertEquals("error.br_trx_031.divide", refused(run(user, "ProposeSplit", mapOf("id" to UUID.randomUUID(), "transactionId" to taxi, "shares" to listOf(mapOf("userId" to other.id))))))
        expense(user, account, balance(user, account))
        ok(run(user, "DisableAccount", mapOf("id" to account, "disabled" to true)))
        assertTrue(refused(refund(user, taxi, 10_00)).startsWith("error.br_acc_026"))
    }

    @Test
    fun `AC-TRX-031-07 a budget counts what was really spent`() {
        val user = registerUser()
        val account = account(user)
        fun budget(id: UUID) = mapOf("id" to id, "name" to "Food", "description" to "x", "period" to "monthly", "amountMinor" to 100_000_00, "currency" to "COP", "exceededAlert" to true)
        ok(run(user, "CreateBudget", budget(UUID.randomUUID())))
        val market = expense(user, account, 90_000_00)
        ok(refund(user, market, 50_000_00))
        fun notices() = TestDatabase.queryAsOwner("select count(*)::text from app.notification where user_id = '${user.id}' and type = 'budgets'")
        // 40,000.00 spent: 60,000.00 more reach the budget without passing it.
        expense(user, account, 60_000_00)
        assertEquals("0", notices())
        expense(user, account, 1_00)
        assertEquals("1", notices())
    }

    @Test
    fun `AC-TRX-031-08 the category of an expense with a refund still serves only for expenses`() {
        val user = registerUser()
        val account = account(user)
        val own = UUID.randomUUID()
        ok(run(user, "CreateCategory", mapOf("id" to own, "type" to "expense", "name" to "Shoes", "icon" to "cat_transport_taxi", "nature" to "want")))
        val shoes = expense(user, account, 100_00, "categoryId" to own)
        ok(refund(user, shoes, 10_00))
        ok(run(user, "UpdateCategory", mapOf("id" to own, "type" to "expense", "name" to "Boots", "icon" to "cat_transport_taxi", "nature" to "want")))
    }

    @Test
    fun `AC-TRX-032-01 installments without interest`() {
        val user = registerUser()
        val card = card(user)
        val phone = expense(user, card, 120_000_000, "paymentMethod" to "credit_card", "installments" to 3, "interestFree" to true)
        assertEquals(List(3) { 40_000_000L to 0L }, installments(user, card))
        // Edited to have it, the plan is the card's again.
        ok(run(user, "EditTransaction", mapOf("id" to phone, "type" to "expense", "amountMinor" to 120_000_000, "accountId" to card, "categoryId" to category(user), "paymentMethod" to "credit_card", "installments" to 3)))
        assertEquals(2_400_000L, installments(user, card).first().second)
        val savings = account(user, "savings", 0)
        val advance = mapOf("id" to UUID.randomUUID(), "type" to "transfer", "amountMinor" to 100_00, "sourceAccountId" to card, "destinationAccountId" to savings, "paymentMethod" to "bank_transfer", "installments" to 3, "interestFree" to true)
        assertEquals("error.br_trx_032", refused(run(user, "RecordTransaction", advance)))
    }

    @Test
    fun `AC-TRX-034-01 the cashback of a card is an income that lowers what it owes, and goes while it is the latest`() {
        val user = registerUser()
        val card = card(user)
        expense(user, card, 300_000_00, "paymentMethod" to "credit_card", "installments" to 1)
        fun cashback(account: UUID, amount: Long, id: UUID = UUID.randomUUID()) = run(user, "RecordCardCashback", mapOf("id" to id, "accountId" to account, "amountMinor" to amount))
        val first = UUID.randomUUID()
        ok(cashback(card, 35_000_00, first))
        assertEquals(-265_000_00L, balance(user, card))
        assertEquals("income card_cashback bank_transfer income_refunds true", one(user, "select t.type || ' ' || t.origin || ' ' || t.payment_method || ' ' || c.default_key || ' ' || (t.origin_ref is null)::text from app.transaction t join app.category c on c.id = t.category_id where t.id = ?", first))
        // Its amount is not edited; its note is.
        assertEquals("rejected", run(user, "EditTransaction", mapOf("id" to first, "type" to "income", "amountMinor" to 1, "accountId" to card, "categoryId" to category(user, "income_refunds"), "paymentMethod" to "bank_transfer")).outcome)
        ok(run(user, "ReclassifyTransaction", mapOf("id" to first, "categoryId" to category(user, "income_refunds"), "note" to "December")))
        // One card can have more in its favor than it owes.
        val second = UUID.randomUUID()
        ok(cashback(card, 300_000_00, second))
        assertEquals(35_000_00L, balance(user, card))
        assertTrue(refused(delete(user, first)).startsWith("error.br_trx_010"))
        ok(delete(user, second))
        ok(delete(user, first))
        assertEquals(-300_000_00L, balance(user, card))
        assertEquals("error.br_trx_034.card_only", refused(cashback(account(user), 100)))
        assertEquals("rejected", cashback(card, 0).outcome)
        // A card still takes no other income.
        assertEquals("rejected", run(user, "RecordTransaction", mapOf("id" to UUID.randomUUID(), "type" to "income", "amountMinor" to 100, "accountId" to card, "categoryId" to category(user, "income_refunds"), "paymentMethod" to "bank_transfer")).outcome)
    }
}
