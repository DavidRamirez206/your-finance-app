package com.yourfinanceapp.backend.installments

import com.yourfinanceapp.backend.support.CommandAnswer
import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestUser
import com.yourfinanceapp.rules.interest.PlanIds
import java.time.Instant
import java.util.UUID
import kotlin.test.assertEquals

/** The credit card of FR-ACC-042 on the server, for the tests of what is paid of it and of what its statement asks for. */
abstract class PaidCards : IntegrationTest() {
    protected data class Row(val due: String, val principal: Long, val interest: Long, val state: String) { val amount get() = principal + interest }

    private var clock: Instant = Instant.parse("2026-10-10T17:00:00Z")
    protected fun tick(): Instant = clock.plusSeconds(60).also { clock = it }
    protected fun on(day: String) { clock = Instant.parse("${day}T17:00:00Z") }
    protected fun run(user: TestUser, type: String, payload: Map<String, Any?>): CommandAnswer = command(user, type, payload, recordedAt = tick())
    protected fun ok(answer: CommandAnswer) = answer.also { assertEquals("accepted", it.outcome, it.body.toString()) }
    protected fun reason(answer: CommandAnswer): String = answer.also { assertEquals("rejected", it.outcome, it.body.toString()) }.body.path("messageKey").asText().removePrefix("error.")

    protected fun account(user: TestUser, name: String, type: String, balance: Long, vararg extra: Pair<String, Any?>): UUID = UUID.randomUUID().also {
        ok(run(user, "CreateAccount", mapOf("id" to it, "name" to name, "description" to "", "type" to type, "currency" to "COP", "color" to "#2E7D32", "initialBalanceMinor" to balance) + extra))
    }
    protected val terms = mapOf("creditLimitMinor" to 1_000_000_000L, "interestRate" to "2", "rateType" to "mv", "cashAdvanceRate" to "2.5", "cutoffDay" to 15, "paymentDay" to 5)
    protected fun category(user: TestUser, key: String): UUID = asUser(user) { it.sql("select id from app.category where default_key = ?").param(key).query(UUID::class.java).single() }

    protected fun buy(user: TestUser, card: UUID, amount: Long, installments: Int = 1, happened: String? = null, free: Boolean = false): UUID = UUID.randomUUID().also { id ->
        ok(run(user, "RecordTransaction", mapOf("id" to id, "type" to "expense", "amountMinor" to amount, "accountId" to card, "categoryId" to category(user, "food_drinks_restaurant"), "note" to "Laptop", "paymentMethod" to "credit_card", "installments" to installments, "interestFree" to free, "occurredOn" to happened)))
    }
    protected fun move(user: TestUser, from: UUID, to: UUID, amount: Long, installments: Int = 1): UUID = UUID.randomUUID().also {
        ok(run(user, "RecordTransaction", mapOf("id" to it, "type" to "transfer", "amountMinor" to amount, "sourceAccountId" to from, "destinationAccountId" to to, "paymentMethod" to "bank_transfer", "installments" to installments)))
    }

    protected fun one(user: TestUser, sql: String, vararg params: Any): String? = asUser(user) { it.sql(sql).params(*params).query(String::class.java).list().firstOrNull() }
    protected fun balance(user: TestUser, account: UUID) = one(user, "select balance_minor::text from app.account where id = ?", account)!!.toLong()
    protected fun planOf(purchase: UUID) = UUID.fromString(PlanIds.forTransaction(purchase.toString()))
    protected fun payment(purchase: UUID) = PlanIds.payment(planOf(purchase).toString())
    protected fun rows(user: TestUser, purchase: UUID): List<Row> = asUser(user) { db ->
        db.sql("select o.due_date::text, o.principal_minor, o.interest_minor, o.state from app.occurrence o join app.planned_payment p on p.id = o.planned_payment_id where p.installment_plan_id = ? order by o.due_date")
            .param(planOf(purchase)).query { rs, _ -> Row(rs.getString(1), rs.getLong(2), rs.getLong(3), rs.getString(4)) }.list()
    }
    protected fun left(user: TestUser, purchase: UUID) = rows(user, purchase).filter { it.state == "pending" }
    protected fun status(user: TestUser, purchase: UUID) = one(user, "select status from app.installment_plan where id = ?", planOf(purchase))
    /** What a payment recorded, in order: its kind, the account it leaves or is charged to, and its amount. */
    protected fun recorded(user: TestUser, payment: UUID): List<String> = asUser(user) { db ->
        db.sql(
            "select t.type || ' ' || a.name || ' ' || t.amount_minor from app.transaction t join app.account a on a.id = coalesce(t.account_id, t.source_account_id) " +
                "where t.origin = 'installment' and t.origin_ref = ? and not t.deleted order by t.type desc, a.name",
        ).param(payment).query(String::class.java).list()
    }

    /** One installment of [purchase], from the planned payments: that of the day [due], or the first one. */
    protected fun installment(user: TestUser, from: UUID, purchase: UUID, due: String = "") {
        val next = one(user, "select id::text from app.occurrence where planned_payment_id = ?::uuid and state = 'pending' order by due_date::text <> ?, due_date limit 1", payment(purchase), due)
        ok(run(user, "ConfirmOccurrence", mapOf("occurrenceId" to next, "payingAccountId" to from, "transferId" to UUID.randomUUID(), "interestId" to UUID.randomUUID())))
    }

    protected fun send(user: TestUser, card: UUID, from: UUID, amount: Long, asked: Long, vararg extra: Pair<String, Any?>, id: UUID = UUID.randomUUID()): CommandAnswer =
        run(user, "PayCard", mapOf("id" to id, "accountId" to card, "payingAccountId" to from, "amountMinor" to amount, "askedMinor" to asked) + extra)
    /** The next minimum payment of the [card] is [amount]: another one is refused, and this one is accepted as far as the amount goes. */
    protected fun asksFor(user: TestUser, card: UUID, from: UUID, amount: Long) {
        assertEquals("br_acc_044.changed", reason(send(user, card, from, amount, amount + 1)))
        assertEquals("br_trx_001", reason(send(user, card, from, 0, amount)))
    }

    /** A card like that of the specification, with its laptop: 528,767.06 in 12 of 50,000.00, with those of November and December [paid]. */
    protected inner class Visa(checking: Long = 1_000_000_00, cardExtra: Map<String, Any?> = emptyMap(), paid: Int = 2) {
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

        fun installment(purchase: UUID, due: String = "") = installment(user, from, purchase, due)
        fun advance(): UUID = move(user, card, account(user, "Savings", "savings", 0), 100_000_00, 36)
        fun send(amount: Long, asked: Long, vararg extra: Pair<String, Any?>, id: UUID = UUID.randomUUID()): CommandAnswer = send(user, card, from, amount, asked, *extra, id = id)
        fun pay(amount: Long, asked: Long, vararg extra: Pair<String, Any?>): UUID = UUID.randomUUID().also { ok(send(amount, asked, *extra, id = it)) }
        fun delete(transaction: String): CommandAnswer = run(user, "DeleteTransaction", mapOf("id" to transaction))
        fun balances() = balance(user, from) to balance(user, card)
        fun left(purchase: UUID = laptop) = left(user, purchase)
        fun recorded(payment: UUID) = recorded(user, payment)
        fun asksFor(amount: Long) = asksFor(user, card, from, amount)
    }
}
