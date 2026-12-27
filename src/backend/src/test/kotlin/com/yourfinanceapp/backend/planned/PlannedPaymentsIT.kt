package com.yourfinanceapp.backend.planned

import com.yourfinanceapp.backend.planned.application.PlannedPaymentsJob
import com.yourfinanceapp.backend.support.CommandAnswer
import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestUser
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.springframework.beans.factory.annotation.Autowired

/** Planned payments: create, edit, delete, confirm and skip (PLN), and their occurrences (ADR-0024). */
class PlannedPaymentsIT : IntegrationTest() {
    @Autowired private lateinit var job: PlannedPaymentsJob

    private class Occurrence(val id: UUID, val due: LocalDate, val state: String, val transactionId: UUID?, val rate: BigDecimal?)

    /** 10:00 in Bogotá on [day]; each call one minute later, so the ledger order follows the calls. */
    private var minute = 0L
    private fun at(day: String): Instant = Instant.parse("${day}T15:00:00Z").plusSeconds(60 * ++minute)

    private fun account(user: TestUser, name: String, balance: Long, currency: String = "COP", type: String = "checking", extra: Map<String, Any?> = emptyMap()): UUID = UUID.randomUUID().also { id ->
        val answer = command(
            user, "CreateAccount",
            mapOf("id" to id, "name" to name, "description" to name, "type" to type, "currency" to currency, "color" to "#2E7D32", "initialBalanceMinor" to balance) + extra,
            recordedAt = Instant.parse("2025-12-01T12:00:00Z"),
        )
        assertEquals("accepted", answer.outcome, answer.body.toString())
    }

    private fun category(user: TestUser, key: String): UUID =
        asUser(user) { it.sql("select id from app.category where default_key = ?").param(key).query(UUID::class.java).single() }

    private fun planned(
        user: TestUser,
        accountId: UUID,
        day: String,
        paymentDate: String,
        name: String = "Rent",
        amount: Long = 150_000_000,
        recurrence: Map<String, Any?>? = null,
        type: String = "expense",
        currency: String = "COP",
        id: UUID = UUID.randomUUID(),
        command: String = "CreatePlannedPayment",
    ): CommandAnswer = command(
        user, command,
        mapOf(
            "id" to id, "type" to type, "name" to name, "categoryId" to category(user, if (type == "expense") "housing_rent" else "income_salary"),
            "accountId" to accountId, "amountMinor" to amount, "currency" to currency, "paymentMethod" to "bank_transfer",
            "paymentDate" to paymentDate, "reminder" to "none", "recurrence" to recurrence,
        ),
        recordedAt = at(day),
    )

    private fun created(answer: CommandAnswer) = assertEquals("accepted", answer.outcome, answer.body.toString())

    private fun occurrences(user: TestUser, paymentId: UUID): List<Occurrence> = asUser(user) { db ->
        db.sql("select id, due_date, state, transaction_id, effective_rate from app.occurrence where planned_payment_id = ? order by due_date")
            .param(paymentId).query { rs, _ ->
                Occurrence(rs.getObject(1, UUID::class.java), rs.getObject(2, LocalDate::class.java), rs.getString(3), rs.getObject(4, UUID::class.java), rs.getBigDecimal(5))
            }.list()
    }

    private fun confirm(user: TestUser, occurrence: UUID, day: String, amount: Long? = null, transaction: UUID = UUID.randomUUID()): CommandAnswer =
        command(user, "ConfirmOccurrence", mapOf("occurrenceId" to occurrence, "transactionId" to transaction, "amountMinor" to amount), recordedAt = at(day))

    private fun skip(user: TestUser, occurrence: UUID, day: String) = command(user, "SkipOccurrence", mapOf("occurrenceId" to occurrence), recordedAt = at(day))

    private fun balance(user: TestUser, accountId: UUID): Long =
        asUser(user) { it.sql("select balance_minor from app.account where id = ?").param(accountId).query(Long::class.java).single() }

    private fun amount(user: TestUser, transaction: UUID): Long =
        asUser(user) { it.sql("select amount_minor from app.transaction where id = ?").param(transaction).query(Long::class.java).single() }

    private val monthly = mapOf("unit" to "month", "every" to 1, "end" to "never")

    @Test
    fun `AC-PLN-001-01 one-time expense`() {
        val user = registerUser()
        val checking = account(user, "Checking", 500_000_000)
        val id = UUID.randomUUID()
        created(planned(user, checking, "2026-03-10", "2026-03-20", "Insurance", 30_000_000, id = id))
        assertEquals(listOf(LocalDate.parse("2026-03-20") to "pending"), occurrences(user, id).map { it.due to it.state })
        // AC-PLN-001-02: not before the day it is created.
        assertEquals("BR-PLN-002", planned(user, checking, "2026-03-10", "2026-03-09").ruleId)
        created(planned(user, checking, "2026-03-10", "2026-03-10", "Today"))
        // AC-PLN-001-07: the name has 1 to 30 characters.
        assertEquals("BR-PLN-001", planned(user, checking, "2026-03-10", "2026-03-20", "A".repeat(31)).ruleId)
    }

    @Test
    fun `AC-PLN-001-03 account types by type`() {
        val user = registerUser()
        val card = account(user, "Visa", 0, type = "credit_card", extra = mapOf("creditLimitMinor" to 100_000_000, "interestRate" to "24.00", "rateType" to "namv"))
        assertEquals("BR-TRX-003", planned(user, card, "2026-03-10", "2026-03-20", type = "income").ruleId)
        // AC-PLN-007-03: N is 1 to 99.
        val checking = account(user, "Checking", 0)
        assertEquals("BR-PLN-004", planned(user, checking, "2026-03-10", "2026-03-20", recurrence = mapOf("unit" to "day", "every" to 100)).ruleId)
        created(planned(user, checking, "2026-03-10", "2026-03-20", recurrence = mapOf("unit" to "day", "every" to 99)))
    }

    @Test
    fun `ADR-0024 device and server derive the same occurrence ids`() {
        val user = registerUser()
        val checking = account(user, "Checking", 0)
        // The same planned payment id and dates as the rules and the device tests.
        val id = UUID.fromString("7f5d1c9e-2c4b-4c1e-9d2a-3b6f0a8e1d42")
        created(planned(user, checking, "2026-03-10", "2026-03-20", recurrence = monthly, id = id))
        val found = occurrences(user, id)
        assertEquals("e52296e8-42a7-3dae-8570-6002f9bf15ad", found[0].id.toString())
        assertEquals("bb8ac384-8746-30ac-b310-545101aff586", found[1].id.toString())
        // 12 months ahead: 2026-03-20 to 2027-03-10 holds 12 monthly dates.
        assertEquals(LocalDate.parse("2027-02-20"), found.last().due)
        assertEquals(12, found.size)
    }

    @Test
    fun `ADR-0024 completing the horizon twice adds nothing twice`() {
        val user = registerUser()
        val checking = account(user, "Checking", 0)
        val id = UUID.randomUUID()
        created(planned(user, checking, "2026-03-10", "2026-03-20", recurrence = monthly, id = id))
        val day = LocalDate.parse("2026-06-25")
        val first = job.run(day)
        assertTrue(first >= 4)
        assertEquals(0, job.run(day))
        val dates = occurrences(user, id).map { it.due }
        assertEquals(dates.distinct(), dates)
        assertEquals(LocalDate.parse("2027-06-20"), dates.last())
        // An endless daily recurrence stops at 99 occurrences ahead.
        val daily = UUID.randomUUID()
        created(planned(user, checking, "2026-03-10", "2026-03-10", "Coffee", 500_000, mapOf("unit" to "day"), id = daily))
        assertEquals(99, occurrences(user, daily).size)
    }

    @Test
    fun `AC-PLN-003-01 future only`() {
        val user = registerUser()
        val checking = account(user, "Checking", 1_000_000_000)
        val rent = UUID.randomUUID()
        created(planned(user, checking, "2026-01-01", "2026-01-05", recurrence = monthly, id = rent))
        val january = occurrences(user, rent)[0]
        val february = occurrences(user, rent)[1]
        val jan = UUID.randomUUID()
        val feb = UUID.randomUUID()
        created(confirm(user, january.id, "2026-01-05", transaction = jan))
        created(confirm(user, february.id, "2026-02-05", transaction = feb))
        created(planned(user, checking, "2026-03-01", "2026-01-05", amount = 160_000_000, recurrence = monthly, id = rent, command = "UpdatePlannedPayment"))
        val march = UUID.randomUUID()
        created(confirm(user, occurrences(user, rent)[2].id, "2026-03-05", transaction = march))
        assertEquals(listOf(150_000_000L, 150_000_000L, 160_000_000L), listOf(jan, feb, march).map { amount(user, it) })
        // AC-PLN-003-02: an empty name is rejected.
        assertEquals("BR-PLN-001", planned(user, checking, "2026-03-06", "2026-01-05", "", recurrence = monthly, id = rent, command = "UpdatePlannedPayment").ruleId)
    }

    @Test
    fun `BR-PLN-009 a new schedule replaces only the future pending occurrences`() {
        val user = registerUser()
        val checking = account(user, "Checking", 1_000_000_000)
        val rent = UUID.randomUUID()
        created(planned(user, checking, "2026-01-01", "2026-01-10", recurrence = monthly, id = rent))
        created(confirm(user, occurrences(user, rent)[0].id, "2026-01-10"))
        created(skip(user, occurrences(user, rent)[1].id, "2026-02-10"))
        // On 2026-03-12 the March occurrence is overdue; from then on the rent is due on the 15th.
        created(planned(user, checking, "2026-03-12", "2026-01-10", recurrence = monthly + ("monthDay" to 15), id = rent, command = "UpdatePlannedPayment"))
        val found = occurrences(user, rent)
        assertEquals(listOf("confirmed", "skipped", "pending"), found.take(3).map { it.state })
        assertEquals(listOf("2026-01-10", "2026-02-10", "2026-03-10", "2026-03-15", "2026-04-15"), found.take(5).map { it.due.toString() })
        assertTrue(found.drop(3).all { it.due.dayOfMonth == 15 && it.state == "pending" })
    }

    @Test
    fun `AC-PLN-004-01 confirmed remain`() {
        val user = registerUser()
        val checking = account(user, "Checking", 1_000_000_000)
        val gym = UUID.randomUUID()
        created(planned(user, checking, "2026-01-01", "2026-01-02", "Gym", 10_000_000, monthly, id = gym))
        val transactions = (0..2).map { month ->
            UUID.randomUUID().also { created(confirm(user, occurrences(user, gym)[month].id, "2026-0${month + 1}-02", transaction = it)) }
        }
        created(command(user, "DeletePlannedPayment", mapOf("id" to gym), recordedAt = at("2026-03-03")))
        assertEquals(emptyList(), occurrences(user, gym).map { it.due })
        val kept = asUser(user) { db ->
            db.sql("select count(*) from app.transaction where origin = 'planned_payment' and not deleted and id in (?, ?, ?)").params(transactions).query(Long::class.java).single()
        }
        assertEquals(3L, kept)
    }

    @Test
    fun `AC-PLN-005-01 confirm with adjusted amount`() {
        val user = registerUser()
        val checking = account(user, "Checking", 50_000_000)
        val electricity = UUID.randomUUID()
        created(planned(user, checking, "2026-03-10", "2026-03-20", "Electricity", 12_000_000, id = electricity))
        val occurrence = occurrences(user, electricity).single()
        val transaction = UUID.randomUUID()
        // AC-PLN-005-02: before its due date, recorded with the time of the confirmation.
        created(confirm(user, occurrence.id, "2026-03-15", 13_450_000, transaction))
        assertEquals(36_550_000L, balance(user, checking))
        val origin = asUser(user) { db ->
            db.sql("select origin || ':' || origin_ref || ':' || note from app.transaction where id = ?").param(transaction).query(String::class.java).single()
        }
        assertEquals("planned_payment:${occurrence.id}:Electricity", origin)
        assertEquals("confirmed", occurrences(user, electricity).single().state)
        assertEquals("FR-PLN-005", confirm(user, occurrence.id, "2026-03-16").ruleId)
    }

    @Test
    fun `AC-PLN-005-03 insufficient balance`() {
        val user = registerUser()
        val checking = account(user, "Checking", 10_000_000)
        val rent = UUID.randomUUID()
        created(planned(user, checking, "2026-03-10", "2026-03-20", id = rent))
        assertEquals("rejected", confirm(user, occurrences(user, rent).single().id, "2026-03-20").outcome)
        assertEquals("pending", occurrences(user, rent).single().state)
        assertEquals(10_000_000L, balance(user, checking))
    }

    @Test
    fun `AC-PLN-005-05 same rules as any transaction`() {
        val user = registerUser()
        val checking = account(user, "Checking", 1_000_000_000)
        val rent = UUID.randomUUID()
        created(planned(user, checking, "2026-03-10", "2026-03-20", id = rent))
        val occurrence = occurrences(user, rent).single()
        val transaction = UUID.randomUUID()
        created(confirm(user, occurrence.id, "2026-03-20", transaction = transaction))
        // While it is the latest, deleting it returns the occurrence to pending.
        created(command(user, "DeleteTransaction", mapOf("id" to transaction), recordedAt = at("2026-03-21")))
        assertEquals("pending" to null, occurrences(user, rent).single().let { it.state to it.transactionId })
        val again = UUID.randomUUID()
        created(confirm(user, occurrence.id, "2026-03-22", transaction = again))
        created(
            command(
                user, "RecordTransaction",
                mapOf("id" to UUID.randomUUID(), "type" to "expense", "amountMinor" to 100_000, "accountId" to checking, "categoryId" to category(user, "housing_rent"), "paymentMethod" to "cash"),
                recordedAt = at("2026-03-23"),
            ),
        )
        // Now only note, category and tags.
        assertEquals("rejected", command(user, "DeleteTransaction", mapOf("id" to again), recordedAt = at("2026-03-24")).outcome)
        created(command(user, "ReclassifyTransaction", mapOf("id" to again, "note" to "March rent", "categoryId" to category(user, "housing_rent")), recordedAt = at("2026-03-24")))
    }

    @Test
    fun `AC-PLN-005-11 planned amount in another currency`() {
        val user = registerUser()
        asUser(user) { it.sql("insert into app.user_currency (user_id, code) values (?, 'EUR') on conflict do nothing").param(user.id).update() }
        val checking = account(user, "Checking", 100_000_000)
        val hosting = UUID.randomUUID()
        created(planned(user, checking, "2026-03-10", "2026-03-20", "Hosting", 10_000, currency = "USD", id = hosting))
        val occurrence = occurrences(user, hosting).single()
        assertEquals("BR-PLN-010", confirm(user, occurrence.id, "2026-03-20").ruleId)
        created(confirm(user, occurrence.id, "2026-03-20", 40_000_000))
        assertEquals(60_000_000L, balance(user, checking))
        // 100.00 USD for 400,000.00 COP.
        assertEquals(0, BigDecimal("0.00025").compareTo(occurrences(user, hosting).single().rate))
        // The expense keeps what was planned (BR-TRX-027).
        val kept = asUser(user) { it.sql("select original_amount_minor, original_currency from app.transaction where origin = 'planned_payment'").query { rs, _ -> rs.getLong(1) to rs.getString(2)?.trim() }.single() }
        assertEquals(10_000L to "USD", kept)
        // A currency the user does not have is rejected.
        assertEquals("FR-CUR-002", planned(user, checking, "2026-03-10", "2026-03-20", "Gift", 10_000, currency = "JPY").ruleId)
    }

    @Test
    fun `AC-PLN-005-12 planned amount adjusted in its own currency`() {
        val user = registerUser()
        val checking = account(user, "Checking", 100_000_000)
        val hosting = UUID.randomUUID()
        created(planned(user, checking, "2026-03-10", "2026-03-20", "Hosting", 10_000, currency = "USD", id = hosting))
        val occurrence = occurrences(user, hosting).single()
        fun adjusted(original: Long) = command(user, "ConfirmOccurrence", mapOf("occurrenceId" to occurrence.id, "transactionId" to UUID.randomUUID(), "amountMinor" to 44_000_000, "originalAmountMinor" to original),
            recordedAt = at("2026-03-20"))
        assertEquals("BR-TRX-001", adjusted(0).ruleId)
        // The bill came for 110.00 USD: 440,000.00 COP leave the account and the expense keeps the 110.00 USD.
        created(adjusted(11_000))
        assertEquals(56_000_000L, balance(user, checking))
        assertEquals(0, BigDecimal("0.00025").compareTo(occurrences(user, hosting).single().rate))
        val kept = asUser(user) { it.sql("select original_amount_minor, original_currency from app.transaction where origin = 'planned_payment'").query { rs, _ -> rs.getLong(1) to rs.getString(2)?.trim() }.single() }
        assertEquals(11_000L to "USD", kept)
    }

    @Test
    fun `AC-PLN-008-01 skip`() {
        val user = registerUser()
        val checking = account(user, "Checking", 1_000_000_000)
        val water = UUID.randomUUID()
        created(planned(user, checking, "2026-03-01", "2026-03-10", "Water bill", 8_000_000, monthly + ("end" to "after_count") + ("count" to 3), id = water))
        assertEquals(3, occurrences(user, water).size)
        created(confirm(user, occurrences(user, water)[0].id, "2026-03-10"))
        created(skip(user, occurrences(user, water)[1].id, "2026-04-10"))
        assertEquals("FR-PLN-008", skip(user, occurrences(user, water)[1].id, "2026-04-11").ruleId)
        // AC-PLN-008-02: the skipped one counts toward the end: one more remains.
        assertEquals(listOf("confirmed", "skipped", "pending"), occurrences(user, water).map { it.state })
        assertEquals(1_000_000_000L - 8_000_000, balance(user, checking))
    }

    private fun confirmFrom(user: TestUser, occurrence: UUID, day: String, extra: Map<String, Any?>, transaction: UUID = UUID.randomUUID()) =
        command(user, "ConfirmOccurrence", mapOf("occurrenceId" to occurrence, "transactionId" to transaction) + extra, recordedAt = at(day))

    @Test
    fun `AC-PLN-012-01 AC-PLN-012-02 a planned payment is charged to the account chosen when it is confirmed`() {
        val user = registerUser()
        val checking = account(user, "Checking", 1_000_000)
        val savings = account(user, "Savings", 90_000_000, type = "savings")
        val dollars = account(user, "Dollars", 100_000, currency = "USD", type = "savings")
        val id = UUID.randomUUID()
        created(planned(user, checking, "2026-03-10", "2026-03-20", "Electricity", 40_000_000, monthly, id = id))
        val (first, second) = occurrences(user, id)
        val paid = UUID.randomUUID()
        created(confirmFrom(user, first.id, "2026-03-20", mapOf("payingAccountId" to savings, "paymentMethod" to "cash"), paid))
        assertEquals(listOf(1_000_000L, 50_000_000L), listOf(balance(user, checking), balance(user, savings)))
        // The plan keeps its account, and the expense is the latest of the one that paid.
        assertEquals(checking, asUser(user) { it.sql("select account_id from app.planned_payment where id = ?").param(id).query(UUID::class.java).single() })
        created(command(user, "DeleteTransaction", mapOf("id" to paid), recordedAt = at("2026-03-21")))
        assertEquals("pending", occurrences(user, id).first().state)
        assertEquals(90_000_000L, balance(user, savings))
        // In another currency, what leaves the account is needed (BR-PLN-010).
        assertEquals("BR-PLN-010", confirmFrom(user, second.id, "2026-04-20", mapOf("payingAccountId" to dollars)).ruleId)
        created(confirmFrom(user, second.id, "2026-04-20", mapOf("payingAccountId" to dollars, "amountMinor" to 10_000, "originalAmountMinor" to 40_000_000)))
        assertEquals(90_000L, balance(user, dollars))
        assertEquals("BR-XCT-008", confirmFrom(user, first.id, "2026-04-21", mapOf("payingAccountId" to UUID.randomUUID())).ruleId)
    }

    private fun transfer(user: TestUser, from: UUID, to: UUID?, id: UUID = UUID.randomUUID(), currency: String = "COP", extra: Map<String, Any?> = emptyMap(), command: String = "CreatePlannedPayment") = command(
        user, command,
        mapOf("id" to id, "type" to "transfer", "name" to "Savings", "accountId" to from, "destinationAccountId" to to, "amountMinor" to 20_000_000, "currency" to currency,
            "paymentDate" to "2026-03-20", "reminder" to "same_day", "recurrence" to monthly) + extra,
        recordedAt = at("2026-03-10"),
    )

    @Test
    fun `AC-PLN-013-01 AC-PLN-013-03 a planned transfer moves the money between two accounts when it is confirmed`() {
        val user = registerUser()
        val checking = account(user, "Checking", 100_000_000)
        val savings = account(user, "Savings", 0, type = "savings")
        val dollars = account(user, "Dollars", 0, currency = "USD", type = "savings")
        val id = UUID.randomUUID()
        created(transfer(user, checking, savings, id))
        val (first, second, third) = occurrences(user, id)
        val moved = UUID.randomUUID()
        created(confirm(user, first.id, "2026-03-20", transaction = moved))
        assertEquals(listOf(80_000_000L, 20_000_000L), listOf(balance(user, checking), balance(user, savings)))
        val stored = asUser(user) { it.sql("select type || ':' || origin || ':' || payment_method || ':' || note from app.transaction where id = ?").param(moved).query(String::class.java).single() }
        assertEquals("transfer:planned_payment:bank_transfer:Savings", stored)
        // It can be edited like any other: now it goes to an account in dollars, and what arrives is needed.
        created(transfer(user, checking, dollars, id, command = "UpdatePlannedPayment"))
        assertEquals("BR-TRX-002", confirm(user, second.id, "2026-04-20").ruleId)
        created(confirmFrom(user, second.id, "2026-04-20", mapOf("destinationAmountMinor" to 5_000)))
        assertEquals(listOf(60_000_000L, 5_000L), listOf(balance(user, checking), balance(user, dollars)))
        // From another account of the user.
        created(confirmFrom(user, third.id, "2026-05-20", mapOf("payingAccountId" to savings, "destinationAmountMinor" to 5_000)))
        assertEquals(0L, balance(user, savings))
        // BR-ACC-009: the account it goes to is not deleted while it is planned.
        assertEquals("BR-ACC-009", command(user, "DeleteAccount", mapOf("id" to dollars), recordedAt = at("2026-05-21")).ruleId)
    }

    @Test
    fun `AC-PLN-013-02 what a planned transfer cannot be`() {
        val user = registerUser()
        val checking = account(user, "Checking", 100_000_000)
        val savings = account(user, "Savings", 0, type = "savings")
        val card = account(user, "Visa", 0, type = "credit_card", extra = mapOf("creditLimitMinor" to 100_000_000, "interestRate" to "24.00", "rateType" to "namv"))
        assertEquals("BR-PLN-019", transfer(user, card, savings).ruleId)
        assertEquals("BR-PLN-019", transfer(user, checking, savings, currency = "USD").ruleId)
        assertEquals("BR-TRX-002", transfer(user, checking, null).ruleId)
        assertEquals("BR-TRX-004", transfer(user, checking, checking).ruleId)
        assertEquals("BR-TRX-024", transfer(user, checking, savings, extra = mapOf("categoryId" to category(user, "housing_rent"))).ruleId)
        assertEquals("BR-XCT-008", transfer(user, checking, UUID.randomUUID()).ruleId)
        assertEquals("BR-PLN-019", transfer(user, checking, savings, extra = mapOf("type" to "expense", "categoryId" to category(user, "housing_rent"), "paymentMethod" to "bank_transfer")).ruleId)
        // To a card it pays it.
        created(transfer(user, checking, card))
    }

    @Test
    fun `BR-PLN-018 the handling fee of a card is charged where the card says`() {
        val user = registerUser()
        val checking = account(user, "Checking", 100_000_000)
        val savings = account(user, "Savings", 100_000_000, type = "savings")
        val card = UUID.randomUUID()
        created(command(user, "CreateCard", mapOf("id" to card, "kind" to "debit", "name" to "Debit", "accountId" to checking), recordedAt = at("2026-03-09")))
        val id = UUID.randomUUID()
        created(command(user, "CreatePlannedPayment", mapOf("id" to id, "type" to "expense", "name" to "Fee", "categoryId" to category(user, "housing_rent"), "accountId" to checking, "amountMinor" to 1_500_000, "currency" to "COP",
            "paymentMethod" to "bank_transfer", "paymentDate" to "2026-03-20", "reminder" to "none", "recurrence" to monthly, "cardId" to card), recordedAt = at("2026-03-10")))
        assertEquals("BR-PLN-018", confirmFrom(user, occurrences(user, id).first().id, "2026-03-20", mapOf("payingAccountId" to savings)).ruleId)
    }
}
