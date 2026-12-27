package com.yourfinanceapp.backend.groups

import com.yourfinanceapp.backend.support.CommandAnswer
import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestDatabase
import com.yourfinanceapp.backend.support.TestUser
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

/** Of a shared expense each one spends their part (BR-GRP-006), also with people without the app (FR-GRP-008). */
class SharedExpensesIT : IntegrationTest() {
    private var clock: Instant = Instant.now().minusSeconds(3_600)
    private val due = LocalDate.now().plusDays(30).toString()

    private fun run(user: TestUser, type: String, payload: Map<String, Any?>): CommandAnswer =
        command(user, type, payload, recordedAt = clock.plusSeconds(10).also { clock = it })

    private fun ok(answer: CommandAnswer): CommandAnswer = answer.also { assertEquals("accepted", it.outcome, it.body.toString()) }

    private fun refused(answer: CommandAnswer): String = answer.also { assertEquals("rejected", it.outcome, it.body.toString()) }.body.path("messageKey").asText()

    private fun account(user: TestUser, balance: Long = 50_000_000): UUID = UUID.randomUUID().also { id ->
        ok(run(user, "CreateAccount", mapOf("id" to id, "name" to "Checking", "description" to "Checking", "type" to "checking", "currency" to "COP", "color" to "#2E7D32", "initialBalanceMinor" to balance)))
    }

    private fun category(user: TestUser, key: String = "food_drinks_groceries"): UUID =
        asUser(user) { it.sql("select id from app.category where default_key = ?").param(key).query(UUID::class.java).single() }

    private fun dinner(user: TestUser, account: UUID, id: UUID, amount: Long) =
        mapOf("id" to id, "type" to "expense", "amountMinor" to amount, "accountId" to account, "categoryId" to category(user), "paymentMethod" to "cash")

    private fun expense(user: TestUser, account: UUID, amount: Long): UUID = UUID.randomUUID().also { ok(run(user, "RecordTransaction", dinner(user, account, it, amount))) }

    private fun person(user: TestUser): UUID = UUID.randomUUID().also { ok(run(user, "CreateCounterparty", mapOf("id" to it, "firstName" to "Marta", "lastName" to "G"))) }

    private fun split(payer: TestUser, expense: UUID, friend: TestUser, own: Long, theirs: Long): UUID = UUID.randomUUID().let { id ->
        ok(run(payer, "ProposeSplit", mapOf("id" to id, "transactionId" to expense, "mode" to "amounts",
            "shares" to listOf(mapOf("userId" to payer.id, "amountMinor" to own), mapOf("userId" to friend.id, "amountMinor" to theirs)))))
        UUID.fromString(TestDatabase.queryAsOwner("select id from app.split_share where split_id = '$id' and user_id = '${friend.id}'"))
    }

    private fun answer(share: UUID, account: UUID, category: UUID?) = mapOf(
        "shareId" to share, "accept" to true, "accountId" to account, "dueDate" to due, "debtId" to UUID.randomUUID(), "payerDebtId" to UUID.randomUUID(), "categoryId" to category,
    )

    private fun part(expense: UUID, person: UUID, amount: Long, id: UUID = UUID.randomUUID(), dueDate: String? = due) =
        mapOf("id" to id, "transactionId" to expense, "counterpartyId" to person, "amountMinor" to amount, "dueDate" to dueDate)

    private fun exceeded(user: TestUser): Int = TestDatabase.queryAsOwner("select count(*) from app.notification where user_id = '${user.id}' and type = 'budgets'").toInt()

    private fun budget(user: TestUser, amount: Long, category: UUID) =
        ok(run(user, "CreateBudget", mapOf("id" to UUID.randomUUID(), "name" to "Food", "period" to "monthly", "amountMinor" to amount, "currency" to "COP", "exceededAlert" to true, "categoryIds" to listOf(category))))

    private fun debt(user: TestUser, column: String) = TestDatabase.queryAsOwner("select coalesce($column::text, '-') from app.debt where user_id = '${user.id}'")

    @Test
    fun `AC-GRP-006-12 each person counts only their part, in their own category and on the date of the expense`() {
        val ana = registerUser(); val luis = registerUser(); befriend(ana, luis)
        val wallet = account(ana); val bank = account(luis)
        val food = category(luis)
        budget(luis, 4_999_999, food)
        val paid = expense(ana, wallet, 15_000_000)
        val share = split(ana, paid, luis, 10_000_000, 5_000_000)
        val salary = category(luis, "income_salary")
        assertEquals("error.br_cat_008.type", refused(run(luis, "AnswerSplitShare", answer(share, bank, salary))))
        ok(run(luis, "AnswerSplitShare", answer(share, bank, food)))
        // Luis: an expense of 50,000.00 in groceries that exceeds his budget, without money leaving "Checking".
        assertEquals("5000000 $food", debt(luis, "shared_minor || ' ' || shared_category_id"))
        assertEquals(TestDatabase.queryAsOwner("select recorded_at from app.transaction where id = '$paid'"), debt(luis, "shared_at"))
        assertEquals(1, exceeded(luis))
        assertEquals("50000000", TestDatabase.queryAsOwner("select balance_minor from app.account where id = '$bank'"))
        // Ana: her dinner counts 100,000.00, so a budget of that much is not exceeded, and one peso more is.
        assertEquals("5000000 $paid", debt(ana, "shared_minor || ' ' || shared_transaction_id"))
        budget(ana, 10_000_000, category(ana))
        expense(ana, wallet, 0L + 100)
        assertEquals(1, exceeded(ana))
        // A category with a part in it is in use (BR-CAT-004).
        assertEquals("rejected", run(luis, "DeleteCategory", mapOf("id" to food)).outcome)
        // Paying it back is not another expense: Luis is not told again.
        ok(run(luis, "AddDebtRecord", mapOf("id" to UUID.randomUUID(), "debtId" to debt(luis, "id"), "transactionId" to UUID.randomUUID(), "action" to "repay", "accountId" to bank, "amountMinor" to 5_000_000)))
        assertEquals(1, exceeded(luis))
    }

    @Test
    fun `AC-GRP-006-13 an expense others owe a part of is not lowered below it, nor deleted`() {
        val ana = registerUser(); val luis = registerUser(); befriend(ana, luis)
        val wallet = account(ana); val bank = account(luis)
        val paid = expense(ana, wallet, 15_000_000)
        val share = split(ana, paid, luis, 10_000_000, 5_000_000)
        // While it waits for an answer it already has to fit.
        assertEquals("error.br_grp_006.amount", refused(run(ana, "EditTransaction", dinner(ana, wallet, paid, 4_999_999))))
        ok(run(luis, "AnswerSplitShare", answer(share, bank, null)))
        assertEquals("error.br_grp_006.amount", refused(run(ana, "EditTransaction", dinner(ana, wallet, paid, 4_999_999))))
        assertEquals("error.br_grp_006.owed", refused(run(ana, "DeleteTransaction", mapOf("id" to paid))))
        val income = dinner(ana, wallet, paid, 15_000_000) + mapOf("type" to "income", "categoryId" to category(ana, "income_salary"))
        assertEquals("error.br_grp_006.owed", refused(run(ana, "EditTransaction", income)))
        ok(run(ana, "EditTransaction", dinner(ana, wallet, paid, 5_000_000)))
    }

    @Test
    fun `AC-GRP-006-14 an adjustment both accept changes the part of both, and paying does not`() {
        val ana = registerUser(); val luis = registerUser(); befriend(ana, luis)
        val wallet = account(ana); val bank = account(luis)
        ok(run(luis, "AnswerSplitShare", answer(split(ana, expense(ana, wallet, 15_000_000), luis, 10_000_000, 5_000_000), bank, null)))
        val link = TestDatabase.queryAsOwner("select id from app.debt_link where lender_id = '${ana.id}'")
        val change = UUID.randomUUID()
        ok(run(ana, "ProposeLinkedChange", mapOf("id" to change, "linkId" to link, "kind" to "adjustment", "amountMinor" to -1_000_000)))
        ok(run(luis, "AnswerLinkedChange", mapOf("eventId" to change, "accept" to true)))
        assertEquals(listOf("4000000", "4000000"), listOf(ana, luis).map { debt(it, "shared_minor") })
        ok(run(luis, "AddDebtRecord", mapOf("id" to UUID.randomUUID(), "debtId" to debt(luis, "id"), "transactionId" to UUID.randomUUID(), "action" to "repay", "accountId" to bank, "amountMinor" to 4_000_000)))
        assertEquals(listOf("4000000 0", "4000000 0"), listOf(ana, luis).map { debt(it, "shared_minor || ' ' || outstanding_minor") })
    }

    @Test
    fun `AC-GRP-008-01 the part of someone without the app is a debt they have, and no money moves`() {
        val ana = registerUser(); val wallet = account(ana); val marta = person(ana)
        val paid = expense(ana, wallet, 15_000_000)
        ok(run(ana, "ShareWithPerson", part(paid, marta, 5_000_000)))
        assertEquals("lent 5000000 5000000 active $wallet", debt(ana, "kind || ' ' || outstanding_minor || ' ' || shared_minor || ' ' || status || ' ' || account_id"))
        assertEquals("35000000", TestDatabase.queryAsOwner("select balance_minor from app.account where id = '$wallet'"))
        // She pays in cash: the money comes in and it is no income.
        ok(run(ana, "AddDebtRecord", mapOf("id" to UUID.randomUUID(), "debtId" to debt(ana, "id"), "transactionId" to UUID.randomUUID(), "action" to "repay", "accountId" to wallet, "amountMinor" to 5_000_000)))
        assertEquals("closed", debt(ana, "status"))
        assertEquals("40000000", TestDatabase.queryAsOwner("select balance_minor from app.account where id = '$wallet'"))
    }

    @Test
    fun `AC-GRP-008-02 the user stops expecting a part and the expense is theirs again, only while nothing was paid`() {
        val ana = registerUser(); val luis = registerUser(); befriend(ana, luis)
        val wallet = account(ana); val marta = person(ana)
        val paid = expense(ana, wallet, 15_000_000)
        val id = UUID.randomUUID()
        ok(run(ana, "ShareWithPerson", part(paid, marta, 5_000_000, id)))
        ok(run(ana, "GiveUpPart", mapOf("id" to id)))
        ok(run(ana, "GiveUpPart", mapOf("id" to id)))
        assertEquals("0", TestDatabase.queryAsOwner("select count(*) from app.debt where user_id = '${ana.id}'"))
        val again = UUID.randomUUID()
        ok(run(ana, "ShareWithPerson", part(paid, marta, 5_000_000, again)))
        ok(run(ana, "AddDebtRecord", mapOf("id" to UUID.randomUUID(), "debtId" to again, "transactionId" to UUID.randomUUID(), "action" to "repay", "accountId" to wallet, "amountMinor" to 1)))
        assertEquals("error.br_grp_006.has_records", refused(run(ana, "GiveUpPart", mapOf("id" to again))))
        // A debt that is not a part of an expense, or that a friend accepted, is not given up here.
        val loan = UUID.randomUUID()
        ok(run(ana, "CreateDebt", mapOf("id" to loan, "transactionId" to UUID.randomUUID(), "kind" to "lent", "counterpartyId" to marta, "accountId" to wallet, "amountMinor" to 100, "dueDate" to due)))
        assertEquals("error.br_xct_008.not_found", refused(run(ana, "GiveUpPart", mapOf("id" to loan))))
        val bank = account(luis)
        ok(run(luis, "AnswerSplitShare", answer(split(ana, expense(ana, wallet, 1_000), luis, 500, 500), bank, null)))
        val accepted = TestDatabase.queryAsOwner("select lender_debt_id from app.debt_link where lender_id = '${ana.id}'")
        assertEquals("error.br_grp_006.linked", refused(run(ana, "GiveUpPart", mapOf("id" to accepted))))
    }

    @Test
    fun `AC-GRP-008-03 the parts fit in an expense of the user, with a person and a date`() {
        val ana = registerUser(); val wallet = account(ana); val marta = person(ana)
        val paid = expense(ana, wallet, 15_000_000)
        assertEquals("error.br_grp_006.amount", refused(run(ana, "ShareWithPerson", part(paid, marta, 15_000_001))))
        ok(run(ana, "ShareWithPerson", part(paid, marta, 15_000_000)))
        assertEquals("error.br_grp_006.amount", refused(run(ana, "ShareWithPerson", part(paid, marta, 1))))
        assertEquals("rejected", run(ana, "ShareWithPerson", part(paid, UUID.randomUUID(), 1)).outcome)
        assertEquals("rejected", run(ana, "ShareWithPerson", part(paid, marta, 1, dueDate = null)).outcome)
        assertEquals("error.br_xct_008.not_found", refused(run(ana, "ShareWithPerson", part(UUID.randomUUID(), marta, 1))))
        val salary = UUID.randomUUID()
        ok(run(ana, "RecordTransaction", mapOf("id" to salary, "type" to "income", "amountMinor" to 100, "accountId" to wallet, "categoryId" to category(ana, "income_salary"), "paymentMethod" to "cash")))
        assertEquals("error.br_grp_003.not_expense", refused(run(ana, "ShareWithPerson", part(salary, marta, 1))))
        val many = expense(ana, wallet, 1_000)
        repeat(9) { ok(run(ana, "ShareWithPerson", part(many, marta, 1))) }
        assertEquals("error.br_grp_003.too_many", refused(run(ana, "ShareWithPerson", part(many, marta, 1))))
    }

    @Test
    fun `AC-GRP-006-15 a share no longer fits when the expense was shared with more people meanwhile`() {
        val ana = registerUser(); val luis = registerUser(); befriend(ana, luis)
        val wallet = account(ana); val bank = account(luis)
        val paid = expense(ana, wallet, 1_000)
        val share = split(ana, paid, luis, 400, 600)
        ok(run(ana, "ShareWithPerson", part(paid, person(ana), 400)))
        // Only a change of the database itself could leave less than what was asked.
        TestDatabase.queryAsOwner("with c as (update app.debt set shared_minor = 401 where user_id = '${ana.id}' returning 1) select count(*) from c")
        assertEquals("error.br_grp_003.expense_changed", refused(run(luis, "AnswerSplitShare", answer(share, bank, null))))
    }

    @Test
    fun `AC-GRP-006-12 the category of the user's part is changed later, and the budgets follow`() {
        val ana = registerUser(); val luis = registerUser(); befriend(ana, luis)
        val wallet = account(ana); val bank = account(luis)
        val food = category(luis)
        budget(luis, 4_999_999, food)
        val paid = expense(ana, wallet, 15_000_000)
        // An older phone accepts without a category.
        ok(run(luis, "AnswerSplitShare", answer(split(ana, paid, luis, 10_000_000, 5_000_000), bank, null)))
        assertEquals(0, exceeded(luis))
        val part = debt(luis, "id")
        fun classify(user: TestUser, id: Any, category: UUID) = run(user, "ClassifyPart", mapOf("id" to id, "categoryId" to category))
        assertEquals("error.br_cat_008", refused(classify(luis, part, category(luis, "income_salary"))).substringBefore(".type"))
        assertEquals("error.br_xct_008.not_found", refused(classify(luis, UUID.randomUUID(), food)))
        // Ana's side is her expense, which already has its category.
        assertEquals("error.br_xct_008.not_found", refused(classify(ana, debt(ana, "id"), category(ana))))
        ok(classify(luis, part, food))
        assertEquals("$food", debt(luis, "shared_category_id"))
        assertEquals(1, exceeded(luis))
    }

    @Test
    fun `AC-GRP-008-03 money lent is not an expense to split`() {
        val ana = registerUser(); val luis = registerUser(); befriend(ana, luis)
        val wallet = account(ana); val marta = person(ana); val lent = UUID.randomUUID()
        ok(run(ana, "CreateDebt", mapOf("id" to UUID.randomUUID(), "transactionId" to lent, "kind" to "lent", "counterpartyId" to marta, "accountId" to wallet, "amountMinor" to 1_000_000, "dueDate" to due)))
        assertEquals("error.br_grp_003.not_expense", refused(run(ana, "ShareWithPerson", part(lent, marta, 500_000))))
        assertEquals("error.br_grp_003.not_expense", refused(run(ana, "ProposeSplit", mapOf("id" to UUID.randomUUID(), "transactionId" to lent, "mode" to "equal", "shares" to listOf(mapOf("userId" to ana.id), mapOf("userId" to luis.id))))))
    }
}
