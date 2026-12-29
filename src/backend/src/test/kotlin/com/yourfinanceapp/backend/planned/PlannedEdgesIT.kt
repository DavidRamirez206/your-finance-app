package com.yourfinanceapp.backend.planned

import com.yourfinanceapp.backend.support.CommandAnswer
import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestUser
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Planned payments and installments: what a command refers to that is not there, and the parts it lacks. */
class PlannedEdgesIT : IntegrationTest() {
    private var clock: Instant = Instant.parse("2026-03-10T15:00:00Z")
    private fun tick(): Instant = clock.plusSeconds(60).also { clock = it }

    private fun account(user: TestUser, name: String, balance: Long = 0, type: String = "checking", currency: String = "COP", extra: Map<String, Any?> = emptyMap(), at: Instant = Instant.parse("2025-12-01T12:00:00Z")): UUID =
        UUID.randomUUID().also { id ->
            val answer = command(
                user, "CreateAccount",
                mapOf("id" to id, "name" to name, "description" to name, "type" to type, "currency" to currency, "color" to "#2E7D32", "initialBalanceMinor" to balance) + extra,
                recordedAt = at,
            )
            assertEquals("accepted", answer.outcome, answer.body.toString())
        }

    private fun category(user: TestUser, key: String = "housing_rent"): UUID =
        asUser(user) { it.sql("select id from app.category where default_key = ?").param(key).query(UUID::class.java).single() }

    private fun payload(user: TestUser, accountId: UUID, id: UUID = UUID.randomUUID(), vararg changes: Pair<String, Any?>): Map<String, Any?> = mapOf(
        "id" to id, "type" to "expense", "name" to "Rent", "categoryId" to category(user), "accountId" to accountId, "amountMinor" to 150_000_000,
        "currency" to "COP", "paymentMethod" to "bank_transfer", "paymentDate" to "2026-03-20", "reminder" to "none", "recurrence" to null,
    ) + changes

    private fun create(user: TestUser, accountId: UUID, id: UUID = UUID.randomUUID(), vararg changes: Pair<String, Any?>) =
        command(user, "CreatePlannedPayment", payload(user, accountId, id, *changes), recordedAt = tick())

    private fun accepted(answer: CommandAnswer) = assertEquals("accepted", answer.outcome, answer.body.toString())

    private fun <T> one(user: TestUser, sql: String, type: Class<T>, vararg params: Any?): T = asUser(user) { it.sql(sql).params(*params).query(type).single() }

    private fun pendingOccurrence(user: TestUser, paymentId: UUID): UUID =
        one(user, "select id from app.occurrence where planned_payment_id = ? and state = 'pending' order by due_date limit 1", UUID::class.java, paymentId)

    @Test
    fun `BR-PLN-004 weekdays are 0 to 6, none means the weekday of the payment date, and they are stored as sent`() {
        val user = registerUser()
        val checking = account(user, "Checking")
        fun weekly(days: List<Int>?, id: UUID = UUID.randomUUID()) = create(user, checking, id, "recurrence" to mapOf("unit" to "week", "every" to 1, "weekdays" to days))
        assertEquals("BR-PLN-004", weekly(listOf(1, 7)).ruleId)
        assertEquals("BR-PLN-004", weekly(listOf(-1)).ruleId)
        val chosen = UUID.randomUUID()
        accepted(weekly(listOf(0, 6), chosen))
        assertEquals(0b1000001, one(user, "select rec_weekdays from app.planned_payment where id = ?", Int::class.java, chosen))
        // 2026-03-20 is a Friday, code 5.
        for (none in listOf(null, emptyList<Int>())) {
            val id = UUID.randomUUID()
            accepted(weekly(none, id))
            assertEquals(1 shl 5, one(user, "select rec_weekdays from app.planned_payment where id = ?", Int::class.java, id))
        }
    }

    @Test
    fun `BR-PLN-004 the second Tuesday of each month is kept, and sending it again changes no occurrence`() {
        val user = registerUser()
        val checking = account(user, "Checking")
        val id = UUID.randomUUID()
        val recurrence = mapOf("unit" to "month", "every" to 1, "monthlyMode" to "by_ordinal_weekday", "ordinal" to 2, "weekday" to 2, "end" to "after_count", "count" to 3)
        accepted(create(user, checking, id, "recurrence" to recurrence))
        val dates = asUser(user) { it.sql("select due_date::text from app.occurrence where planned_payment_id = ? order by due_date").param(id).query(String::class.java).list() }
        assertEquals(listOf("2026-04-14", "2026-05-12", "2026-06-09"), dates)
        val again = command(user, "UpdatePlannedPayment", payload(user, checking, id, "recurrence" to recurrence, "name" to "Rent, flat"), recordedAt = tick())
        accepted(again)
        assertEquals(0, again.body.path("result").path("occurrences").asInt(-1), again.body.toString())
        assertEquals(dates, asUser(user) { it.sql("select due_date::text from app.occurrence where planned_payment_id = ? order by due_date").param(id).query(String::class.java).list() })
        // A weekday that is not one, and the part that is missing.
        assertEquals("BR-PLN-004", create(user, checking, UUID.randomUUID(), "recurrence" to recurrence + ("weekday" to 7)).ruleId)
        assertEquals("BR-PLN-004", create(user, checking, UUID.randomUUID(), "recurrence" to recurrence - "ordinal").ruleId)
    }

    @Test
    fun `BR-XCT-008 a planned payment that names an account, a payee, a tag or a method that is not there`() {
        val user = registerUser()
        val other = registerUser()
        val checking = account(user, "Checking")
        val foreign = account(other, "Theirs")
        assertEquals("BR-PLN-001", create(user, checking, UUID.randomUUID(), "type" to "loan").ruleId)
        assertEquals("BR-XCT-008", create(user, UUID.randomUUID()).ruleId)
        // Another user's account is not there either (row level security).
        assertEquals("BR-XCT-008", create(user, foreign).ruleId)
        assertEquals("BR-XCT-008", create(user, checking, UUID.randomUUID(), "counterpartyId" to UUID.randomUUID()).ruleId)
        assertEquals("BR-XCT-008", create(user, checking, UUID.randomUUID(), "tagIds" to listOf(UUID.randomUUID())).ruleId)
        assertEquals("BR-TRX-005", create(user, checking, UUID.randomUUID(), "paymentMethod" to "cheque").ruleId)
        assertEquals(0L, one(user, "select count(*) from app.planned_payment", Long::class.java))

        val payee = UUID.randomUUID()
        accepted(command(user, "CreateCounterparty", mapOf("id" to payee, "firstName" to "Luis", "lastName" to "Gómez")))
        val tag = UUID.randomUUID()
        accepted(command(user, "CreateTag", mapOf("id" to tag, "name" to "Home", "color" to "#1565C0")))
        val id = UUID.randomUUID()
        accepted(create(user, checking, id, "counterpartyId" to payee, "tagIds" to listOf(tag, tag)))
        assertEquals(payee, one(user, "select counterparty_id from app.planned_payment where id = ?", UUID::class.java, id))
        assertEquals(1L, one(user, "select count(*) from app.planned_payment_tag where planned_payment_id = ? and tag_id = ?", Long::class.java, id, tag))
        // Editing without the tag takes it away.
        accepted(command(user, "UpdatePlannedPayment", payload(user, checking, id), recordedAt = tick()))
        assertEquals(0L, one(user, "select count(*) from app.planned_payment_tag where planned_payment_id = ?", Long::class.java, id))
        assertEquals("BR-XCT-008", command(user, "UpdatePlannedPayment", payload(user, checking, UUID.randomUUID()), recordedAt = tick()).ruleId)
        assertEquals("BR-XCT-008", command(user, "DeletePlannedPayment", mapOf("id" to UUID.randomUUID()), recordedAt = tick()).ruleId)
    }

    @Test
    fun `FR-PLN-005 FR-PLN-008 an occurrence that is not there, not pending, or confirmed without its transaction`() {
        val user = registerUser()
        val checking = account(user, "Checking", 500_000_000)
        val id = UUID.randomUUID()
        accepted(create(user, checking, id, "recurrence" to mapOf("unit" to "month", "every" to 1)))
        val first = pendingOccurrence(user, id)
        fun confirm(occurrence: UUID, transaction: UUID? = UUID.randomUUID()) =
            command(user, "ConfirmOccurrence", mapOf("occurrenceId" to occurrence, "transactionId" to transaction), recordedAt = tick())
        fun skip(occurrence: UUID) = command(user, "SkipOccurrence", mapOf("occurrenceId" to occurrence), recordedAt = tick())
        assertEquals("BR-XCT-008", confirm(UUID.randomUUID()).ruleId)
        assertEquals("BR-XCT-008", skip(UUID.randomUUID()).ruleId)
        assertEquals("BR-XCT-008", confirm(first, transaction = null).ruleId)
        assertEquals(500_000_000L, one(user, "select balance_minor from app.account where id = ?", Long::class.java, checking))
        accepted(confirm(first))
        assertEquals("FR-PLN-005", confirm(first).ruleId)
        assertEquals("FR-PLN-008", skip(first).ruleId)
        val second = pendingOccurrence(user, id)
        accepted(skip(second))
        assertEquals("FR-PLN-008", skip(second).ruleId)
        assertEquals("FR-PLN-005", confirm(second).ruleId)
        // One confirmation, one transaction.
        assertEquals(350_000_000L, one(user, "select balance_minor from app.account where id = ?", Long::class.java, checking))
    }

    private fun loanWithPlan(user: TestUser, rate: String, term: Int = 2): Pair<UUID, UUID> {
        val loan = account(user, "Car loan", -100_000_000, "loan", extra = mapOf("interestRate" to rate, "rateType" to "mv", "termMonths" to term), at = Instant.parse("2026-01-15T17:00:00Z"))
        return loan to one(user, "select id from app.planned_payment where account_id = ? and installment_plan_id is not null", UUID::class.java, loan)
    }

    @Test
    fun `BR-ACC-016 an installment needs the account that pays and the ids of its transactions`() {
        val user = registerUser()
        val checking = account(user, "Checking", 500_000_000)
        val (loan, payment) = loanWithPlan(user, "1.00")
        val first = pendingOccurrence(user, payment)
        fun confirm(vararg parts: Pair<String, Any?>) = command(user, "ConfirmOccurrence", mapOf<String, Any?>("occurrenceId" to first) + parts, recordedAt = tick())
        val transfer = UUID.randomUUID()
        val interest = UUID.randomUUID()
        assertEquals("BR-ACC-016", confirm("transferId" to transfer, "interestId" to interest).ruleId)
        assertEquals("BR-XCT-008", confirm("payingAccountId" to checking, "interestId" to interest).ruleId)
        assertEquals("BR-XCT-008", confirm("payingAccountId" to checking, "transferId" to transfer).ruleId)
        assertEquals("BR-XCT-008", confirm("payingAccountId" to UUID.randomUUID(), "transferId" to transfer, "interestId" to interest).ruleId)
        // In the currency of the debt the amounts are those of the installment.
        assertEquals("BR-PLN-011", confirm("payingAccountId" to checking, "transferId" to transfer, "interestId" to interest, "paidPrincipalMinor" to 1).ruleId)
        assertEquals(-100_000_000L, one(user, "select balance_minor from app.account where id = ?", Long::class.java, loan))
        val done = confirm("payingAccountId" to checking, "transferId" to transfer, "interestId" to interest)
        accepted(done)
        assertEquals(interest.toString(), done.body.path("result").path("interestId").asText())
        assertEquals("FR-PLN-005", confirm("payingAccountId" to checking, "transferId" to UUID.randomUUID(), "interestId" to UUID.randomUUID()).ruleId)
    }

    @Test
    fun `BR-ACC-014 an installment without interest records the transfer alone, and the last one ends the plan`() {
        val user = registerUser()
        val checking = account(user, "Checking", 500_000_000)
        val (loan, payment) = loanWithPlan(user, "0.00")
        fun pay(): CommandAnswer = command(
            user, "ConfirmOccurrence",
            mapOf("occurrenceId" to pendingOccurrence(user, payment), "payingAccountId" to checking, "transferId" to UUID.randomUUID(), "interestId" to UUID.randomUUID()),
            recordedAt = tick(),
        )
        val first = pay()
        accepted(first)
        assertTrue(first.body.path("result").path("interestId").let { it.isNull || it.isMissingNode }, first.body.toString())
        assertEquals(1L, one(user, "select count(*) from app.transaction where origin = 'installment'", Long::class.java))
        assertEquals("active", one(user, "select status from app.installment_plan where account_id = ?", String::class.java, loan))
        accepted(pay())
        assertEquals("completed", one(user, "select status from app.installment_plan where account_id = ?", String::class.java, loan))
        assertEquals(0L, one(user, "select balance_minor from app.account where id = ?", Long::class.java, loan))
        assertEquals(400_000_000L, one(user, "select balance_minor from app.account where id = ?", Long::class.java, checking))
    }

    @Test
    fun `BR-PLN-012 skipping every installment ends the plan, and its planned payment keeps amount, account and dates`() {
        val user = registerUser()
        account(user, "Checking", 500_000_000)
        val (loan, payment) = loanWithPlan(user, "1.00")
        val row = asUser(user) { db ->
            db.sql("select category_id, amount_minor, payment_date::text, type, currency from app.planned_payment where id = ?").param(payment)
                .query { rs, _ -> listOf(rs.getObject(1), rs.getLong(2), rs.getString(3), rs.getString(4), rs.getString(5)) }.single()
        }
        fun update(vararg changes: Pair<String, Any?>) = command(
            user, "UpdatePlannedPayment",
            mapOf<String, Any?>(
                "id" to payment, "type" to row[3], "name" to "Car", "categoryId" to row[0], "accountId" to loan, "amountMinor" to row[1],
                "currency" to row[4], "paymentMethod" to "bank_transfer", "paymentDate" to row[2], "reminder" to "one_day",
            ) + changes,
            recordedAt = tick(),
        )
        val other = account(user, "Savings", type = "savings")
        assertEquals("BR-PLN-011", update("accountId" to other).ruleId)
        assertEquals("BR-PLN-011", update("currency" to "USD").ruleId)
        assertEquals("BR-PLN-011", update("type" to "income").ruleId)
        assertEquals("BR-PLN-011", update("paymentDate" to "2026-12-01").ruleId)
        assertEquals("BR-PLN-011", update("recurrence" to mapOf("unit" to "month", "every" to 1)).ruleId)
        assertEquals("BR-XCT-008", update("counterpartyId" to UUID.randomUUID()).ruleId)
        assertEquals("BR-PLN-006", update("reminder" to "two_days").ruleId)
        val payee = UUID.randomUUID()
        accepted(command(user, "CreateCounterparty", mapOf("id" to payee, "firstName" to "Banco", "lastName" to "Central")))
        val tag = UUID.randomUUID()
        accepted(command(user, "CreateTag", mapOf("id" to tag, "name" to "Car", "color" to "#1565C0")))
        accepted(update("counterpartyId" to payee, "tagIds" to listOf(tag)))
        assertEquals("Car:one_day:$payee", one(user, "select name || ':' || reminder || ':' || counterparty_id from app.planned_payment where id = ?", String::class.java, payment))
        assertEquals(1L, one(user, "select count(*) from app.planned_payment_tag where planned_payment_id = ?", Long::class.java, payment))

        fun skip() = command(user, "SkipOccurrence", mapOf("occurrenceId" to pendingOccurrence(user, payment)), recordedAt = tick())
        val first = skip()
        accepted(first)
        // A plan has its installments and no more: skipping creates none.
        assertEquals(0, first.body.path("result").path("occurrences").asInt(-1))
        assertEquals("active", one(user, "select status from app.installment_plan where account_id = ?", String::class.java, loan))
        accepted(skip())
        assertEquals("completed", one(user, "select status from app.installment_plan where account_id = ?", String::class.java, loan))
        assertEquals(2L, one(user, "select count(*) from app.occurrence where planned_payment_id = ? and state = 'skipped'", Long::class.java, payment))
    }

    @Test
    fun `AC-ACC-032-01 AC-ACC-032-02 AC-ACC-032-03 an account is disabled only at zero balance, loses its unconfirmed planned payments and takes no new transactions`() {
        val user = registerUser()
        val full = account(user, "Full", balance = 10_000)
        assertEquals("BR-ACC-026", command(user, "DisableAccount", mapOf("id" to full), recordedAt = tick()).ruleId)
        val empty = account(user, "Empty")
        val plan = UUID.randomUUID()
        accepted(create(user, empty, plan))
        accepted(command(user, "DisableAccount", mapOf("id" to empty), recordedAt = tick()))
        assertEquals(0L, one(user, "select count(*) from app.planned_payment where id = ?", Long::class.java, plan))
        assertEquals(true, one(user, "select disabled from app.account where id = ?", Boolean::class.java, empty))
        val expense = mapOf(
            "id" to UUID.randomUUID(), "type" to "income", "amountMinor" to 1_000, "accountId" to empty, "categoryId" to category(user, "income_salary"),
            "paymentMethod" to "bank_transfer", "tagIds" to emptyList<UUID>(),
        )
        assertEquals("BR-ACC-026", command(user, "RecordTransaction", expense, recordedAt = tick()).ruleId)
        accepted(command(user, "EnableAccount", mapOf("id" to empty), recordedAt = tick()))
        accepted(command(user, "RecordTransaction", expense, recordedAt = tick()))
    }

    @Test
    fun `AC-ACC-032-03 AC-ACC-032-05 a movement does not move to a disabled account, and a budget and a goal that had it are still changed`() {
        val user = registerUser()
        val wallet = account(user, "Wallet", balance = 900_000)
        val old = account(user, "Old", type = "savings")
        val other = account(user, "Other", type = "savings")
        fun income(id: UUID, to: UUID) = mapOf("id" to id, "type" to "income", "amountMinor" to 1_000, "accountId" to to, "categoryId" to category(user, "income_salary"), "paymentMethod" to "bank_transfer", "tagIds" to emptyList<UUID>())
        fun budget(id: UUID, vararg accounts: UUID) = mapOf(
            "id" to id, "name" to "Food", "period" to "monthly", "amountMinor" to 1_000, "currency" to "COP", "categoryIds" to emptyList<UUID>(), "accountIds" to accounts.toList(), "tagIds" to emptyList<UUID>(),
            "tendencyAlert" to false, "exceededAlert" to false,
        )
        fun goal(id: UUID, vararg accounts: UUID) = mapOf(
            "id" to id, "name" to "Trip", "targetMinor" to 100_000, "currency" to "COP", "manualSavedMinor" to 0, "desiredDate" to "2027-06-30", "color" to "#2E7D32", "icon" to "cat_finance_savings", "accountIds" to accounts.toList(), "pocketIds" to emptyList<UUID>(),
        )
        val salary = UUID.randomUUID(); val food = UUID.randomUUID(); val trip = UUID.randomUUID()
        accepted(command(user, "RecordTransaction", income(salary, wallet), recordedAt = tick()))
        accepted(command(user, "CreateBudget", budget(food, old), recordedAt = tick()))
        accepted(command(user, "CreateGoal", goal(trip, old), recordedAt = tick()))
        for (id in listOf(old, other)) accepted(command(user, "DisableAccount", mapOf("id" to id), recordedAt = tick()))
        assertEquals("BR-ACC-026", command(user, "EditTransaction", income(salary, old), recordedAt = tick()).ruleId)
        accepted(command(user, "UpdateBudget", budget(food, old), recordedAt = tick()))
        accepted(command(user, "UpdateGoal", goal(trip, old), recordedAt = tick()))
        assertEquals("BR-ACC-026", command(user, "UpdateBudget", budget(food, old, other), recordedAt = tick()).ruleId)
        assertEquals("BR-ACC-026", command(user, "UpdateGoal", goal(trip, old, other), recordedAt = tick()).ruleId)
    }
}
