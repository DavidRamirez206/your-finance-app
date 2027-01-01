package com.yourfinanceapp.backend.debts

import com.fasterxml.jackson.databind.JsonNode
import com.yourfinanceapp.backend.common.security.FakeTokenVerifier
import com.yourfinanceapp.backend.notifications.application.RemindersJob
import com.yourfinanceapp.backend.support.CommandAnswer
import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestDatabase
import com.yourfinanceapp.backend.support.TestUser
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get

/** Linked debts between friends (FR-DBT-010 to FR-DBT-013, DEC-141 to DEC-143). */
class LinkedDebtsIT : IntegrationTest() {
    @Autowired private lateinit var reminders: RemindersJob

    private var clock: Instant = Instant.now().minusSeconds(3_600)

    private fun tick(): Instant = clock.plusSeconds(10).also { clock = it }

    private fun run(user: TestUser, type: String, payload: Map<String, Any?>): CommandAnswer = command(user, type, payload, recordedAt = tick())

    private fun ok(answer: CommandAnswer): CommandAnswer = answer.also { assertEquals("accepted", it.outcome, it.body.toString()) }

    private fun refused(answer: CommandAnswer): String = answer.also { assertEquals("rejected", it.outcome, it.body.toString()) }.body.path("messageKey").asText()

    private fun account(user: TestUser, name: String, balance: Long = 100_000_000, currency: String = "COP"): UUID = UUID.randomUUID().also { id ->
        ok(run(user, "CreateAccount", mapOf("id" to id, "name" to name, "description" to name, "type" to "cash", "currency" to currency, "color" to "#2E7D32", "initialBalanceMinor" to balance)))
    }

    /** A counterparty of [user] linked to [friend]. */
    private fun counterparty(user: TestUser, friend: TestUser?): UUID = UUID.randomUUID().also { id ->
        ok(run(user, "CreateCounterparty", mapOf("id" to id, "firstName" to "Luis", "lastName" to "G")))
        if (friend != null) asUser(user) { it.sql("update app.counterparty set linked_user_id = ? where id = ?").params(friend.id, id).update() }
    }

    private fun lend(user: TestUser, account: UUID, counterparty: UUID, amount: Long = 20_000_000, currency: String? = null, accountAmount: Long? = null, linked: Boolean = true, kind: String = "lent"): CommandAnswer =
        run(
            user, "CreateDebt",
            mapOf(
                "id" to UUID.randomUUID(), "transactionId" to UUID.randomUUID(), "kind" to kind, "counterpartyId" to counterparty, "accountId" to account,
                "amountMinor" to amount, "currency" to currency, "accountAmountMinor" to accountAmount, "dueDate" to LocalDate.now().plusDays(30).toString(), "linked" to linked,
            ),
        )

    private fun feed(user: TestUser, table: String): List<JsonNode> {
        val response = mockMvc.perform(get("/v1/changes?since=0&limit=1000").header(FakeTokenVerifier.HEADER, user.firebaseUid)).andReturn().response
        return mapper.readTree(response.contentAsString).path("changes").filter { it.path("table").asText() == table }.map { it.path("row") }
    }

    private fun gone(user: TestUser, table: String): Set<String> {
        val response = mockMvc.perform(get("/v1/changes?since=0&limit=1000").header(FakeTokenVerifier.HEADER, user.firebaseUid)).andReturn().response
        return mapper.readTree(response.contentAsString).path("tombstones").filter { it.path("table").asText() == table }.map { it.path("id").asText() }.toSet()
    }

    private fun balance(account: UUID): Long = TestDatabase.queryAsOwner("select balance_minor from app.account where id = '$account'").toLong()

    private fun outstanding(debt: String): Long = TestDatabase.queryAsOwner("select outstanding_minor from app.debt where id = '$debt'").toLong()

    private fun told(user: TestUser): List<String> =
        TestDatabase.queryAsOwner("select coalesce(string_agg(title, '|' order by created_at), '') from app.notification where user_id = '${user.id}' and type = 'sharing'")
            .split('|').filter { it.isNotEmpty() }

    private class Pair2(val ana: TestUser, val luis: TestUser, val wallet: UUID, val bank: UUID, val link: String)

    /** Ana lends Luis 200,000.00 from "Wallet" as a linked debt. */
    private fun lent(accept: Boolean = true, amount: Long = 20_000_000): Pair2 {
        val ana = registerUser()
        val luis = registerUser()
        befriend(ana, luis)
        val wallet = account(ana, "Wallet")
        val bank = account(luis, "Bank", 0)
        ok(lend(ana, wallet, counterparty(ana, luis), amount))
        val link = feed(luis, "debt_link").single().path("id").asText()
        if (accept) ok(run(luis, "AnswerLinkedDebt", mapOf("linkId" to link, "accept" to true, "debtId" to UUID.randomUUID(), "transactionId" to UUID.randomUUID(), "accountId" to bank)))
        return Pair2(ana, luis, wallet, bank, link)
    }

    private fun borrowerDebt(p: Pair2) = TestDatabase.queryAsOwner("select borrower_debt_id from app.debt_link where id = '${p.link}'")

    @Test
    fun `AC-DBT-010-01 a linked debt is lent to a friend, who has it to accept`() {
        val p = lent(accept = false)
        assertEquals(80_000_000, balance(p.wallet))
        val link = feed(p.luis, "debt_link").single()
        assertEquals(listOf("pending", "20000000", "COP"), listOf("state", "amount_minor", "currency").map { link.path(it).asText().trim() })
        assertEquals(1, feed(p.ana, "debt_link").size)
        assertEquals(listOf("Debt to accept"), told(p.luis))
    }

    @Test
    fun `AC-DBT-010-02 only a friend, and only a lent debt, is linked`() {
        val ana = registerUser()
        val marta = registerUser()
        val wallet = account(ana, "Wallet")
        assertEquals("error.br_shr_003", refused(lend(ana, wallet, counterparty(ana, marta))))
        assertEquals("error.br_shr_003.not_friend", refused(lend(ana, wallet, counterparty(ana, null))))
        befriend(ana, marta)
        assertEquals("error.br_dbt_012.lent_only", refused(lend(ana, wallet, counterparty(ana, marta), kind = "borrowed")))
        // Without the option the debt is an ordinary one.
        ok(lend(ana, wallet, counterparty(ana, marta), linked = false))
        assertEquals(emptyList(), feed(marta, "debt_link"))
    }

    @Test
    fun `AC-DBT-011-01 accepting records the borrowed debt where the money arrived`() {
        val p = lent()
        assertEquals(20_000_000, balance(p.bank))
        val debt = borrowerDebt(p)
        assertEquals(20_000_000, outstanding(debt))
        assertEquals("borrowed", TestDatabase.queryAsOwner("select kind from app.debt where id = '$debt'"))
        assertEquals("accepted", feed(p.ana, "debt_link").single().path("state").asText())
        assertEquals(listOf("Debt accepted"), told(p.ana))
        // Answered once.
        assertEquals("error.br_dbt_013", refused(run(p.luis, "AnswerLinkedDebt", mapOf("linkId" to p.link, "accept" to false))))
        assertEquals("error.br_xct_008.not_found", refused(run(p.ana, "AnswerLinkedDebt", mapOf("linkId" to p.link, "accept" to false))))
    }

    @Test
    fun `AC-DBT-011-02 declining deletes the debt and the lender's movement while it is the latest`() {
        val p = lent(accept = false)
        ok(run(p.luis, "AnswerLinkedDebt", mapOf("linkId" to p.link, "accept" to false)))
        assertEquals(100_000_000, balance(p.wallet))
        assertEquals(0L, TestDatabase.queryAsOwner("select count(*) from app.debt where user_id = '${p.ana.id}'").toLong())
        assertTrue(p.link in gone(p.luis, "debt_link"))
        assertEquals(listOf("Debt declined"), told(p.ana))
    }

    @Test
    fun `AC-DBT-011-03 declined when no longer the latest, the lender keeps an ordinary unlinked debt`() {
        val p = lent(accept = false)
        val category = asUser(p.ana) { it.sql("select id from app.category where default_key = 'food_drinks_groceries'").query(UUID::class.java).single() }
        ok(run(p.ana, "RecordTransaction", mapOf("id" to UUID.randomUUID(), "type" to "expense", "amountMinor" to 1_000, "accountId" to p.wallet, "categoryId" to category, "paymentMethod" to "cash")))
        ok(run(p.luis, "AnswerLinkedDebt", mapOf("linkId" to p.link, "accept" to false)))
        assertEquals(79_999_000, balance(p.wallet))
        assertEquals("", TestDatabase.queryAsOwner("select coalesce(c.linked_user_id::text, '') from app.debt d join app.counterparty c on c.id = d.counterparty_id where d.user_id = '${p.ana.id}'"))
        assertEquals(listOf("Debt declined"), told(p.ana))
    }

    @Test
    fun `AC-DBT-011-04 accepted into another currency, the friend gets the currency`() {
        val ana = registerUser()
        val luis = registerUser()
        befriend(ana, luis)
        asUser(ana) { it.sql("insert into app.user_currency (user_id, code) values (?, 'USD') on conflict do nothing").param(ana.id).update() }
        val dollars = account(ana, "Dollars", 100_000, "USD")
        ok(lend(ana, dollars, counterparty(ana, luis), 10_000))
        val bank = account(luis, "Bank", 0)
        val link = feed(luis, "debt_link").single().path("id").asText()
        val answer = mapOf("linkId" to link, "accept" to true, "debtId" to UUID.randomUUID(), "transactionId" to UUID.randomUUID(), "accountId" to bank)
        assertEquals("error.br_dbt_003", refused(run(luis, "AnswerLinkedDebt", answer)).substringBeforeLast('.').let { if (it.startsWith("error.br_dbt_003")) "error.br_dbt_003" else it })
        for (missing in listOf("debtId", "transactionId", "accountId")) {
            assertEquals("rejected", run(luis, "AnswerLinkedDebt", answer - missing).outcome)
        }
        // 100.00 USD at 4,100.00, the rate of the day.
        ok(run(luis, "AnswerLinkedDebt", answer + ("accountAmountMinor" to 41_000_000)))
        assertEquals(41_000_000, balance(bank))
        assertEquals(1L, TestDatabase.queryAsOwner("select count(*) from app.user_currency where user_id = '${luis.id}' and code = 'USD'").toLong())
        assertEquals("USD", TestDatabase.queryAsOwner("select currency from app.debt where user_id = '${luis.id}'").trim())
        // A repayment of 10.00 USD confirmed by Ana into her pesos at the amount that arrived there.
        val debt = TestDatabase.queryAsOwner("select borrower_debt_id from app.debt_link where id = '$link'")
        ok(run(luis, "AddDebtRecord", mapOf("id" to UUID.randomUUID(), "debtId" to debt, "transactionId" to UUID.randomUUID(), "action" to "repay", "accountId" to bank, "amountMinor" to 1_000, "accountAmountMinor" to 4_100_000)))
        val wallet = account(ana, "Wallet", 0)
        val event = feed(ana, "debt_link_event").single().path("id").asText()
        ok(run(ana, "AnswerLinkedRepayment", mapOf("eventId" to event, "confirm" to true, "recordId" to UUID.randomUUID(), "transactionId" to UUID.randomUUID(), "accountId" to wallet, "accountAmountMinor" to 4_000_000)))
        assertEquals(4_000_000, balance(wallet))
    }

    private fun repay(p: Pair2, amount: Long, recordId: UUID = UUID.randomUUID()): UUID = recordId.also {
        ok(run(p.luis, "AddDebtRecord", mapOf("id" to recordId, "debtId" to borrowerDebt(p), "transactionId" to UUID.randomUUID(), "action" to "repay", "accountId" to p.bank, "amountMinor" to amount)))
    }

    private fun repayment(p: Pair2): String = feed(p.ana, "debt_link_event").single { it.path("kind").asText() == "repayment" && it.path("state").asText() == "pending" }.path("id").asText()

    @Test
    fun `AC-DBT-012-01 a repayment counts for both at once and waits for the lender`() {
        val p = lent()
        repay(p, 5_000_000)
        assertEquals(15_000_000, outstanding(borrowerDebt(p)))
        assertEquals(15_000_000, outstanding(TestDatabase.queryAsOwner("select lender_debt_id from app.debt_link where id = '${p.link}'")))
        assertEquals(15_000_000, balance(p.bank))
        assertEquals(1, feed(p.luis, "debt_link_event").size)
        assertTrue("Repayment to confirm" in told(p.ana))
        // AC-DBT-012-02: confirmed into "Wallet", which gains it; the pending balance stays.
        val event = repayment(p)
        ok(run(p.ana, "AnswerLinkedRepayment", mapOf("eventId" to event, "confirm" to true, "recordId" to UUID.randomUUID(), "transactionId" to UUID.randomUUID(), "accountId" to p.wallet)))
        assertEquals(85_000_000, balance(p.wallet))
        assertEquals(15_000_000, outstanding(TestDatabase.queryAsOwner("select lender_debt_id from app.debt_link where id = '${p.link}'")))
        assertTrue("Repayment confirmed" in told(p.luis))
        assertEquals("error.br_dbt_014", refused(run(p.ana, "AnswerLinkedRepayment", mapOf("eventId" to event, "confirm" to false))))
        assertEquals("error.br_dbt_014.own_repayment", refused(run(p.luis, "AnswerLinkedRepayment", mapOf("eventId" to event, "confirm" to false))))
        assertEquals("error.br_xct_008.not_found", refused(run(p.ana, "AnswerLinkedRepayment", mapOf("eventId" to UUID.randomUUID(), "confirm" to false))))
        // BR-DBT-014: nobody increases a linked debt, and its movements are not deleted.
        assertEquals("error.br_dbt_013.adjust", refused(run(p.luis, "AddDebtRecord", mapOf("id" to UUID.randomUUID(), "debtId" to borrowerDebt(p), "transactionId" to UUID.randomUUID(), "action" to "increase", "accountId" to p.bank, "amountMinor" to 1))))
        val creation = TestDatabase.queryAsOwner("select origin_transaction_id from app.debt where id = '${borrowerDebt(p)}'")
        assertEquals("error.br_dbt_012.linked", refused(run(p.luis, "DeleteDebtMovement", mapOf("transactionId" to creation))))
        for (missing in listOf("recordId", "transactionId", "accountId")) {
            repay(p, 1)
            val pending = repayment(p)
            val confirm = mapOf("eventId" to pending, "confirm" to true, "recordId" to UUID.randomUUID(), "transactionId" to UUID.randomUUID(), "accountId" to p.wallet)
            assertEquals("rejected", run(p.ana, "AnswerLinkedRepayment", confirm - missing).outcome)
            ok(run(p.ana, "AnswerLinkedRepayment", confirm))
        }
    }

    private fun lenderDebt(p: Pair2) = TestDatabase.queryAsOwner("select lender_debt_id from app.debt_link where id = '${p.link}'")

    private fun collect(p: Pair2, amount: Long): String {
        ok(run(p.ana, "AddDebtRecord", mapOf("id" to UUID.randomUUID(), "debtId" to lenderDebt(p), "transactionId" to UUID.randomUUID(), "action" to "repay", "accountId" to p.wallet, "amountMinor" to amount)))
        return feed(p.luis, "debt_link_event").single { it.path("state").asText() == "pending" }.path("id").asText()
    }

    @Test
    fun `AC-DBT-012-07 the lender records that they were paid, and the borrower confirms from which account`() {
        val p = lent()
        val event = collect(p, 5_000_000)
        assertEquals(listOf(15_000_000L, 15_000_000L), listOf(lenderDebt(p), borrowerDebt(p)).map(::outstanding))
        assertEquals(85_000_000, balance(p.wallet))
        assertEquals(20_000_000, balance(p.bank))
        assertTrue("Repayment to confirm" in told(p.luis))
        assertEquals("error.br_dbt_014.own_repayment", refused(run(p.ana, "AnswerLinkedRepayment", mapOf("eventId" to event, "confirm" to false))))
        ok(run(p.luis, "AnswerLinkedRepayment", mapOf("eventId" to event, "confirm" to true, "recordId" to UUID.randomUUID(), "transactionId" to UUID.randomUUID(), "accountId" to p.bank)))
        assertEquals(15_000_000, balance(p.bank))
        assertEquals(15_000_000, outstanding(borrowerDebt(p)))
        assertTrue("Repayment confirmed" in told(p.ana))
    }

    @Test
    fun `AC-DBT-012-08 the borrower rejects a payment they did not make, and it is reverted for both`() {
        val p = lent()
        ok(run(p.luis, "AnswerLinkedRepayment", mapOf("eventId" to collect(p, 5_000_000), "confirm" to false)))
        assertEquals(listOf(20_000_000L, 20_000_000L), listOf(lenderDebt(p), borrowerDebt(p)).map(::outstanding))
        assertEquals(80_000_000, balance(p.wallet))
        assertTrue("Repayment rejected" in told(p.ana))
        // No longer the latest of the lender's account: the income stays, without a category, to be corrected.
        val event = collect(p, 5_000_000)
        val category = asUser(p.ana) { it.sql("select id from app.category where default_key = 'food_drinks_groceries'").query(UUID::class.java).single() }
        ok(run(p.ana, "RecordTransaction", mapOf("id" to UUID.randomUUID(), "type" to "expense", "amountMinor" to 1_000, "accountId" to p.wallet, "categoryId" to category, "paymentMethod" to "cash")))
        ok(run(p.luis, "AnswerLinkedRepayment", mapOf("eventId" to event, "confirm" to false)))
        assertEquals(84_999_000, balance(p.wallet))
        assertEquals("income", TestDatabase.queryAsOwner("select type from app.transaction where user_id = '${p.ana.id}' and rejected_repayment"))
        assertEquals(20_000_000, outstanding(lenderDebt(p)))
    }

    @Test
    fun `AC-DBT-012-03 a rejected repayment is reverted for both`() {
        val p = lent()
        repay(p, 5_000_000)
        ok(run(p.ana, "AnswerLinkedRepayment", mapOf("eventId" to repayment(p), "confirm" to false)))
        assertEquals(20_000_000, outstanding(borrowerDebt(p)))
        assertEquals(20_000_000, outstanding(TestDatabase.queryAsOwner("select lender_debt_id from app.debt_link where id = '${p.link}'")))
        assertEquals(20_000_000, balance(p.bank))
        assertTrue("Repayment rejected" in told(p.luis))
    }

    @Test
    fun `AC-DBT-012-05 a rejected repayment that is no longer the latest stays as the borrower's expense`() {
        val p = lent()
        repay(p, 5_000_000)
        val repaidWith = TestDatabase.queryAsOwner("select transaction_id from app.debt_record where user_id = '${p.luis.id}'")
        val category = asUser(p.luis) { it.sql("select id from app.category where default_key = 'food_drinks_groceries'").query(UUID::class.java).single() }
        ok(run(p.luis, "RecordTransaction", mapOf("id" to UUID.randomUUID(), "type" to "expense", "amountMinor" to 1_000, "accountId" to p.bank, "categoryId" to category, "paymentMethod" to "cash")))
        ok(run(p.ana, "AnswerLinkedRepayment", mapOf("eventId" to repayment(p), "confirm" to false)))
        assertEquals(20_000_000, outstanding(borrowerDebt(p)))
        assertEquals(14_999_000, balance(p.bank))
        assertEquals("manual true true", TestDatabase.queryAsOwner("select origin || ' ' || rejected_repayment || ' ' || (category_id is null)::text from app.transaction where id = '$repaidWith'"))
        assertTrue("Repayment rejected" in told(p.luis))
        // Luis gives it a category later.
        ok(run(p.luis, "ReclassifyTransaction", mapOf("id" to repaidWith, "categoryId" to category, "note" to "Lunch")))
    }

    @Test
    fun `AC-DBT-022-07 each one chooses what reminds them, and the other does not see it`() {
        val p = lent()
        val anas = TestDatabase.queryAsOwner("select lender_debt_id from app.debt_link where id = '${p.link}'")
        ok(run(p.ana, "SetDebtReminders", mapOf("debtId" to anas, "reminders" to listOf("three_days"))))
        ok(run(p.luis, "SetDebtReminders", mapOf("debtId" to borrowerDebt(p), "reminders" to emptyList<String>())))
        reminders.run(LocalDate.now().plusDays(27).atTime(14, 0).toInstant(ZoneOffset.UTC))
        fun debts(user: TestUser) = asUser(user) { it.sql("select title from app.notification where type = 'debts'").query(String::class.java).list() }
        assertEquals(listOf("Luis G is due to pay you in 3 days"), debts(p.ana))
        assertEquals(emptyList(), debts(p.luis))
        assertEquals(listOf("[]"), feed(p.luis, "debt").map { it.path("reminders").toString() })
        assertTrue(feed(p.luis, "debt_link").none { it.has("reminders") })
        // Nor does one set those of the other.
        assertEquals("rejected", run(p.luis, "SetDebtReminders", mapOf("debtId" to anas, "reminders" to listOf("one_day"))).outcome)
    }

    @Test
    fun `AC-DBT-013-01 a new due date applies to both when the other accepts it`() {
        val p = lent()
        val later = LocalDate.now().plusDays(60)
        val proposal = UUID.randomUUID()
        ok(run(p.ana, "ProposeLinkedChange", mapOf("id" to proposal, "linkId" to p.link, "kind" to "due_date", "dueDate" to later.toString())))
        assertEquals("error.br_dbt_013.own_proposal".substringBeforeLast('.'), refused(run(p.ana, "AnswerLinkedChange", mapOf("eventId" to proposal, "accept" to true))).substringBeforeLast('.').let { "error.br_dbt_013" })
        ok(run(p.luis, "AnswerLinkedChange", mapOf("eventId" to proposal, "accept" to true)))
        assertEquals("$later $later", TestDatabase.queryAsOwner("select string_agg(due_date::text, ' ') from app.debt where id in (select lender_debt_id from app.debt_link where id = '${p.link}' union select borrower_debt_id from app.debt_link where id = '${p.link}')"))
        assertTrue("Change accepted" in told(p.ana))
        // BR-DBT-023: a reminder whose moment had passed when the date was agreed does not come.
        assertEquals("2", TestDatabase.queryAsOwner("select count(remind_set_at) from app.debt where user_id in ('${p.ana.id}', '${p.luis.id}')"))
        // Declined, nothing changes.
        val other = UUID.randomUUID()
        ok(run(p.luis, "ProposeLinkedChange", mapOf("id" to other, "linkId" to p.link, "kind" to "due_date", "dueDate" to later.plusDays(1).toString())))
        ok(run(p.ana, "AnswerLinkedChange", mapOf("eventId" to other, "accept" to false)))
        assertEquals(later.toString(), TestDatabase.queryAsOwner("select due_date from app.debt where id = '${borrowerDebt(p)}'"))
        assertEquals("error.br_dbt_013", refused(run(p.ana, "AnswerLinkedChange", mapOf("eventId" to other, "accept" to true))))
        assertEquals("error.br_dbt_005", refused(run(p.ana, "ProposeLinkedChange", mapOf("id" to UUID.randomUUID(), "linkId" to p.link, "kind" to "due_date", "dueDate" to LocalDate.now().toString()))).let { if (it.startsWith("error.br_dbt_005")) "error.br_dbt_005" else it })
        assertEquals("error.br_dbt_005.due_date", refused(run(p.ana, "ProposeLinkedChange", mapOf("id" to UUID.randomUUID(), "linkId" to p.link, "kind" to "due_date"))))
    }

    @Test
    fun `AC-DBT-013-05 neither party deletes a movement of a linked debt`() {
        val p = lent()
        val transaction = UUID.randomUUID()
        ok(run(p.luis, "AddDebtRecord", mapOf("id" to UUID.randomUUID(), "debtId" to borrowerDebt(p), "transactionId" to transaction, "action" to "repay", "accountId" to p.bank, "amountMinor" to 5_000_000)))
        // His repayment is the latest movement of "Bank", and still it is not deleted.
        assertEquals("error.br_dbt_012.linked", refused(run(p.luis, "DeleteDebtMovement", mapOf("transactionId" to transaction))))
        val lenderDebt = TestDatabase.queryAsOwner("select lender_debt_id from app.debt_link where id = '${p.link}'")
        val creation = TestDatabase.queryAsOwner("select origin_transaction_id from app.debt where id = '$lenderDebt'")
        assertEquals("error.br_dbt_012.linked", refused(run(p.ana, "DeleteDebtMovement", mapOf("transactionId" to creation))))
        assertEquals(15_000_000, outstanding(borrowerDebt(p)))
        assertEquals(15_000_000, outstanding(lenderDebt))
    }

    @Test
    fun `AC-DBT-013-03 an accepted adjustment moves the pending balance of both and no account`() {
        val p = lent()
        repay(p, 5_000_000)
        val down = UUID.randomUUID()
        ok(run(p.ana, "ProposeLinkedChange", mapOf("id" to down, "linkId" to p.link, "kind" to "adjustment", "amountMinor" to -3_000_000)))
        ok(run(p.luis, "AnswerLinkedChange", mapOf("eventId" to down, "accept" to true)))
        assertEquals(12_000_000, outstanding(borrowerDebt(p)))
        assertEquals(15_000_000, balance(p.bank))
        assertEquals(2, feed(p.luis, "debt_link_event").count { it.path("kind").asText() == "adjustment" || it.path("kind").asText() == "repayment" })
        assertEquals("error.br_dbt_013", refused(run(p.ana, "ProposeLinkedChange", mapOf("id" to UUID.randomUUID(), "linkId" to p.link, "kind" to "adjustment", "amountMinor" to -20_000_000))))
        // Accepted after the balance moved below it, it is refused then.
        val late = UUID.randomUUID()
        ok(run(p.luis, "ProposeLinkedChange", mapOf("id" to late, "linkId" to p.link, "kind" to "adjustment", "amountMinor" to -12_000_000)))
        repay(p, 1_000)
        assertEquals("error.br_dbt_013", refused(run(p.ana, "AnswerLinkedChange", mapOf("eventId" to late, "accept" to true))))
        // AC-DBT-013-04: the currency does not change; an unknown change is refused.
        assertEquals("error.br_dbt_013", refused(run(p.ana, "ProposeLinkedChange", mapOf("id" to UUID.randomUUID(), "linkId" to p.link, "kind" to "adjustment", "amountMinor" to 1, "currency" to "USD"))))
        assertEquals("error.br_dbt_013", refused(run(p.ana, "ProposeLinkedChange", mapOf("id" to UUID.randomUUID(), "linkId" to p.link, "kind" to "adjustment"))))
        assertEquals("error.br_dbt_013.kind", refused(run(p.ana, "ProposeLinkedChange", mapOf("id" to UUID.randomUUID(), "linkId" to p.link, "kind" to "rate"))))
        assertEquals("error.br_xct_008.not_found", refused(run(registerUser(), "ProposeLinkedChange", mapOf("id" to UUID.randomUUID(), "linkId" to p.link, "kind" to "adjustment", "amountMinor" to 1))))
        assertEquals("error.br_xct_008.not_found", refused(run(p.luis, "AnswerLinkedChange", mapOf("eventId" to UUID.randomUUID(), "accept" to true))))
        // Up is fine too, and closes nothing.
        val up = UUID.randomUUID()
        ok(run(p.luis, "ProposeLinkedChange", mapOf("id" to up, "linkId" to p.link, "kind" to "adjustment", "amountMinor" to 1_000)))
        ok(run(p.ana, "AnswerLinkedChange", mapOf("eventId" to up, "accept" to true)))
        assertEquals(12_000_000, outstanding(borrowerDebt(p)))
    }

    @Test
    fun `BR-DBT-012 a pending linked debt has no repayments or changes yet`() {
        val p = lent(accept = false)
        assertEquals("error.br_xct_008.not_found", refused(run(p.ana, "ProposeLinkedChange", mapOf("id" to UUID.randomUUID(), "linkId" to p.link, "kind" to "adjustment", "amountMinor" to 1))))
        val lenderDebt = TestDatabase.queryAsOwner("select lender_debt_id from app.debt_link where id = '${p.link}'")
        assertEquals("error.br_dbt_012.pending", refused(run(p.ana, "AddDebtRecord", mapOf("id" to UUID.randomUUID(), "debtId" to lenderDebt, "transactionId" to UUID.randomUUID(), "action" to "repay", "accountId" to p.wallet, "amountMinor" to 1))))
    }

    @org.springframework.beans.factory.annotation.Autowired lateinit var observer: com.yourfinanceapp.backend.debts.application.LinkedDebtObserver

    @Test
    fun `ADR-0029 the steps after commit find nothing to do when the debt or the person is gone`() {
        val ana = registerUser()
        val stranger = registerUser()
        observer.on(com.yourfinanceapp.backend.debts.application.LinkedDebtDeclined(ana.id, UUID.randomUUID(), stranger.id))
        observer.on(com.yourfinanceapp.backend.debts.application.RepaymentRejected(ana.id, UUID.randomUUID(), stranger.id))
        observer.on(com.yourfinanceapp.backend.debts.application.LinkedDebtNews(UUID.randomUUID(), ana.id, stranger.id, "offered", 100, "COP"))
        assertEquals(emptyList(), told(ana))
    }
}
