package com.yourfinanceapp.backend.installments

import com.yourfinanceapp.backend.installments.application.InstallmentPlans
import com.yourfinanceapp.backend.support.CommandAnswer
import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestUser
import com.yourfinanceapp.rules.planned.OccurrenceIds
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Installments as planned payment occurrences and their confirmation (FR-ACC-014, FR-ACC-015, FR-PLN-005). */
class InstallmentPlansIT : IntegrationTest() {
    private class Occurrence(val id: UUID, val due: LocalDate, val principal: Long, val interest: Long, val state: String, val transactionId: UUID?)

    private val purchaseTime = Instant.parse("2026-01-15T17:00:00Z")
    private var clock: Instant = Instant.parse("2026-02-01T12:00:00Z")
    private fun tick(): Instant = clock.plusSeconds(60).also { clock = it }

    private fun account(user: TestUser, name: String, type: String = "checking", balance: Long = 0, extra: Map<String, Any?> = emptyMap(), at: Instant = purchaseTime.minusSeconds(3_600)): UUID {
        val id = UUID.randomUUID()
        val answer = command(
            user, "CreateAccount",
            mapOf("id" to id, "name" to name, "description" to name, "type" to type, "currency" to "COP", "color" to "#2E7D32", "initialBalanceMinor" to balance) + extra,
            recordedAt = at,
        )
        assertEquals("accepted", answer.outcome, answer.body.toString())
        return id
    }

    /** The card of AC-ACC-014-01, whose installments go down. */
    private fun visa(user: TestUser) = account(user, "Visa", "credit_card", extra = mapOf("creditLimitMinor" to 500_000_000, "interestRate" to "24.00", "rateType" to "namv")).also { goesDown(user, it) }

    private fun loan(user: TestUser, rate: String, debt: Long = 1_000_000_000, type: String = "loan", term: Int = 12) =
        account(user, "Car loan", type, -debt, mapOf("interestRate" to rate, "rateType" to "mv", "termMonths" to term), at = purchaseTime)

    private fun category(user: TestUser, key: String): UUID =
        asUser(user) { it.sql("select id from app.category where default_key = ?").param(key).query(UUID::class.java).single() }

    /** The purchase of AC-ACC-014-01: 1,200,000.00 in 3 installments on 2026-01-15. */
    private fun purchase(user: TestUser, card: UUID, amount: Long = 120_000_000, installments: Int = 3, note: String? = null, at: Instant = purchaseTime): UUID {
        val id = UUID.randomUUID()
        val answer = command(
            user, "RecordTransaction",
            mapOf(
                "id" to id, "type" to "expense", "amountMinor" to amount, "accountId" to card, "categoryId" to category(user, "food_drinks_restaurant"),
                "paymentMethod" to "credit_card", "installments" to installments, "note" to note,
            ),
            recordedAt = at,
        )
        assertEquals("accepted", answer.outcome, answer.body.toString())
        return id
    }

    private fun occurrences(user: TestUser, accountId: UUID): List<Occurrence> = asUser(user) { db ->
        db.sql(
            """
            select o.id, o.due_date, o.principal_minor, o.interest_minor, o.state, o.transaction_id
            from app.occurrence o join app.planned_payment pp on pp.id = o.planned_payment_id
            where pp.account_id = ? and pp.installment_plan_id is not null order by o.due_date
            """,
        ).param(accountId).query { rs, _ ->
            Occurrence(rs.getObject(1, UUID::class.java), rs.getObject(2, LocalDate::class.java), rs.getLong(3), rs.getLong(4), rs.getString(5), rs.getObject(6, UUID::class.java))
        }.list()
    }

    private fun confirm(user: TestUser, occurrence: UUID, paying: UUID, transfer: UUID = UUID.randomUUID(), interest: UUID = UUID.randomUUID()): CommandAnswer =
        command(user, "ConfirmOccurrence", mapOf("occurrenceId" to occurrence, "payingAccountId" to paying, "transferId" to transfer, "interestId" to interest), recordedAt = tick())

    private fun balance(user: TestUser, accountId: UUID): Long =
        asUser(user) { it.sql("select balance_minor from app.account where id = ?").param(accountId).query(Long::class.java).single() }

    private fun planStatus(user: TestUser, accountId: UUID): String? =
        asUser(user) { it.sql("select status from app.installment_plan where account_id = ?").param(accountId).query(String::class.java).list().firstOrNull() }

    @Test
    fun `AC-ACC-014-01 installments that go down`() {
        val user = registerUser()
        val card = visa(user)
        val id = purchase(user, card)
        val found = occurrences(user, card)
        // One occurrence per installment, with its principal and interest, all pending.
        assertEquals(listOf("2026-02-15", "2026-03-15", "2026-04-15"), found.map { it.due.toString() })
        assertEquals(listOf(40_000_000L to 2_400_000L, 40_000_000L to 1_600_000L, 40_000_000L to 800_000L), found.map { it.principal to it.interest })
        assertTrue(found.all { it.state == "pending" })
        // BR-PLN-011: one planned payment of the plan, for the card, and each installment points at its occurrence.
        val planId = InstallmentPlans.planId(id)
        val linked = asUser(user) { db ->
            db.sql(
                """
                select (select count(*) from app.planned_payment where installment_plan_id = ? and account_id = ? and amount_minor = 42400000) = 1
                   and (select count(*) from app.installment i join app.occurrence o on o.id = i.occurrence_id
                        where i.plan_id = ? and o.due_date = i.due_date and o.principal_minor = i.principal_minor) = 3
                """,
            ).params(planId, card, planId).query(Boolean::class.java).single()
        }
        assertTrue(linked)
        assertEquals(UUID.fromString(OccurrenceIds.of(InstallmentPlans.plannedPaymentId(planId).toString(), found.first().due)), found.first().id)
    }

    @Test
    fun `AC-ACC-014-03 single installment without interest`() {
        val user = registerUser()
        val card = visa(user)
        purchase(user, card, installments = 1)
        assertTrue(occurrences(user, card).isEmpty())
    }

    @Test
    fun `AC-ACC-014-05 plan keeps its rate`() {
        val user = registerUser()
        val card = visa(user)
        purchase(user, card)
        val answer = command(
            user, "UpdateAccount",
            mapOf("id" to card, "name" to "Visa", "description" to "Visa", "type" to "credit_card", "currency" to "COP", "color" to "#2E7D32", "creditLimitMinor" to 500_000_000, "interestRate" to "30.00", "rateType" to "namv"),
        )
        assertEquals("accepted", answer.outcome, answer.body.toString())
        assertEquals(listOf(2_400_000L, 1_600_000L, 800_000L), occurrences(user, card).map { it.interest })
    }

    @Test
    fun `AC-ACC-009-04 a new rate spares the plans that already exist`() {
        val user = registerUser()
        val card = visa(user)
        purchase(user, card)
        val answer = command(
            user, "UpdateAccount",
            mapOf("id" to card, "name" to "Visa", "description" to "Visa", "type" to "credit_card", "currency" to "COP", "color" to "#2E7D32", "creditLimitMinor" to 500_000_000, "interestRate" to "30.00", "rateType" to "namv"),
        )
        assertEquals("accepted", answer.outcome, answer.body.toString())
        purchase(user, card, amount = 60_000_000, installments = 2, at = purchaseTime.plusSeconds(60))
        // The old plan keeps 2 % a month; the new one of 600,000.00 in 2 installments uses 2.5 %.
        val found = occurrences(user, card)
        assertEquals(listOf(2_400_000L, 1_600_000L, 800_000L), found.filter { it.principal == 40_000_000L }.map { it.interest })
        assertEquals(listOf(1_500_000L, 750_000L), found.filter { it.principal == 30_000_000L }.map { it.interest })
    }

    @Test
    fun `AC-ACC-014-06 confirming an installment`() {
        val user = registerUser()
        val card = visa(user)
        val checking = account(user, "Checking", balance = 100_000_000)
        purchase(user, card)
        val first = occurrences(user, card).first()
        val transfer = UUID.randomUUID()
        val interest = UUID.randomUUID()
        val answer = confirm(user, first.id, checking, transfer, interest)
        assertEquals("accepted", answer.outcome, answer.body.toString())
        assertEquals(57_600_000L, balance(user, checking))
        assertEquals(-80_000_000L, balance(user, card))
        val recorded = asUser(user) { db ->
            db.sql(
                """
                select (select type = 'transfer' and amount_minor = 40000000 and source_account_id = ? and destination_account_id = ?
                               and origin = 'installment' and origin_ref = ? from app.transaction where id = ?)
                   and (select type = 'expense' and amount_minor = 2400000 and account_id = ? and category_id = ?
                               and origin = 'installment' and origin_ref = ? from app.transaction where id = ?)
                """,
            ).params(checking, card, first.id, transfer, checking, category(user, "financial_expenses_loans_interest"), first.id, interest)
                .query(Boolean::class.java).single()
        }
        assertTrue(recorded)
        val after = occurrences(user, card)
        assertEquals(listOf("confirmed", "pending", "pending"), after.map { it.state })
        assertEquals(transfer, after.first().transactionId)
        assertEquals("active", planStatus(user, card))
        // An occurrence is confirmed once.
        val again = confirm(user, first.id, checking)
        assertEquals("FR-PLN-005", again.ruleId)
        assertEquals(57_600_000L, balance(user, checking))
    }

    @Test
    fun `AC-PLN-005-04 installment split`() {
        val user = registerUser()
        val card = visa(user)
        val checking = account(user, "Checking", balance = 100_000_000)
        purchase(user, card)
        assertEquals("accepted", confirm(user, occurrences(user, card).first().id, checking).outcome)
        val recorded = asUser(user) { db ->
            db.sql("select type || ':' || amount_minor from app.transaction where origin = 'installment' order by type desc").query(String::class.java).list()
        }
        assertEquals(listOf("transfer:40000000", "expense:2400000"), recorded)
    }

    @Test
    fun `AC-PLN-005-10 installment paid from an account in another currency`() {
        val user = registerUser()
        val card = visa(user)
        val dollars = account(user, "Dollars", "savings", 100_000, mapOf("currency" to "USD"))
        purchase(user, card)
        val first = occurrences(user, card).first()
        // Without the converted amounts it cannot be recorded.
        assertEquals("BR-PLN-010", confirm(user, first.id, dollars).ruleId)
        val transfer = UUID.randomUUID()
        val answer = command(
            user, "ConfirmOccurrence",
            mapOf("occurrenceId" to first.id, "payingAccountId" to dollars, "transferId" to transfer, "interestId" to UUID.randomUUID(), "paidPrincipalMinor" to 10_000, "paidInterestMinor" to 600),
            recordedAt = tick(),
        )
        assertEquals("accepted", answer.outcome, answer.body.toString())
        // 1,000.00 USD - 100.00 - 6.00; the debt goes down by the principal in its own currency.
        assertEquals(89_400L, balance(user, dollars))
        assertEquals(-80_000_000L, balance(user, card))
        val stored = asUser(user) { db ->
            db.sql("select amount_minor || ':' || destination_amount_minor from app.transaction where id = ?").param(transfer).query(String::class.java).single()
        }
        assertEquals("10000:40000000", stored)
        assertEquals("confirmed", occurrences(user, card).first().state)
        // The rate of the interest is kept with the occurrence: 24,000.00 COP for 6.00 USD.
        val rate = asUser(user) { it.sql("select effective_rate from app.occurrence where id = ?").param(first.id).query(java.math.BigDecimal::class.java).single() }
        assertEquals(0, java.math.BigDecimal("4000").compareTo(rate))
    }

    @Test
    fun `AC-PLN-003-03 installment locked`() {
        val user = registerUser()
        val card = visa(user)
        purchase(user, card)
        val row = asUser(user) { db ->
            db.sql("select id, category_id, amount_minor, payment_date from app.planned_payment where account_id = ?").param(card)
                .query { rs, _ -> listOf(rs.getObject(1), rs.getObject(2), rs.getLong(3), rs.getObject(4).toString()) }.single()
        }
        fun update(amount: Long, name: String) = command(
            user, "UpdatePlannedPayment",
            mapOf(
                "id" to row[0], "type" to "expense", "name" to name, "categoryId" to row[1], "accountId" to card, "amountMinor" to amount,
                "currency" to "COP", "paymentMethod" to "bank_transfer", "paymentDate" to row[3], "reminder" to "one_day",
            ),
            recordedAt = tick(),
        )
        assertEquals("BR-PLN-011", update(row[2] as Long + 100, "Visa · Restaurant, fast food").ruleId)
        assertEquals("BR-PLN-011", command(user, "DeletePlannedPayment", mapOf("id" to row[0]), recordedAt = tick()).ruleId)
        // The name, the reminder and the tags can change; a name the user writes stays (BR-PLN-014).
        val answer = update(row[2] as Long, "My laptop")
        assertEquals("accepted", answer.outcome, answer.body.toString())
        val stored = asUser(user) { it.sql("select name || ':' || name_auto from app.planned_payment where id = ?").param(row[0]).query(String::class.java).single() }
        assertEquals("My laptop:false", stored)
        assertEquals(3, occurrences(user, card).size)
    }

    @Test
    fun `AC-PLN-005-03 insufficient balance`() {
        val user = registerUser()
        val card = visa(user)
        // Enough for the principal and not for the interest: nothing is recorded.
        val checking = account(user, "Checking", balance = 41_000_000)
        purchase(user, card)
        val first = occurrences(user, card).first()
        val answer = confirm(user, first.id, checking)
        assertEquals("rejected", answer.outcome)
        assertEquals("BR-ACC-004", answer.ruleId)
        assertEquals(41_000_000L, balance(user, checking))
        assertEquals(-120_000_000L, balance(user, card))
        assertEquals("pending", occurrences(user, card).first().state)
        assertEquals(0L, asUser(user) { it.sql("select count(*) from app.transaction where origin = 'installment'").query(Long::class.java).single() })
    }

    @Test
    fun `AC-ACC-014-07 purchase counted once`() {
        val user = registerUser()
        val card = visa(user)
        val checking = account(user, "Checking", balance = 200_000_000)
        purchase(user, card)
        occurrences(user, card).forEach { assertEquals("accepted", confirm(user, it.id, checking).outcome) }
        // The purchase plus 48,000.00 of interest; the principal transfers are not expenses.
        val expenses = asUser(user) { it.sql("select sum(amount_minor) from app.transaction where type = 'expense' and not deleted").query(Long::class.java).single() }
        assertEquals(124_800_000L, expenses)
        assertEquals(0L, balance(user, card))
        assertEquals(200_000_000L - 124_800_000L, balance(user, checking))
        assertEquals("completed", planStatus(user, card))
    }

    @Test
    fun `BR-PLN-011 the planned payment disappears when its purchase is deleted`() {
        val user = registerUser()
        val card = visa(user)
        val id = purchase(user, card)
        assertEquals(3, occurrences(user, card).size)
        assertEquals("accepted", command(user, "DeleteTransaction", mapOf("id" to id)).outcome)
        assertTrue(occurrences(user, card).isEmpty())
        assertEquals("cancelled", planStatus(user, card))
        assertEquals(0L, asUser(user) { it.sql("select count(*) from app.planned_payment where account_id = ?").param(card).query(Long::class.java).single() })
    }

    @Test
    fun `AC-ACC-015-01 fixed installment`() {
        val user = registerUser()
        val loan = loan(user, "1.00")
        val found = occurrences(user, loan)
        assertEquals(12, found.size)
        assertEquals("2026-02-15", found.first().due.toString())
        assertEquals(10_000_000L to 78_848_789L, found.first().interest to found.first().principal)
        assertTrue(found.dropLast(1).all { it.principal + it.interest == 88_848_789L })
        assertEquals(88_848_785L, found.last().principal + found.last().interest)
        assertEquals(1_000_000_000L, found.sumOf { it.principal })
        assertEquals("active", planStatus(user, loan))
    }

    @Test
    fun `AC-ACC-015-02 zero rate`() {
        val user = registerUser()
        val found = occurrences(user, loan(user, "0.00"))
        assertTrue(found.dropLast(1).all { it.principal == 83_333_333L && it.interest == 0L })
        assertEquals(83_333_337L, found.last().principal)
    }

    @Test
    fun `AC-ACC-015-04 recording an installment`() {
        val user = registerUser()
        val loan = loan(user, "1.00")
        val checking = account(user, "Checking", balance = 200_000_000)
        val answer = confirm(user, occurrences(user, loan).first().id, checking)
        assertEquals("accepted", answer.outcome, answer.body.toString())
        assertEquals(200_000_000L - 78_848_789L - 10_000_000L, balance(user, checking))
        assertEquals(-1_000_000_000L + 78_848_789L, balance(user, loan))
    }

    @Test
    fun `FR-ACC-015 the plan follows the debt until the account has transactions and goes with the account`() {
        val user = registerUser()
        val loan = loan(user, "1.00")
        val update = mapOf("id" to loan, "name" to "Car loan", "description" to "Car loan", "type" to "loan", "currency" to "COP", "color" to "#2E7D32", "interestRate" to "0.00", "rateType" to "mv")
        assertEquals("accepted", command(user, "UpdateAccount", update + mapOf("initialBalanceMinor" to -600_000_000, "termMonths" to 6)).outcome)
        val found = occurrences(user, loan)
        assertEquals(6, found.size)
        assertEquals("2026-02-15", found.first().due.toString())
        assertTrue(found.all { it.principal == 100_000_000L })
        // Without a debt there is no plan.
        assertEquals("accepted", command(user, "UpdateAccount", update + mapOf("initialBalanceMinor" to 0, "termMonths" to 6)).outcome)
        assertTrue(occurrences(user, loan).isEmpty())
        assertEquals("accepted", command(user, "UpdateAccount", update + mapOf("initialBalanceMinor" to -600_000_000, "termMonths" to 6)).outcome)
        assertEquals("accepted", command(user, "DeleteAccount", mapOf("id" to loan)).outcome)
        assertEquals(0L, asUser(user) { it.sql("select count(*) from app.installment_plan where account_id = ?").param(loan).query(Long::class.java).single() })
    }

    private fun paymentName(user: TestUser, accountId: UUID): String? = asUser(user) {
        it.sql("select name from app.planned_payment where account_id = ? and installment_plan_id is not null").param(accountId).query(String::class.java).list().firstOrNull()
    }

    private fun expense(user: TestUser, accountId: UUID, method: String): UUID = UUID.randomUUID().also { id ->
        val answer = command(
            user, "RecordTransaction",
            mapOf("id" to id, "type" to "expense", "amountMinor" to 100_000, "accountId" to accountId, "categoryId" to category(user, "food_drinks_restaurant"), "paymentMethod" to method),
            recordedAt = tick(),
        )
        assertEquals("accepted", answer.outcome, answer.body.toString())
    }

    private fun deleted(user: TestUser, id: UUID): Boolean =
        asUser(user) { it.sql("select deleted from app.transaction where id = ?").param(id).query(Boolean::class.java).single() }

    /** A confirmed first installment of the purchase of AC-ACC-014-01, paid from "Checking" with 1,000,000.00. */
    private class Confirmed(val user: TestUser, val card: UUID, val checking: UUID, val occurrence: UUID, val transfer: UUID, val interest: UUID)

    private fun confirmedInstallment(): Confirmed {
        val user = registerUser()
        val card = visa(user)
        val checking = account(user, "Checking", balance = 100_000_000)
        purchase(user, card)
        val occurrence = occurrences(user, card).first().id
        val transfer = UUID.randomUUID()
        val interest = UUID.randomUUID()
        assertEquals("accepted", confirm(user, occurrence, checking, transfer, interest).outcome)
        return Confirmed(user, card, checking, occurrence, transfer, interest)
    }

    @Test
    fun `AC-PLN-005-06 deleting a confirmed installment deletes both transactions`() {
        // Deleting either one deletes both.
        for (pick in listOf<(Confirmed) -> UUID>({ it.interest }, { it.transfer })) {
            val c = confirmedInstallment()
            val answer = command(c.user, "DeleteTransaction", mapOf("id" to pick(c)))
            assertEquals("accepted", answer.outcome, answer.body.toString())
            assertTrue(deleted(c.user, c.transfer) && deleted(c.user, c.interest))
            assertEquals(100_000_000L, balance(c.user, c.checking))
            assertEquals(-120_000_000L, balance(c.user, c.card))
            val first = occurrences(c.user, c.card).first()
            assertEquals("pending", first.state)
            assertEquals(null, first.transactionId)
            // It can be confirmed again.
            assertEquals("accepted", confirm(c.user, c.occurrence, c.checking).outcome)
            assertEquals(57_600_000L, balance(c.user, c.checking))
        }
    }

    @Test
    fun `AC-PLN-005-07 not the latest in an affected account`() {
        // Another transaction hit the card, or the paying account, after the installment.
        for (hitCard in listOf(true, false)) {
            val c = confirmedInstallment()
            if (hitCard) expense(c.user, c.card, "credit_card") else expense(c.user, c.checking, "cash")
            val checking = balance(c.user, c.checking)
            for (id in listOf(c.transfer, c.interest)) {
                val answer = command(c.user, "DeleteTransaction", mapOf("id" to id))
                assertEquals("rejected", answer.outcome)
                assertEquals("BR-PLN-013", answer.ruleId)
            }
            assertTrue(!deleted(c.user, c.transfer) && !deleted(c.user, c.interest))
            assertEquals(checking, balance(c.user, c.checking))
            assertEquals("confirmed", occurrences(c.user, c.card).first().state)
        }
    }

    @Test
    fun `AC-PLN-005-08 note, category and tags stay editable`() {
        val c = confirmedInstallment()
        val category = category(c.user, "financial_expenses_loans_interest")
        val answer = command(c.user, "ReclassifyTransaction", mapOf("id" to c.interest, "note" to "January interest", "categoryId" to category))
        assertEquals("accepted", answer.outcome, answer.body.toString())
        assertEquals("accepted", command(c.user, "ReclassifyTransaction", mapOf("id" to c.transfer, "note" to "January principal")).outcome)
        // Any other change is still refused.
        val edit = command(
            c.user, "EditTransaction",
            mapOf("id" to c.interest, "type" to "expense", "amountMinor" to 1, "accountId" to c.checking, "categoryId" to category, "paymentMethod" to "cash"),
        )
        assertEquals("rejected", edit.outcome)
        assertEquals(57_600_000L, balance(c.user, c.checking))
        assertEquals("confirmed", occurrences(c.user, c.card).first().state)
    }

    @Test
    fun `BR-PLN-013 deleting the last installment reopens a completed plan`() {
        val user = registerUser()
        val card = visa(user)
        val checking = account(user, "Checking", balance = 200_000_000)
        purchase(user, card)
        val transfers = occurrences(user, card).map { occurrence -> UUID.randomUUID().also { assertEquals("accepted", confirm(user, occurrence.id, checking, it).outcome) } }
        assertEquals("completed", planStatus(user, card))
        // Only the latest installment can go; an earlier one has the later ones after it.
        assertEquals("BR-PLN-013", command(user, "DeleteTransaction", mapOf("id" to transfers.first())).ruleId)
        assertEquals("accepted", command(user, "DeleteTransaction", mapOf("id" to transfers.last())).outcome)
        assertEquals("active", planStatus(user, card))
        assertEquals(listOf("confirmed", "confirmed", "pending"), occurrences(user, card).map { it.state })
    }

    @Test
    fun `AC-ACC-014-08 planned payment named after the purchase`() {
        val user = registerUser()
        val card = visa(user)
        val id = purchase(user, card, note = "Laptop")
        assertEquals("Visa · Laptop", paymentName(user, card))
        val named = asUser(user) {
            it.sql("select amount_minor = 42400000 and payment_method = 'bank_transfer' from app.planned_payment where account_id = ?").param(card).query(Boolean::class.java).single()
        }
        assertTrue(named)
        // The name follows the note of the purchase.
        val answer = command(user, "ReclassifyTransaction", mapOf("id" to id, "note" to "Work laptop", "categoryId" to category(user, "food_drinks_restaurant")))
        assertEquals("accepted", answer.outcome, answer.body.toString())
        assertEquals("Visa · Work laptop", paymentName(user, card))
    }

    @Test
    fun `AC-ACC-014-09 category when there is no note, cut to 30 characters`() {
        val user = registerUser()
        val card = account(user, "Visa Platinum Banco", "credit_card", extra = mapOf("creditLimitMinor" to 500_000_000, "interestRate" to "24.00", "rateType" to "namv"))
        purchase(user, card)
        assertEquals("Visa Platinum Banco · Restaura", paymentName(user, card))
    }

    @Test
    fun `AC-ACC-014-10 automatic name follows the language until edited`() {
        val user = registerUser()
        val card = visa(user)
        purchase(user, card)
        assertEquals("Visa · Restaurant, fast food", paymentName(user, card))
        assertEquals("accepted", command(user, "UpdatePreferences", mapOf("language" to "es")).outcome)
        assertEquals("Visa · Restaurante, comida ráp", paymentName(user, card))
        // A name the user edited is no longer automatic and stays.
        asUser(user) { it.sql("update app.planned_payment set name = 'My laptop', name_auto = false where account_id = ?").param(card).update() }
        assertEquals("accepted", command(user, "UpdatePreferences", mapOf("language" to "en")).outcome)
        assertEquals("My laptop", paymentName(user, card))
        assertEquals("BR-XCT-008", command(user, "UpdatePreferences", mapOf("language" to "fr")).ruleId)
    }

    @Test
    fun `AC-PLN-005-09 no other field of a confirmed installment can change`() {
        val c = confirmedInstallment()
        val savings = account(c.user, "Savings", "savings", 100_000_000)
        // Still the latest of both accounts, and yet neither the account nor the amount can change.
        val moved = command(
            c.user, "EditTransaction",
            mapOf("id" to c.transfer, "type" to "transfer", "amountMinor" to 40_000_000, "sourceAccountId" to savings, "destinationAccountId" to c.card, "paymentMethod" to "bank_transfer"),
        )
        assertEquals("rejected", moved.outcome)
        assertEquals(57_600_000L, balance(c.user, c.checking))
        // To pay from another account: delete the pair and confirm again.
        assertEquals("accepted", command(c.user, "DeleteTransaction", mapOf("id" to c.transfer)).outcome)
        assertEquals("accepted", confirm(c.user, c.occurrence, savings).outcome)
        assertEquals(100_000_000L, balance(c.user, c.checking))
        assertEquals(57_600_000L, balance(c.user, savings))
    }

    @Test
    fun `AC-ACC-015-05 planned payment named after the account`() {
        val user = registerUser()
        assertEquals("Car loan", paymentName(user, loan(user, "1.00")))
    }

    @Test
    fun `FR-PLN-005 an installment is confirmed once, and one without interest records only the transfer`() {
        val user = registerUser()
        val loan = loan(user, "0.00")
        val checking = account(user, "Checking", balance = 200_000_000)
        val first = occurrences(user, loan).first()
        val interest = UUID.randomUUID()
        assertEquals("accepted", confirm(user, first.id, checking, interest = interest).outcome)
        assertEquals(200_000_000L - 83_333_333L, balance(user, checking))
        val interestRows = asUser(user) { it.sql("select count(*) from app.transaction where id = ?").param(interest).query(Long::class.java).single() }
        assertEquals(0L, interestRows)
        val again = confirm(user, first.id, checking)
        assertEquals("rejected", again.outcome)
        assertEquals("FR-PLN-005", again.ruleId)
        assertEquals("BR-XCT-008", confirm(user, UUID.randomUUID(), checking).ruleId)
    }

    @Test
    fun `BR-PLN-010 the interest paid from another credit card is an expense paid by credit card`() {
        val user = registerUser()
        val card = visa(user)
        val wallet = account(user, "Mastercard", "credit_card", extra = mapOf("creditLimitMinor" to 500_000_000, "interestRate" to "24.00", "rateType" to "namv"))
        purchase(user, card)
        val interest = UUID.randomUUID()
        assertEquals("accepted", confirm(user, occurrences(user, card).first().id, wallet, interest = interest).outcome)
        val method = asUser(user) { it.sql("select payment_method from app.transaction where id = ?").param(interest).query(String::class.java).single() }
        assertEquals("credit_card", method)
    }

    // ---- paying ahead (FR-ACC-024) ----

    private fun paymentOf(user: TestUser, accountId: UUID): UUID =
        asUser(user) { it.sql("select id from app.planned_payment where account_id = ? and installment_plan_id is not null").param(accountId).query(UUID::class.java).single() }

    private fun prepay(user: TestUser, debtAccount: UUID, paying: UUID, amount: Long, mode: String = "fewer", id: UUID = UUID.randomUUID(), extra: Map<String, Any?> = emptyMap(), at: Instant = tick()): CommandAnswer =
        command(user, "PrepayOccurrences", mapOf("plannedPaymentId" to paymentOf(user, debtAccount), "transactionId" to id, "payingAccountId" to paying, "amountMinor" to amount, "mode" to mode) + extra, recordedAt = at)

    private fun delete(user: TestUser, id: UUID): CommandAnswer = command(user, "DeleteTransaction", mapOf("id" to id), recordedAt = tick())

    /** What the plan has written of its installments, by number: it always matches the occurrences. */
    private fun numbered(user: TestUser, accountId: UUID): List<Triple<Int, String, Long>> = asUser(user) { db ->
        db.sql("select i.number, i.due_date::text, i.principal_minor from app.installment i join app.installment_plan p on p.id = i.plan_id where p.account_id = ? order by i.number")
            .param(accountId).query { rs, _ -> Triple(rs.getInt(1), rs.getString(2), rs.getLong(3)) }.list()
    }

    @Test
    fun `AC-ACC-024-01 paying a card purchase ahead moves money to its debt and leaves fewer installments`() {
        val user = registerUser()
        val card = visa(user)
        val checking = account(user, "Checking", balance = 200_000_000)
        purchase(user, card)
        val answer = prepay(user, card, checking, 40_000_000)
        assertEquals("accepted", answer.outcome, answer.body.toString())
        assertEquals(160_000_000L to -80_000_000L, balance(user, checking) to balance(user, card))
        // 800,000.00 left at 2 %: two installments of 400,000.00 with 16,000.00 and 8,000.00 of interest.
        val left = occurrences(user, card)
        assertEquals(listOf("2026-02-15", "2026-03-15"), left.map { it.due.toString() })
        assertEquals(listOf(40_000_000L to 1_600_000L, 40_000_000L to 800_000L), left.map { it.principal to it.interest })
        assertEquals(listOf(Triple(1, "2026-02-15", 40_000_000L), Triple(2, "2026-03-15", 40_000_000L)), numbered(user, card))
        // It is one transfer and no expense: the purchase already was.
        assertEquals(1L, asUser(user) { it.sql("select count(*) from app.transaction where origin = 'installment' and type = 'transfer' and prepaid_plan is not null").query(Long::class.java).single() })
        // The next installment is confirmed as any other.
        assertEquals("accepted", confirm(user, left.first().id, checking).outcome)
        assertEquals(-40_000_000L, balance(user, card))
    }

    @Test
    fun `AC-ACC-024-06 deleting a payment ahead leaves the installments as they were`() {
        val user = registerUser()
        val loan = loan(user, "1.00")
        val checking = account(user, "Checking", balance = 2_000_000_000)
        assertEquals("accepted", confirm(user, occurrences(user, loan).first().id, checking).outcome)
        fun state() = occurrences(user, loan).map { listOf(it.id, it.due, it.principal, it.interest, it.state) } to
            asUser(user) { it.sql("select amount_minor from app.planned_payment where id = ?").param(paymentOf(user, loan)).query(Long::class.java).single() }
        val before = state()
        val rows = numbered(user, loan)
        val owed = balance(user, loan)

        val lower = UUID.randomUUID()
        assertEquals("accepted", prepay(user, loan, checking, 300_000_000, "lower", lower).outcome)
        assertEquals(12, occurrences(user, loan).size)
        assertEquals(-owed - 300_000_000, occurrences(user, loan).filter { it.state == "pending" }.sumOf { it.principal })
        // Then everything that is left: the plan ends.
        val all = UUID.randomUUID()
        assertEquals("accepted", prepay(user, loan, checking, -balance(user, loan), "fewer", all).outcome)
        assertEquals(0L to "completed", balance(user, loan) to planStatus(user, loan))
        assertEquals(1, occurrences(user, loan).size)
        assertEquals("BR-ACC-029", prepay(user, loan, checking, 100).ruleId)

        // The one before is no longer the latest; undone in order, everything returns.
        assertEquals("rejected", delete(user, lower).outcome)
        assertEquals("accepted", delete(user, all).outcome)
        assertEquals("active", planStatus(user, loan))
        assertEquals("accepted", delete(user, lower).outcome)
        assertEquals(before, state())
        assertEquals(rows, numbered(user, loan))
        assertEquals(owed, balance(user, loan))
    }

    @Test
    fun `BR-ACC-029 an installment skipped after paying ahead returns with the payment deleted`() {
        val user = registerUser()
        val card = visa(user)
        val checking = account(user, "Checking", balance = 200_000_000)
        purchase(user, card)
        val before = occurrences(user, card).map { it.due to it.principal }
        val id = UUID.randomUUID()
        assertEquals("accepted", prepay(user, card, checking, 60_000_000, "lower", id).outcome)
        assertEquals("accepted", command(user, "SkipOccurrence", mapOf("occurrenceId" to occurrences(user, card).first().id), recordedAt = tick()).outcome)
        assertEquals("accepted", delete(user, id).outcome)
        assertEquals(before, occurrences(user, card).map { it.due to it.principal })
        assertTrue(occurrences(user, card).all { it.state == "pending" })
        assertEquals(3, numbered(user, card).size)
    }

    @Test
    fun `AC-ACC-024-05 what cannot be paid ahead changes nothing`() {
        val user = registerUser()
        val card = visa(user)
        val checking = account(user, "Checking", balance = 50_000_000)
        purchase(user, card)
        val before = occurrences(user, card).map { it.principal }
        assertEquals("BR-ACC-029", prepay(user, card, checking, 120_000_001).ruleId)
        assertEquals("BR-ACC-029", prepay(user, card, checking, 1_000, "other").ruleId)
        assertEquals("BR-ACC-004", prepay(user, card, checking, 60_000_000).ruleId)
        assertEquals("rejected", prepay(user, card, card, 1_000).outcome)
        val rent = UUID.randomUUID()
        val planned = command(user, "CreatePlannedPayment", mapOf("id" to rent, "type" to "expense", "name" to "Rent", "categoryId" to category(user, "food_drinks_restaurant"), "accountId" to checking,
            "amountMinor" to 100_00, "currency" to "COP", "paymentMethod" to "bank_transfer", "paymentDate" to "2026-03-01", "tagIds" to emptyList<UUID>()), recordedAt = tick())
        assertEquals("accepted", planned.outcome, planned.body.toString())
        assertEquals("BR-ACC-029", command(user, "PrepayOccurrences", mapOf("plannedPaymentId" to rent, "transactionId" to UUID.randomUUID(), "payingAccountId" to checking, "amountMinor" to 100, "mode" to "fewer"), recordedAt = tick()).ruleId)
        // After the first due date that installment goes first.
        assertEquals("BR-ACC-029", prepay(user, card, checking, 1_000, at = Instant.parse("2026-02-20T12:00:00Z")).ruleId)
        assertEquals(before, occurrences(user, card).map { it.principal })
        assertEquals(50_000_000L, balance(user, checking))
    }

    @Test
    fun `AC-ACC-024-07 paid ahead from an account in another currency`() {
        val user = registerUser()
        val card = visa(user)
        val dollars = UUID.randomUUID()
        val created = command(user, "CreateAccount", mapOf("id" to dollars, "name" to "Dollars", "description" to "Dollars", "type" to "savings", "currency" to "USD", "color" to "#2E7D32", "initialBalanceMinor" to 500_00), recordedAt = tick())
        assertEquals("accepted", created.outcome, created.body.toString())
        purchase(user, card, at = tick())
        assertEquals("BR-PLN-010", prepay(user, card, dollars, 40_000_000).ruleId)
        val answer = prepay(user, card, dollars, 40_000_000, extra = mapOf("paidMinor" to 100_00))
        assertEquals("accepted", answer.outcome, answer.body.toString())
        assertEquals(400_00L to -80_000_000L, balance(user, dollars) to balance(user, card))
    }

    @Test
    fun `BR-ACC-029 the device receives the rate and the method of a plan, and what a payment ahead replaced`() {
        val user = registerUser()
        val card = visa(user)
        val checking = account(user, "Checking", balance = 200_000_000)
        purchase(user, card)
        val id = UUID.randomUUID()
        prepay(user, card, checking, 40_000_000, id = id)
        val body = mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/v1/changes?since=0&limit=1000")
            .header(com.yourfinanceapp.backend.common.security.FakeTokenVerifier.HEADER, user.firebaseUid)).andReturn().response.contentAsString
        val rows = com.fasterxml.jackson.databind.ObjectMapper().readTree(body)["changes"]
        val plan = rows.first { it["table"].asText() == "planned_payment" }["row"]
        assertEquals("0.020000000000" to "constant_principal", plan["plan_rate"].asText() to plan["plan_method"].asText())
        val replaced = com.yourfinanceapp.rules.interest.PrepaidPlan.decode(rows.first { it["table"].asText() == "transaction" && it["row"]["id"].asText() == id.toString() }["row"]["prepaid_plan"].asText()).single()
        assertEquals(paymentOf(user, card).toString() to listOf(40_000_000L, 40_000_000L, 40_000_000L), replaced.paymentId to replaced.installments.map { it.principalMinor })
    }

    @Test
    fun `AC-ACC-030-01 with the days of the card, the installments are due with its statements, and an app from before FR-ACC-041 only changes those of new plans`() {
        val user = registerUser()
        val days = mapOf("creditLimitMinor" to 500_000_000, "interestRate" to "24", "rateType" to "namv", "cutoffDay" to 20, "paymentDay" to 5)
        val card = account(user, "Visa", "credit_card", extra = days)
        purchase(user, card)
        val first = occurrences(user, card).map { it.id }
        assertEquals(listOf("2026-02-05", "2026-03-05", "2026-04-05"), occurrences(user, card).map { "${it.due}" })
        val answer = command(user, "UpdateAccount", mapOf("id" to card, "name" to "Visa", "description" to "Visa", "type" to "credit_card", "currency" to "COP", "color" to "#2E7D32", "initialBalanceMinor" to 0) + days + ("cutoffDay" to 10), recordedAt = purchaseTime.plusSeconds(30))
        assertEquals("accepted", answer.outcome, answer.body.toString())
        purchase(user, card, at = purchaseTime.plusSeconds(60))
        val (before, after) = occurrences(user, card).partition { it.id in first }
        assertEquals(listOf("2026-02-05", "2026-03-05", "2026-04-05"), before.map { "${it.due}" })
        assertEquals(listOf("2026-03-05", "2026-04-05", "2026-05-05"), after.map { "${it.due}" }.sorted())
    }

    @Test
    fun `AC-ACC-030-04 one day without the other is refused, and other accounts keep none`() {
        val user = registerUser()
        fun create(type: String, more: Map<String, Any?>) = command(user, "CreateAccount",
            mapOf("id" to UUID.randomUUID(), "name" to "Account $type ${more.size}", "description" to "x", "type" to type, "currency" to "COP", "color" to "#2E7D32", "initialBalanceMinor" to 0) + more)
        val card = mapOf("creditLimitMinor" to 500_000_000, "interestRate" to "24", "rateType" to "namv")
        assertEquals("BR-ACC-034", create("credit_card", card + ("cutoffDay" to 15)).ruleId)
        assertEquals("BR-ACC-034", create("credit_card", card + mapOf("cutoffDay" to 15, "paymentDay" to 40)).ruleId)
        assertEquals("accepted", create("savings", mapOf("cutoffDay" to 15, "paymentDay" to 5)).outcome)
        assertEquals(0, asUser(user) { it.sql("select count(*) from app.account where cutoff_day is not null").query(Int::class.java).single() })
    }

    @Test
    fun `AC-TRX-032-03 a purchase in one installment on a card that charges interest`() {
        val user = registerUser()
        val card = visa(user)
        val id = UUID.randomUUID()
        fun payload(interest: Boolean) = mapOf("id" to id, "type" to "expense", "amountMinor" to 120_000_000, "accountId" to card, "categoryId" to category(user, "food_drinks_restaurant"),
            "paymentMethod" to "credit_card", "installments" to 1, "interestInOne" to interest)
        assertEquals("accepted", command(user, "RecordTransaction", payload(true), recordedAt = purchaseTime).outcome)
        val only = occurrences(user, card).single()
        assertEquals(listOf<Any>("2026-02-15", 120_000_000L, 2_400_000L), listOf(only.due.toString(), only.principal, only.interest))
        assertEquals("accepted", command(user, "EditTransaction", payload(false), recordedAt = tick()).outcome)
        assertTrue(occurrences(user, card).isEmpty())
        // Only what is paid with a credit card.
        val cash = account(user, "Wallet", "cash", 100_000)
        val refused = command(user, "RecordTransaction", mapOf("id" to UUID.randomUUID(), "type" to "expense", "amountMinor" to 100, "accountId" to cash, "categoryId" to category(user, "food_drinks_restaurant"),
            "paymentMethod" to "cash", "interestInOne" to true), recordedAt = tick())
        assertEquals("BR-TRX-032", refused.ruleId)
    }
}
