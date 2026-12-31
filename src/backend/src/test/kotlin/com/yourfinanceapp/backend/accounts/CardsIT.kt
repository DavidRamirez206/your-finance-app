package com.yourfinanceapp.backend.accounts

import com.fasterxml.jackson.databind.JsonNode
import com.yourfinanceapp.backend.common.security.FakeTokenVerifier
import com.yourfinanceapp.backend.support.CommandAnswer
import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestUser
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get

/** Cards as things of their own (DEC-247: FR-ACC-022, BR-ACC-027), their handling fee (DEC-248: BR-ACC-030) and BR-TRX-028. */
class CardsIT : IntegrationTest() {
    private var clock = Instant.parse("2026-03-10T15:00:00Z")

    private fun send(user: TestUser, type: String, payload: Map<String, Any?>): CommandAnswer = command(user, type, payload, recordedAt = clock.plusSeconds(60).also { clock = it })
    private fun ok(answer: CommandAnswer) = answer.also { assertEquals("accepted", it.outcome, it.body.toString()) }
    private fun refused(rule: String, answer: CommandAnswer) = assertEquals(rule, answer.ruleId, answer.body.toString())

    private fun account(id: UUID, type: String, balance: Long = 500_000_00, currency: String = "COP") = mapOf("id" to id, "name" to "Bank ${id.toString().take(8)}", "description" to "", "type" to type,
        "currency" to currency, "color" to "#2E7D32", "initialBalanceMinor" to balance) +
        if (type == "credit_card") mapOf("creditLimitMinor" to 2_000_000_00, "interestRate" to "24", "rateType" to "namv") else emptyMap()

    private fun opened(user: TestUser, type: String, balance: Long = if (type == "credit_card") 0 else 500_000_00): UUID = UUID.randomUUID().also { ok(send(user, "CreateAccount", account(it, type, balance))) }
    private fun card(id: UUID, account: UUID?, name: String = "Visa debit") = mapOf("id" to id, "name" to name, "accountId" to account)
    private fun debit(user: TestUser, account: UUID): UUID = UUID.randomUUID().also { ok(send(user, "CreateCard", card(it, account))) }

    private fun fee(id: UUID, card: UUID, account: UUID, date: String = "2026-03-15", currency: String = "COP", extra: Map<String, Any?> = emptyMap()) = mapOf(
        "id" to id, "type" to "expense", "name" to "Handling fee", "accountId" to account, "amountMinor" to 15_000_00, "currency" to currency, "paymentMethod" to "bank_transfer",
        "paymentDate" to date, "recurrence" to mapOf("unit" to "month", "every" to 1, "monthlyMode" to "by_day", "monthDay" to date.takeLast(2).toInt()), "cardId" to card) + extra
    private fun sendFee(user: TestUser, type: String, payload: Map<String, Any?>): CommandAnswer {
        val category = asUser(user) { it.sql("select id from app.category where default_key = 'financial_expenses_fees'").query(UUID::class.java).single() }
        return send(user, type, payload + ("categoryId" to category))
    }

    /** What another device downloads: the rows of a table, or the ids it has to forget. */
    private fun changes(user: TestUser): JsonNode = mapper.readTree(mockMvc.perform(get("/v1/changes?since=0&limit=1000").header(FakeTokenVerifier.HEADER, user.firebaseUid)).andReturn().response.contentAsString)
    private fun downloaded(user: TestUser, table: String, id: UUID): JsonNode? = changes(user).path("changes").lastOrNull { it.path("table").asText() == table && it.path("row").path("id").asText() == id.toString() }?.path("row")
    private fun gone(user: TestUser, id: UUID) = changes(user).path("tombstones").any { it.path("id").asText() == id.toString() }

    private fun expense(user: TestUser, account: UUID, method: String): Pair<UUID, CommandAnswer> {
        val category = asUser(user) { it.sql("select id from app.category where type = 'expense' and parent_id is not null limit 1").query(UUID::class.java).single() }
        val id = UUID.randomUUID()
        return id to send(user, "RecordTransaction", mapOf("id" to id, "type" to "expense", "amountMinor" to 20_000_00, "accountId" to account, "categoryId" to category, "paymentMethod" to method))
    }

    @Test
    fun `AC-ACC-022-01 a debit card is a thing of its own that reaches every device, is changed, moved and removed`() {
        val ana = registerUser()
        val savings = opened(ana, "savings"); val checking = opened(ana, "checking")
        val visa = debit(ana, savings)
        // An account can have more than one card.
        val other = debit(ana, savings)
        assertEquals(listOf("debit", "Visa debit", savings.toString()), downloaded(ana, "card", visa)!!.let { listOf(it.path("kind").asText(), it.path("name").asText(), it.path("account_id").asText()) })
        val (paid, answer) = expense(ana, savings, "debit_card")
        ok(answer)
        ok(send(ana, "UpdateCard", card(visa, checking, " Mastercard debit ")))
        assertEquals("Mastercard debit" to checking.toString(), downloaded(ana, "card", visa)!!.let { it.path("name").asText() to it.path("account_id").asText() })
        ok(send(ana, "DeleteCard", mapOf("id" to visa)))
        assertTrue(gone(ana, visa))
        assertNotNull(downloaded(ana, "card", other))
        // What was paid with it stays as it was recorded, and the purchase took the money of the account.
        assertEquals("debit_card", asUser(ana) { it.sql("select payment_method from app.transaction where id = ?").param(paid).query(String::class.java).single() })
        assertEquals(480_000_00, downloaded(ana, "account", savings)!!.path("balance_minor").asLong())
    }

    @Test
    fun `AC-TRX-008-07 an expense keeps which debit card of the account paid it, also when it was planned`() {
        val ana = registerUser(); val luis = registerUser()
        val savings = opened(ana, "savings"); val checking = opened(ana, "checking")
        val visa = debit(ana, savings); val master = debit(ana, savings); val payroll = debit(ana, checking)
        val theirs = debit(luis, opened(luis, "savings"))
        val category = asUser(ana) { it.sql("select id from app.category where type = 'expense' and parent_id is not null limit 1").query(UUID::class.java).single() }
        fun pay(id: UUID, card: UUID?, method: String = "debit_card", account: UUID = savings) =
            mapOf("id" to id, "type" to "expense", "amountMinor" to 1_000_00, "accountId" to account, "categoryId" to category, "paymentMethod" to method, "debitCardId" to card)
        fun card(table: String, id: UUID) = downloaded(ana, table, id)!!.path("debit_card_id").let { if (it.isNull || it.isMissingNode) null else UUID.fromString(it.asText()) }
        val paid = UUID.randomUUID()
        ok(send(ana, "RecordTransaction", pay(paid, visa)))
        assertEquals(visa, card("transaction", paid))
        ok(send(ana, "EditTransaction", pay(paid, master)))
        assertEquals(master, card("transaction", paid))
        // An app that does not know the cards leaves it; another method has none.
        ok(send(ana, "EditTransaction", pay(paid, null)))
        assertEquals(master, card("transaction", paid))
        ok(send(ana, "EditTransaction", pay(paid, master, "cash")))
        assertNull(card("transaction", paid))
        // A card of another account or person never stops the expense: it is recorded without it.
        for (other in listOf(payroll, theirs, UUID.randomUUID())) { ok(send(ana, "EditTransaction", pay(paid, other))); assertNull(card("transaction", paid)) }

        val plan = UUID.randomUUID()
        val rent = mapOf("id" to plan, "type" to "expense", "name" to "Rent", "categoryId" to category, "accountId" to savings, "amountMinor" to 2_000_00, "currency" to "COP", "paymentMethod" to "debit_card", "paymentDate" to "2026-03-12", "debitCardId" to visa,
            "recurrence" to mapOf("unit" to "month", "every" to 1, "monthlyMode" to "by_day", "monthDay" to 12))
        ok(send(ana, "CreatePlannedPayment", rent))
        assertEquals(visa, card("planned_payment", plan))
        val due = asUser(ana) { it.sql("select id from app.occurrence where planned_payment_id = ? order by due_date limit 3").param(plan).query(UUID::class.java).list() }
        fun confirm(occurrence: UUID, extra: Map<String, Any?> = emptyMap()): UUID = UUID.randomUUID().also { ok(send(ana, "ConfirmOccurrence", mapOf("occurrenceId" to occurrence, "transactionId" to it) + extra)) }
        assertEquals(visa, card("transaction", confirm(due[0])))
        assertEquals(master, card("transaction", confirm(due[1], mapOf("debitCardId" to master))))
        assertEquals(payroll, card("transaction", confirm(due[2], mapOf("payingAccountId" to checking, "paymentMethod" to "debit_card", "debitCardId" to payroll))))
        ok(send(ana, "UpdatePlannedPayment", rent + mapOf("debitCardId" to master)))
        assertEquals(master, card("planned_payment", plan))
        // The card goes; what it paid stays.
        val last = UUID.randomUUID()
        ok(send(ana, "RecordTransaction", pay(last, master)))
        ok(send(ana, "DeleteCard", mapOf("id" to master)))
        assertEquals(listOf(null, null), listOf(card("transaction", last), card("planned_payment", plan)))
        assertEquals("debit_card", downloaded(ana, "transaction", last)!!.path("payment_method").asText())
    }

    @Test
    fun `AC-ACC-022-06 BR-ACC-027 a debit card without a savings, checking or general account is refused`() {
        val ana = registerUser()
        val cash = opened(ana, "cash"); val savings = opened(ana, "savings")
        refused("BR-ACC-027", send(ana, "CreateCard", card(UUID.randomUUID(), null)))
        refused("BR-ACC-027", send(ana, "CreateCard", card(UUID.randomUUID(), cash)))
        refused("BR-ACC-027", send(ana, "CreateCard", card(UUID.randomUUID(), savings, " ")))
        val visa = debit(ana, savings)
        refused("BR-ACC-027", send(ana, "UpdateCard", card(visa, null)))
        // The account keeps a type that has cards while it has one.
        refused("BR-ACC-027", send(ana, "UpdateAccount", account(savings, "cash")))
        ok(send(ana, "UpdateAccount", account(savings, "checking")))
        ok(send(ana, "UpdateAccount", account(savings, "general")))
        ok(send(ana, "DeleteCard", mapOf("id" to visa)))
        ok(send(ana, "UpdateAccount", account(savings, "cash")))
    }

    @Test
    fun `BR-ACC-027 a card and its account are the user's own`() {
        val ana = registerUser(); val luis = registerUser()
        val savings = opened(ana, "savings"); val visa = debit(ana, savings)
        assertEquals("BR-XCT-008", send(luis, "CreateCard", card(UUID.randomUUID(), savings)).ruleId)
        assertEquals("BR-XCT-008", send(luis, "UpdateCard", card(visa, opened(luis, "savings"))).ruleId)
        assertEquals("BR-XCT-008", send(luis, "DeleteCard", mapOf("id" to visa)).ruleId)
        assertNull(downloaded(luis, "card", visa))
    }

    @Test
    fun `AC-ACC-022-07 a credit card has its card, which can have the account it is paid from`() {
        val ana = registerUser()
        val credit = opened(ana, "credit_card"); val savings = opened(ana, "savings")
        assertEquals("credit" to true, downloaded(ana, "card", credit)!!.let { it.path("kind").asText() to it.path("account_id").isNull })
        refused("BR-ACC-027", send(ana, "UpdateCard", card(credit, credit)))
        ok(send(ana, "UpdateCard", card(credit, savings)))
        assertEquals(savings.toString(), downloaded(ana, "card", credit)!!.path("account_id").asText())
        refused("BR-ACC-027", send(ana, "DeleteCard", mapOf("id" to credit)))
        // The account it is paid from goes, the card stays; the card goes with its own record.
        ok(send(ana, "DeleteAccount", mapOf("id" to savings)))
        assertTrue(downloaded(ana, "card", credit)!!.path("account_id").isNull)
        ok(send(ana, "DeleteAccount", mapOf("id" to credit)))
        assertTrue(gone(ana, credit))
        assertNull(downloaded(ana, "card", credit))
    }

    @Test
    fun `BR-ACC-027 the debit card goes with its account, and a card that stops being of credit is no card`() {
        val ana = registerUser()
        val savings = opened(ana, "savings"); val visa = debit(ana, savings); val credit = opened(ana, "credit_card")
        ok(send(ana, "DeleteAccount", mapOf("id" to savings)))
        assertTrue(gone(ana, visa))
        ok(send(ana, "UpdateAccount", account(credit, "general", 0)))
        assertNull(downloaded(ana, "card", credit))
        ok(send(ana, "UpdateAccount", account(credit, "credit_card", 0)))
        assertNotNull(downloaded(ana, "card", credit))
    }

    @Test
    fun `AC-ACC-025-01 BR-ACC-030 the handling fee of a card is a planned payment charged where the card spends`() {
        val ana = registerUser()
        val savings = opened(ana, "savings"); val checking = opened(ana, "checking"); val visa = debit(ana, savings); val credit = opened(ana, "credit_card")
        val id = UUID.randomUUID()
        refused("BR-ACC-030", sendFee(ana, "CreatePlannedPayment", fee(id, visa, checking)))
        refused("BR-ACC-030", sendFee(ana, "CreatePlannedPayment", fee(id, visa, savings, date = "2026-03-29")))
        refused("BR-ACC-030", sendFee(ana, "CreatePlannedPayment", fee(id, visa, savings, extra = mapOf("recurrence" to null))))
        ok(sendFee(ana, "CreatePlannedPayment", fee(id, visa, savings)))
        assertEquals(visa.toString(), downloaded(ana, "planned_payment", id)!!.path("card_id").asText())
        refused("BR-ACC-030", sendFee(ana, "CreatePlannedPayment", fee(UUID.randomUUID(), visa, savings)))
        // Nothing is paid by itself.
        assertEquals(500_000_00, downloaded(ana, "account", savings)!!.path("balance_minor").asLong())
        refused("BR-ACC-030", sendFee(ana, "UpdatePlannedPayment", fee(id, visa, checking)))
        ok(sendFee(ana, "UpdatePlannedPayment", fee(id, visa, savings, extra = mapOf("amountMinor" to 16_000_00))))
        assertEquals(visa.toString(), downloaded(ana, "planned_payment", id)!!.path("card_id").asText())
        // It follows the card to another account of its currency.
        ok(send(ana, "UpdateCard", card(visa, checking)))
        assertEquals(checking.toString(), downloaded(ana, "planned_payment", id)!!.path("account_id").asText())
        // A credit card charges it to itself.
        ok(sendFee(ana, "CreatePlannedPayment", fee(UUID.randomUUID(), credit, credit, extra = mapOf("paymentMethod" to "credit_card"))))
    }

    @Test
    fun `AC-ACC-025-02 paying the fee takes the money of the account, and removing the card removes what was pending`() {
        val ana = registerUser()
        val savings = opened(ana, "savings"); val visa = debit(ana, savings); val id = UUID.randomUUID()
        ok(sendFee(ana, "CreatePlannedPayment", fee(id, visa, savings)))
        val first = asUser(ana) { it.sql("select id from app.occurrence where planned_payment_id = ? order by due_date limit 1").param(id).query(UUID::class.java).single() }
        val paid = UUID.randomUUID()
        ok(send(ana, "ConfirmOccurrence", mapOf("occurrenceId" to first, "transactionId" to paid)))
        assertEquals(485_000_00, downloaded(ana, "account", savings)!!.path("balance_minor").asLong())
        ok(send(ana, "DeleteCard", mapOf("id" to visa)))
        assertTrue(gone(ana, id))
        assertNotNull(downloaded(ana, "transaction", paid))
        assertEquals(485_000_00, downloaded(ana, "account", savings)!!.path("balance_minor").asLong())
    }

    @Test
    fun `BR-ACC-030 the fee keeps the currency of its account`() {
        val ana = registerUser()
        asUser(ana) { it.sql("insert into app.user_currency (user_id, code) values (?, 'USD') on conflict do nothing").param(ana.id).update() }
        val savings = opened(ana, "savings"); val visa = debit(ana, savings); val dollars = UUID.randomUUID()
        ok(send(ana, "CreateAccount", account(dollars, "savings", currency = "USD")))
        refused("BR-ACC-030", sendFee(ana, "CreatePlannedPayment", fee(UUID.randomUUID(), visa, savings, currency = "USD")))
        ok(sendFee(ana, "CreatePlannedPayment", fee(UUID.randomUUID(), visa, savings)))
        refused("BR-ACC-030", send(ana, "UpdateCard", card(visa, dollars)))
        refused("BR-ACC-030", send(ana, "UpdateAccount", account(savings, "savings", currency = "USD")))
    }

    @Test
    fun `BR-TRX-028 only an expense of a savings, checking or general account is paid by debit card`() {
        val ana = registerUser()
        val accounts = listOf("savings", "checking", "general", "bonus").associateWith { opened(ana, it) }
        for (type in listOf("savings", "checking", "general")) {
            val (id, answer) = expense(ana, accounts.getValue(type), "debit_card")
            ok(answer)
            assertEquals("debit_card", asUser(ana) { it.sql("select payment_method from app.transaction where id = ?").param(id).query(String::class.java).single() })
        }
        assertEquals("BR-TRX-028", expense(ana, accounts.getValue("bonus"), "debit_card").second.ruleId)
    }

    @Test
    fun `DEC-195 the debit card of a disabled account does not change there, and can move to another`() {
        val ana = registerUser()
        val savings = opened(ana, "savings", 0); val visa = debit(ana, savings)
        ok(send(ana, "DisableAccount", mapOf("id" to savings)))
        assertEquals("BR-ACC-026", send(ana, "UpdateCard", card(visa, savings, "Mastercard debit")).ruleId)
        assertEquals("BR-ACC-026", send(ana, "CreateCard", card(UUID.randomUUID(), savings)).ruleId)
        assertEquals("Visa debit", downloaded(ana, "card", visa)!!.path("name").asText())
        ok(send(ana, "UpdateCard", card(visa, opened(ana, "checking"))))
    }
}
