package com.yourfinanceapp.backend.installments

import com.fasterxml.jackson.databind.JsonNode
import com.yourfinanceapp.backend.common.security.FakeTokenVerifier
import com.yourfinanceapp.backend.support.CommandAnswer
import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestDatabase
import com.yourfinanceapp.backend.support.TestUser
import com.yourfinanceapp.rules.account.CardPaymentIds
import com.yourfinanceapp.rules.interest.PlanIds
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get

/** A credit card paid whole, in one payment (FR-ACC-042, BR-ACC-044, BR-ACC-045, DEC-301). */
class CardPaymentIT : IntegrationTest() {
    private data class Row(val due: String, val principal: Long, val interest: Long, val state: String) { val amount get() = principal + interest }

    private var clock: Instant = Instant.parse("2026-10-10T17:00:00Z")
    private fun tick(): Instant = clock.plusSeconds(60).also { clock = it }
    private fun on(day: String) { clock = Instant.parse("${day}T17:00:00Z") }
    private fun run(user: TestUser, type: String, payload: Map<String, Any?>): CommandAnswer = command(user, type, payload, recordedAt = tick())
    private fun ok(answer: CommandAnswer) = answer.also { assertEquals("accepted", it.outcome, it.body.toString()) }
    private fun reason(answer: CommandAnswer): String = answer.also { assertEquals("rejected", it.outcome, it.body.toString()) }.body.path("messageKey").asText().removePrefix("error.")

    private fun account(user: TestUser, name: String, type: String, balance: Long, vararg extra: Pair<String, Any?>): UUID = UUID.randomUUID().also {
        ok(run(user, "CreateAccount", mapOf("id" to it, "name" to name, "description" to "", "type" to type, "currency" to "COP", "color" to "#2E7D32", "initialBalanceMinor" to balance) + extra))
    }
    private val terms = mapOf("creditLimitMinor" to 1_000_000_000L, "interestRate" to "2", "rateType" to "mv", "cashAdvanceRate" to "2.5", "cutoffDay" to 15, "paymentDay" to 5)
    private fun category(user: TestUser, key: String): UUID = asUser(user) { it.sql("select id from app.category where default_key = ?").param(key).query(UUID::class.java).single() }

    private fun buy(user: TestUser, card: UUID, amount: Long, installments: Int = 1, happened: String? = null, free: Boolean = false): UUID = UUID.randomUUID().also { id ->
        ok(run(user, "RecordTransaction", mapOf("id" to id, "type" to "expense", "amountMinor" to amount, "accountId" to card, "categoryId" to category(user, "food_drinks_restaurant"), "note" to "Laptop", "paymentMethod" to "credit_card", "installments" to installments, "interestFree" to free, "occurredOn" to happened)))
    }
    private fun move(user: TestUser, from: UUID, to: UUID, amount: Long, installments: Int = 1): UUID = UUID.randomUUID().also {
        ok(run(user, "RecordTransaction", mapOf("id" to it, "type" to "transfer", "amountMinor" to amount, "sourceAccountId" to from, "destinationAccountId" to to, "paymentMethod" to "bank_transfer", "installments" to installments)))
    }

    private fun one(user: TestUser, sql: String, vararg params: Any): String? = asUser(user) { it.sql(sql).params(*params).query(String::class.java).list().firstOrNull() }
    private fun balance(user: TestUser, account: UUID) = one(user, "select balance_minor::text from app.account where id = ?", account)!!.toLong()
    private fun planOf(purchase: UUID) = UUID.fromString(PlanIds.forTransaction(purchase.toString()))
    private fun payment(purchase: UUID) = PlanIds.payment(planOf(purchase).toString())
    private fun rows(user: TestUser, purchase: UUID): List<Row> = asUser(user) { db ->
        db.sql("select o.due_date::text, o.principal_minor, o.interest_minor, o.state from app.occurrence o join app.planned_payment p on p.id = o.planned_payment_id where p.installment_plan_id = ? order by o.due_date")
            .param(planOf(purchase)).query { rs, _ -> Row(rs.getString(1), rs.getLong(2), rs.getLong(3), rs.getString(4)) }.list()
    }
    private fun left(user: TestUser, purchase: UUID) = rows(user, purchase).filter { it.state == "pending" }
    private fun status(user: TestUser, purchase: UUID) = one(user, "select status from app.installment_plan where id = ?", planOf(purchase))
    /** What a payment recorded, in order: its kind, the account it leaves or is charged to, and its amount. */
    private fun recorded(user: TestUser, payment: UUID): List<String> = asUser(user) { db ->
        db.sql(
            "select t.type || ' ' || a.name || ' ' || t.amount_minor from app.transaction t join app.account a on a.id = coalesce(t.account_id, t.source_account_id) " +
                "where t.origin = 'installment' and t.origin_ref = ? and not t.deleted order by t.type desc, a.name",
        ).param(payment).query(String::class.java).list()
    }

    /** A card like that of the specification, with its laptop: 528,767.06 in 12 of 50,000.00, with those of November and December [paid]. */
    private inner class Visa(checking: Long = 1_000_000_00, cardExtra: Map<String, Any?> = emptyMap(), paid: Int = 2) {
        val user = registerUser()
        val card = account(user, "Visa", "credit_card", 0, *(terms + cardExtra).toList().toTypedArray())
        val from = account(user, "Checking", "checking", checking + 100_000_00)
        val laptop: UUID

        init {
            on("2026-10-10")
            laptop = buy(user, card, 528_767_06, 12)
            for (day in listOf("2026-11-05", "2026-12-05").take(paid)) { on(day); installment(laptop) }
            on("2026-12-14")
        }

        /** One installment, from the planned payments. */
        fun installment(purchase: UUID) {
            val next = one(user, "select id::text from app.occurrence where planned_payment_id = ?::uuid and state = 'pending' order by due_date limit 1", payment(purchase))
            ok(run(user, "ConfirmOccurrence", mapOf("occurrenceId" to next, "payingAccountId" to from, "transferId" to UUID.randomUUID(), "interestId" to UUID.randomUUID())))
        }
        fun advance(): UUID = move(user, card, account(user, "Savings", "savings", 0), 100_000_00, 36)
        fun send(amount: Long, asked: Long, vararg extra: Pair<String, Any?>, id: UUID = UUID.randomUUID()): CommandAnswer =
            run(user, "PayCard", mapOf("id" to id, "accountId" to card, "payingAccountId" to from, "amountMinor" to amount, "askedMinor" to asked) + extra)
        fun pay(amount: Long, asked: Long, vararg extra: Pair<String, Any?>): UUID = UUID.randomUUID().also { ok(send(amount, asked, *extra, id = it)) }
        fun delete(transaction: String): CommandAnswer = run(user, "DeleteTransaction", mapOf("id" to transaction))
        fun balances() = balance(user, from) to balance(user, card)
        fun left(purchase: UUID = laptop) = left(user, purchase)
        fun recorded(payment: UUID) = recorded(user, payment)

        /** The next minimum payment is [amount]: another one is refused, and this one is accepted as far as the amount goes. */
        fun asksFor(amount: Long) {
            assertEquals("br_acc_044.changed", reason(send(amount, amount + 1)))
            assertEquals("br_trx_001", reason(send(0, amount)))
        }
    }

    @Test
    fun `AC-ACC-042-01 AC-ACC-042-02 what it asks for is one transfer and its interest`() {
        with(Visa()) {
            val advance = advance()
            buy(user, card, 100_000_00)
            on("2026-12-20")
            asksFor(154_245_16)
            val id = pay(154_245_16, 154_245_16)
            assertEquals(listOf("transfer Checking 14276257", "expense Checking 1148259"), recorded(id))
            assertEquals(1_000_000_00L - 154_245_16 to -408_111_84L - 98_254_84, balances())
            for (purchase in listOf(laptop, advance)) {
                val next = rows(user, purchase).single { it.due == "2027-01-05" }
                assertEquals("confirmed", next.state)
                assertEquals(CardPaymentIds.transfer(id.toString()), one(user, "select transaction_id::text from app.occurrence where planned_payment_id = ?::uuid and due_date = '2027-01-05'", payment(purchase)))
            }
            assertEquals("financial_expenses_loans_interest", one(user, "select c.default_key from app.transaction t join app.category c on c.id = t.category_id where t.id = ?::uuid", CardPaymentIds.interest(id.toString())))
            // Nothing was lowered: it only keeps what it paid without installments.
            assertEquals("$card|10000000|", one(user, "select prepaid_plan from app.transaction where id = ?::uuid", CardPaymentIds.transfer(id.toString())))
            asksFor(54_245_16)
        }
    }

    @Test
    fun `AC-ACC-042-03 AC-ACC-042-17 everything today, and back again`() {
        with(Visa()) {
            on("2026-12-16")
            buy(user, card, 30_000_00)
            on("2026-12-20")
            val before = rows(user, laptop) to balances()
            val id = pay(488_111_84, 50_000_00)
            assertEquals(1_000_000_00L - 488_111_84 to 0L, balances())
            assertEquals(emptyList(), left())
            assertEquals("completed", status(user, laptop))
            assertEquals(3, rows(user, laptop).size)
            assertEquals("br_acc_044.changed", reason(send(1, 1)), "there is nothing to pay")
            // From any of its movements.
            ok(delete(CardPaymentIds.interest(id.toString())))
            assertEquals(before, rows(user, laptop) to balances())
            assertEquals("active", status(user, laptop))
            assertEquals(emptyList(), recorded(id))
            asksFor(50_000_00)
        }
    }

    @Test
    fun `AC-ACC-042-21 AC-ACC-042-26 less than what it asks for, and back again`() {
        with(Visa()) {
            on("2026-12-20")
            val before = rows(user, laptop) to balances()
            val part = pay(30_000_00, 50_000_00)
            assertEquals(listOf("transfer Checking 2101741", "expense Checking 898259"), recorded(part))
            assertEquals(Row("2027-01-05", 41_017_41, 8_982_59, "confirmed"), rows(user, laptop)[2])
            assertEquals(before.first.drop(3), left())
            assertEquals(-428_111_84, balance(user, card))
            asksFor(20_000_00)
            ok(delete(CardPaymentIds.interest(part.toString())))
            assertEquals(before, rows(user, laptop) to balances())
            asksFor(50_000_00)
            // In two parts it is as at once, and the first one stays while the second does.
            val again = pay(30_000_00, 50_000_00)
            assertEquals(listOf("transfer Checking 2000000"), recorded(pay(20_000_00, 20_000_00)))
            assertEquals(-408_111_84, balance(user, card))
            asksFor(50_000_00)
            assertEquals("br_pln_013", reason(delete(CardPaymentIds.transfer(again.toString()))).substringBefore('.'))
        }
    }

    @Test
    fun `AC-ACC-042-23 not even the interest`() {
        with(Visa()) {
            on("2026-12-20")
            val before = rows(user, laptop)
            assertEquals(listOf("transfer Checking 500000"), recorded(pay(5_000_00, 50_000_00)))
            assertEquals(before, rows(user, laptop))
            val more = pay(10_000_00, 45_000_00)
            assertEquals(listOf("transfer Checking 101741", "expense Checking 898259"), recorded(more))
            assertEquals("confirmed", rows(user, laptop)[2].state)
            asksFor(35_000_00)
        }
    }

    @Test
    fun `AC-ACC-042-28 something bought after the cut keeps its own payment`() {
        with(Visa()) {
            on("2026-12-16")
            val dinner = buy(user, card, 100_000_00)
            on("2026-12-20")
            pay(5_000_00, 50_000_00)
            asksFor(45_000_00)
            val rest = pay(45_000_00, 45_000_00)
            assertEquals(listOf("transfer Checking 3601741", "expense Checking 898259"), recorded(rest))
            asksFor(150_000_00)
            // What was paid of it is not asked for again, and comes back with its payment.
            val early = pay(100_000_00, 150_000_00, "first" to "rest")
            asksFor(50_000_00)
            ok(delete(CardPaymentIds.transfer(early.toString())))
            asksFor(150_000_00)
            assertEquals("br_trx_010", reason(delete(dinner.toString())).substringBefore('.'))
        }
    }

    @Test
    fun `AC-ACC-042-04 AC-ACC-042-05 more than what it asks for`() {
        with(Visa()) {
            on("2026-12-20")
            val before = rows(user, laptop) to balances()
            val sooner = pay(150_000_00, 50_000_00)
            assertEquals(List(6) { 50_000_00L } + 32_209_50L, left().map { it.amount })
            assertEquals("2027-08-05", left().last().due)
            assertEquals(-308_111_84, balance(user, card))
            ok(delete(CardPaymentIds.transfer(sooner.toString())))
            assertEquals(before, rows(user, laptop) to balances())
            val less = pay(150_000_00, 50_000_00, "mode" to "lower")
            assertEquals(List(8) { 37_748_46L } + 37_748_44L, left().map { it.amount })
            assertEquals("3774846", one(user, "select amount_minor::text from app.planned_payment where id = ?::uuid", payment(laptop)))
            assertEquals("1,2,3,4,5,6,7,8,9,10,11,12", one(user, "select string_agg(number::text, ',' order by number) from app.installment where plan_id = ?", planOf(laptop)))
            // The next one is paid as any other, and then the payment can no longer be deleted before it.
            installment(laptop)
            assertEquals("br_pln_013", reason(delete(CardPaymentIds.transfer(less.toString()))).substringBefore('.'))
            assertEquals(8, left().size)
        }
    }

    @Test
    fun `AC-ACC-042-06 AC-ACC-042-07 AC-ACC-042-17 two debts that go down return together, with what changed since`() {
        with(Visa()) {
            val advance = advance()
            on("2026-12-20")
            val before = listOf(rows(user, laptop), rows(user, advance)) to balances()
            val id = pay(204_245_16, 54_245_16)
            assertEquals(emptyList(), left(advance))
            assertEquals("completed", status(user, advance))
            assertEquals(List(7) { 50_000_00L } + 38_391_90L, left().map { it.amount })
            // Other installments for one of them: what it gives back changes too, and what the other does not.
            ok(run(user, "ChangeInstallments", mapOf("id" to planOf(laptop), "installments" to 8, "interest" to true, "ratePercent" to "1.9")))
            assertEquals(2, one(user, "select prepaid_plan from app.transaction where id = ?::uuid", CardPaymentIds.transfer(id.toString()))!!.lines().size)
            ok(delete(CardPaymentIds.transfer(id.toString())))
            assertEquals(before.second, balances())
            assertEquals(before.first[1], rows(user, advance))
            assertEquals("active", status(user, advance))
            assertEquals(449_129_25, left().sumOf { it.principal })
            assertEquals(before.first[0].filter { it.due <= "2027-01-05" }, rows(user, laptop).filter { it.due <= "2027-01-05" })

            // The one the user says.
            val chosen = pay(204_245_16, 54_245_16, "first" to payment(advance))
            assertEquals(emptyList(), left(advance))
            ok(delete(CardPaymentIds.transfer(chosen.toString())))
            assertEquals("br_acc_044.debt", reason(send(100_000_00, 54_245_16, "first" to UUID.randomUUID().toString())))
            pay(204_245_16, 54_245_16, "first" to payment(laptop))
            assertEquals(35, left(advance).size)
            assertEquals(258_111_84, left().sumOf { it.principal })
        }
    }

    @Test
    fun `AC-ACC-042-17 what is taken out of installments no longer returns, and the rest does`() {
        with(Visa()) {
            val phone = buy(user, card, 90_000_00, 3, free = true)
            on("2026-12-16")
            val desk = buy(user, card, 120_000_00, 12)
            on("2026-12-20")
            // 80,000.00 of what is due, all the laptop and part of the desk.
            val id = pay(80_000_00 + 408_111_84 + 20_000_00, 80_000_00, "first" to payment(laptop))
            assertEquals(100_000_00 to 12, left(desk).sumOf { it.principal }.toInt() to rows(user, desk).size + 2)
            assertEquals(60_000_00, left(phone).sumOf { it.principal })
            ok(run(user, "TakeBackInstallments", mapOf("id" to planOf(desk))))
            assertEquals(1, one(user, "select prepaid_plan from app.transaction where id = ?::uuid", CardPaymentIds.transfer(id.toString()))!!.lines().size)
            ok(delete(CardPaymentIds.transfer(id.toString())))
            assertEquals(449_129_25, left().sumOf { it.principal })
            assertEquals(-449_129_25L - 90_000_00 - 120_000_00, balance(user, card))
            assertEquals(emptyList(), rows(user, desk))
        }
    }

    @Test
    fun `AC-ACC-042-12 the statement was already paid`() {
        with(Visa()) {
            on("2026-12-20")
            pay(50_000_00, 50_000_00)
            val early = pay(50_000_00, 50_000_00)
            assertEquals(listOf("transfer Checking 4183776", "expense Checking 816224"), recorded(early))
            ok(delete(CardPaymentIds.interest(early.toString())))
            // What was bought after the cut goes down when the user says it, and no installment changes.
            val dinner = buy(user, card, 100_000_00)
            val rest = pay(100_000_00, 150_000_00, "first" to "rest")
            asksFor(50_000_00)
            assertEquals(9, left().size)
            for (movement in listOf(CardPaymentIds.transfer(rest.toString()), dinner.toString())) ok(delete(movement))
            val ahead = pay(100_000_00, 50_000_00)
            assertEquals(listOf("transfer Checking 10000000"), recorded(ahead))
            assertEquals("2027-02-05" to 50_000_00L, left().first().let { it.due to it.amount })
            assertEquals(308_111_84, left().sumOf { it.principal })
        }
    }

    @Test
    fun `AC-ACC-042-13 money in favor of the user`() {
        with(Visa()) {
            on("2026-12-20")
            val extra = move(user, from, card, 45_000_00)
            val before = rows(user, laptop) to balances()
            val id = pay(5_000_00, 5_000_00)
            assertEquals(listOf("expense Checking 500000", "expense Visa 398259"), recorded(id))
            assertEquals(-408_111_84, balance(user, card))
            assertEquals("2027-02-05", left().first().due)
            // The interest that the card paid is not something bought after the cut: what was bought before it is asked for whole.
            val old = buy(user, card, 100_000_00, happened = "2026-12-14")
            asksFor(100_000_00)
            ok(delete(old.toString()))
            ok(delete(CardPaymentIds.cardInterest(id.toString())))
            assertEquals(before, rows(user, laptop) to balances())
            ok(delete(extra.toString()))
            val some = move(user, from, card, 30_000_00)
            assertEquals(listOf("transfer Checking 1101741", "expense Checking 898259"), recorded(pay(20_000_00, 20_000_00)))
            assertEquals("br_trx_010", reason(delete(some.toString())).substringBefore('.'))
        }
    }

    @Test
    fun `AC-ACC-042-14 the handling fee`() {
        with(Visa()) {
            on("2026-12-10")
            val fee = UUID.randomUUID()
            ok(run(user, "CreatePlannedPayment", mapOf(
                "id" to fee, "type" to "expense", "name" to "Handling fee", "accountId" to card, "amountMinor" to 20_000_00, "currency" to "COP", "paymentMethod" to "credit_card", "categoryId" to category(user, "financial_expenses_fees"),
                "paymentDate" to "2026-12-12", "recurrence" to mapOf("unit" to "year", "every" to 1), "cardId" to card,
            )))
            on("2026-12-20")
            val id = pay(70_000_00, 70_000_00)
            assertEquals(listOf("transfer Checking 6101741", "expense Checking 898259"), recorded(id))
            asksFor(50_000_00)
            val charge = one(user, "select id::text from app.occurrence where planned_payment_id = ? order by due_date limit 1", fee)
            ok(run(user, "ConfirmOccurrence", mapOf("occurrenceId" to charge, "transactionId" to UUID.randomUUID())))
            asksFor(50_000_00)
            assertEquals(-408_111_84, balance(user, card))
        }
    }

    @Test
    fun `AC-ACC-042-15 from another currency`() {
        with(Visa()) {
            asUser(user) { it.sql("insert into app.user_currency (user_id, code) values (?, 'USD') on conflict do nothing").param(user.id).update() }
            val dollars = account(user, "Dollars", "savings", 100_00, "currency" to "USD")
            on("2026-12-20")
            fun send(vararg extra: Pair<String, Any?>, id: UUID = UUID.randomUUID()) =
                run(user, "PayCard", mapOf("id" to id, "accountId" to card, "payingAccountId" to dollars, "amountMinor" to 50_000_00, "askedMinor" to 50_000_00) + extra)
            assertEquals("br_pln_010", reason(send()).substringBefore('.'))
            assertEquals("br_pln_010", reason(send("paidTransferMinor" to 10_25)).substringBefore('.'))
            val id = UUID.randomUUID()
            ok(send("paidTransferMinor" to 10_25, "paidInterestMinor" to 2_25, id = id))
            assertEquals(listOf("transfer Dollars 1025", "expense Dollars 225"), recorded(id))
            assertEquals(87_50L to -408_111_84L, balance(user, dollars) to balance(user, card))
            assertEquals("COP 898259", one(user, "select trim(original_currency) || ' ' || original_amount_minor from app.transaction where id = ?::uuid", CardPaymentIds.interest(id.toString())))
        }
    }

    @Test
    fun `AC-ACC-042-29 AC-ACC-042-30 AC-ACC-042-38 the bank charged another interest, and back again`() {
        with(Visa()) {
            on("2026-12-20")
            val before = rows(user, laptop) to balances()
            for ((amount, interest) in listOf(52_000_00L to 10_982_59L, 49_500_00L to 8_482_59L)) {
                val id = pay(amount, 50_000_00, "moreInterestMinor" to amount - 50_000_00)
                assertEquals(listOf("transfer Checking 4101741", "expense Checking $interest"), recorded(id))
                assertEquals(Row("2027-01-05", 41_017_41, interest, "confirmed"), rows(user, laptop)[2])
                assertEquals("$interest", one(user, "select interest_minor::text from app.installment where plan_id = ? and due_date = '2027-01-05'", planOf(laptop)))
                assertEquals(before.first.drop(3), left())
                assertEquals(-408_111_84, balance(user, card))
                asksFor(50_000_00)
                ok(delete(CardPaymentIds.interest(id.toString())))
                assertEquals(before, rows(user, laptop) to balances())
            }
            // With part of it paid ahead, all that was calculated comes back too.
            val more = pay(152_000_00, 50_000_00, "moreInterestMinor" to 2_000_00)
            assertEquals(List(6) { 50_000_00L } + 32_209_50L, left().map { it.amount })
            ok(delete(CardPaymentIds.transfer(more.toString())))
            assertEquals(before, rows(user, laptop) to balances())
        }
    }

    @Test
    fun `AC-ACC-042-31 AC-ACC-042-34 AC-ACC-042-38 the bank charged only the interest, and back again`() {
        with(Visa()) {
            val advance = advance()
            on("2026-12-20")
            fun all() = listOf(rows(user, laptop), rows(user, advance), balances())
            val before = all()
            val id = pay(52_500_00, 54_245_16, "interestOnly" to payment(advance))
            assertEquals(listOf("transfer Checking 4101741", "expense Checking 1148259"), recorded(id))
            assertEquals(Row("2027-01-05", 0, 2_500_00, "confirmed"), rows(user, advance).first())
            assertEquals(listOf(Row("2027-02-05", 1_745_16, 2_500_00, "pending"), "2030-01-05", 36), left(advance).let { listOf(it.first(), it.last().due, it.size) })
            assertEquals(100_000_00, left(advance).sumOf { it.principal })
            asksFor(54_245_16)
            ok(delete(CardPaymentIds.transfer(id.toString())))
            assertEquals(before, all())
            // Of all of them: there is no transfer, and the main movement is the expense.
            val both = pay(11_482_59, 54_245_16, "interestOnly" to "all")
            assertEquals(listOf("expense Checking 1148259"), recorded(both))
            assertEquals(10 to 36, left().size to left(advance).size)
            assertEquals("2027-11-05", left().last().due)
            ok(delete(CardPaymentIds.interest(both.toString())))
            assertEquals(before, all())
            assertEquals("br_acc_046.interest_only", reason(send(52_500_00, 54_245_16, "interestOnly" to "other")))
        }
    }

    @Test
    fun `AC-ACC-042-32 AC-ACC-042-38 late interest is an expense of its own`() {
        with(Visa(paid = 1)) {
            on("2026-12-20")
            val before = rows(user, laptop) to balances()
            val id = pay(100_402_13, 100_000_00, "moreInterestMinor" to 402_13)
            assertEquals(listOf("transfer Checking 8123056", "expense Checking 1876944", "expense Checking 40213"), recorded(id).sortedDescending().let { listOf(it[0], it[2], it[1]) })
            assertEquals("financial_expenses_loans_interest 40213", one(user, "select c.default_key || ' ' || t.amount_minor from app.transaction t join app.category c on c.id = t.category_id where t.id = ?::uuid", CardPaymentIds.lateInterest(id.toString())))
            assertEquals(before.first.drop(1).take(2).map { it.copy(state = "confirmed") }, rows(user, laptop).drop(1).take(2))
            assertEquals(-408_111_84, balance(user, card))
            asksFor(50_000_00)
            ok(delete(CardPaymentIds.lateInterest(id.toString())))
            assertEquals(before, rows(user, laptop) to balances())
            assertEquals(emptyList(), recorded(id))
        }
    }

    @Test
    fun `AC-ACC-042-35 AC-ACC-042-37 everything for what the bank says, and what cannot be interest`() {
        with(Visa()) {
            on("2026-12-20")
            val before = rows(user, laptop) to balances()
            val id = pay(459_000_00, 50_000_00, "moreInterestMinor" to 888_16)
            assertEquals(listOf("transfer Checking 44912925", "expense Checking 987075"), recorded(id))
            assertEquals(emptyList<Row>() to 0L, left() to balance(user, card))
            ok(delete(CardPaymentIds.transfer(id.toString())))
            assertEquals(before, rows(user, laptop) to balances())
            for (more in listOf(100_000_00L, 13_473_88L, -8_982_60L)) assertEquals("br_acc_046.not_interest", reason(send(50_000_00 + more, 50_000_00, "moreInterestMinor" to more)))
            assertEquals(before, rows(user, laptop) to balances())
        }
    }

    @Test
    fun `AC-ACC-042-39 late interest from another currency`() {
        with(Visa(paid = 1)) {
            asUser(user) { it.sql("insert into app.user_currency (user_id, code) values (?, 'USD') on conflict do nothing").param(user.id).update() }
            val dollars = account(user, "Dollars", "savings", 100_00, "currency" to "USD")
            on("2026-12-20")
            val id = UUID.randomUUID()
            ok(run(user, "PayCard", mapOf("id" to id, "accountId" to card, "payingAccountId" to dollars, "amountMinor" to 100_402_13, "askedMinor" to 100_000_00, "moreInterestMinor" to 402_13, "paidTransferMinor" to 20_31, "paidInterestMinor" to 4_79)))
            assertEquals(setOf("transfer Dollars 2031", "expense Dollars 469", "expense Dollars 10"), recorded(id).toSet())
            assertEquals("COP 40213", one(user, "select trim(original_currency) || ' ' || original_amount_minor from app.transaction where id = ?::uuid", CardPaymentIds.lateInterest(id.toString())))
            // When there is not 0.01 for it, it is part of the interest.
            ok(delete(CardPaymentIds.transfer(id.toString())))
            val other = UUID.randomUUID()
            ok(run(user, "PayCard", mapOf("id" to other, "accountId" to card, "payingAccountId" to dollars, "amountMinor" to 100_402_13, "askedMinor" to 100_000_00, "moreInterestMinor" to 402_13, "paidTransferMinor" to 20_31, "paidInterestMinor" to 1)))
            assertEquals(listOf("transfer Dollars 2031", "expense Dollars 1"), recorded(other))
            assertEquals("COP 1917157", one(user, "select trim(original_currency) || ' ' || original_amount_minor from app.transaction where id = ?::uuid", CardPaymentIds.interest(other.toString())))
        }
    }

    @Test
    fun `AC-ACC-042-18 BR-ACC-045 what is not recorded`() {
        with(Visa(checking = 40_000_00)) {
            on("2026-12-20")
            val before = rows(user, laptop) to balances()
            assertEquals("br_acc_004", reason(send(50_000_00, 50_000_00)), "the transfer fits and the interest does not")
            assertEquals("br_acc_044.mode", reason(send(50_000_00, 50_000_00, "mode" to "other")))
            assertEquals("br_acc_045.paying_account", reason(send(50_000_00, 50_000_00, "payingAccountId" to card)))
            val other = account(user, "Other card", "credit_card", 0, *terms.toList().toTypedArray())
            assertEquals("br_acc_045.paying_account", reason(send(50_000_00, 50_000_00, "payingAccountId" to other)))
            assertEquals("br_acc_044.credit_card_only", reason(send(50_000_00, 50_000_00, "accountId" to account(user, "Cash", "cash", 0))))
            assertEquals("br_xct_008.not_found", reason(send(50_000_00, 50_000_00, "accountId" to UUID.randomUUID())))
            assertEquals("br_xct_008.not_found", reason(send(50_000_00, 50_000_00, "accountId" to Visa().card)), "someone else's card")
            // What it asked for before another device recorded a purchase.
            buy(user, card, 10_000_00, happened = "2026-12-14")
            assertEquals("br_acc_044.changed", reason(send(50_000_00, 50_000_00)))
            assertEquals(before.first, rows(user, laptop))
            assertEquals(400, run(user, "PayCard", mapOf("id" to "x")).status)
            assertEquals("0", one(user, "select count(*)::text from app.transaction where origin = 'installment' and recorded_at > '2026-12-19'"))
        }
    }

    @Test
    fun `BR-ACC-045 its interest counts in the budgets and the phones receive what it recorded`() {
        with(Visa()) {
            on("2026-12-20")
            val interest = category(user, "financial_expenses_loans_interest")
            ok(run(user, "CreateBudget", mapOf("id" to UUID.randomUUID(), "name" to "Bank", "period" to "monthly", "amountMinor" to 15_000_00, "currency" to "COP", "exceededAlert" to true, "categoryIds" to listOf(interest))))
            val id = pay(50_000_00, 50_000_00)
            // 8,982.59 of January and the 9,803.45 of December, which was paid on the 5th.
            assertEquals("1", TestDatabase.queryAsOwner("select count(*) from app.notification where user_id = '${user.id}' and type = 'budgets'"))
            val changes = mapper.readTree(mockMvc.perform(get("/v1/changes?since=0&limit=1000").header(FakeTokenVerifier.HEADER, user.firebaseUid)).andReturn().response.contentAsString)["changes"]
            fun row(table: String, wanted: (JsonNode) -> Boolean) = changes.filter { it["table"].asText() == table }.map { it["row"] }.last(wanted)
            val transfer = row("transaction") { it["id"].asText() == CardPaymentIds.transfer(id.toString()) }
            assertEquals(listOf("installment", id.toString()), listOf(transfer["origin"].asText(), transfer["origin_ref"].asText()))
            assertEquals("confirmed", row("occurrence") { it["planned_payment_id"].asText() == payment(laptop) && it["due_date"].asText() == "2027-01-05" }["state"].asText())
        }
    }

    @Test
    fun `BR-ACC-044 the first payment without interest is worth it when everything is paid`() {
        val user = registerUser()
        val card = account(user, "Visa", "credit_card", 0, *terms.toList().toTypedArray())
        val from = account(user, "Checking", "checking", 1_000_000_00)
        ok(run(user, "SetCardCharging", mapOf("id" to card, "firstInterestFree" to true)))
        on("2026-12-14")
        val desk = buy(user, card, 600_000_00, 6)
        on("2026-12-20")
        fun pay(amount: Long, asked: Long) = UUID.randomUUID().also { ok(run(user, "PayCard", mapOf("id" to it, "accountId" to card, "payingAccountId" to from, "amountMinor" to amount, "askedMinor" to asked))) }
        val before = rows(user, desk)
        val all = pay(600_000_00, 95_115_49)
        assertEquals(listOf("transfer Checking 60000000"), recorded(user, all))
        assertEquals(1, rows(user, desk).size)
        ok(run(user, "DeleteTransaction", mapOf("id" to CardPaymentIds.transfer(all.toString()))))
        assertEquals(before, rows(user, desk))
        // After the first installment, what was waiting is paid too, and its installment comes back whole.
        pay(95_115_49, 95_115_49)
        val rest = pay(516_884_51, 119_115_49)
        assertEquals(listOf("transfer Checking 50488451", "expense Checking 1200000"), recorded(user, rest))
        assertEquals(listOf(95_115_49L to 0L, 0L to 12_000_00L), rows(user, desk).map { it.principal to it.interest })
        ok(run(user, "DeleteTransaction", mapOf("id" to CardPaymentIds.interest(rest.toString()))))
        assertEquals(before.drop(1), rows(user, desk).filter { it.state == "pending" })
    }
}
