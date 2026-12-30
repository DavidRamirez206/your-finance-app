package com.yourfinanceapp.backend.transactions

import com.yourfinanceapp.backend.support.CommandAnswer
import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestDatabase
import com.yourfinanceapp.backend.support.TestUser
import com.yourfinanceapp.backend.transactions.application.TransactionLedger
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** `RecordTransaction`, `EditTransaction`, `ReclassifyTransaction` and `DeleteTransaction` (FR-TRX-001 to FR-TRX-029). */
class TransactionCommandsIT : IntegrationTest() {
    private var clock: Instant = Instant.now().minusSeconds(3_600)

    /** Each recording is one second later than the previous one. */
    private fun tick(): Instant = clock.plusSeconds(1).also { clock = it }

    private fun account(
        user: TestUser,
        name: String,
        type: String = "cash",
        balance: Long = 0,
        currency: String = "COP",
        extra: Map<String, Any?> = emptyMap(),
    ): UUID {
        val id = UUID.randomUUID()
        val answer = command(
            user, "CreateAccount",
            mapOf("id" to id, "name" to name, "description" to name, "type" to type, "currency" to currency, "color" to "#2E7D32", "initialBalanceMinor" to balance) + extra,
        )
        assertEquals("accepted", answer.outcome, answer.body.toString())
        return id
    }

    private fun visa(user: TestUser, limit: Long = 200_000_000, balance: Long = 0, rate: String = "24.00", rateType: String = "namv") =
        account(user, "Visa", "credit_card", balance, extra = mapOf("creditLimitMinor" to limit, "interestRate" to rate, "rateType" to rateType))

    private fun category(user: TestUser, key: String): UUID =
        asUser(user) { it.sql("select id from app.category where default_key = ?").param(key).query(UUID::class.java).single() }

    private fun tag(user: TestUser, name: String): UUID = UUID.randomUUID().also { id ->
        asUser(user) { it.sql("insert into app.tag (id, user_id, name, color) values (?, ?, ?, '#2E7D32')").params(id, user.id, name).update() }
    }

    private fun balance(user: TestUser, accountId: UUID): Long =
        asUser(user) { it.sql("select balance_minor from app.account where id = ?").param(accountId).query(Long::class.java).single() }

    private fun latest(user: TestUser, accountId: UUID): UUID? = asUser(user) {
        it.sql("select transaction_id from app.account_entry where account_id = ? and not deleted order by sequence desc limit 1")
            .param(accountId).query(UUID::class.java).list().firstOrNull()
    }

    private fun <T> column(user: TestUser, id: UUID, column: String, type: Class<T>): T? =
        asUser(user) { it.sql("select $column from app.transaction where id = ?").param(id).query { rs, _ -> rs.getObject(1, type) }.list()[0] }

    private fun income(user: TestUser, accountId: UUID?, amount: Long, id: UUID = UUID.randomUUID(), extra: Map<String, Any?> = emptyMap()) =
        id to command(
            user, "RecordTransaction",
            mapOf("id" to id, "type" to "income", "amountMinor" to amount, "accountId" to accountId, "categoryId" to category(user, "income_salary"), "paymentMethod" to "bank_transfer") + extra,
            recordedAt = tick(),
        )

    private fun expensePayload(user: TestUser, id: UUID, accountId: UUID, amount: Long, method: String? = "cash", key: String = "food_drinks_restaurant") =
        mapOf("id" to id, "type" to "expense", "amountMinor" to amount, "accountId" to accountId, "categoryId" to category(user, key), "paymentMethod" to method)

    private fun expense(user: TestUser, accountId: UUID, amount: Long, method: String? = "cash", extra: Map<String, Any?> = emptyMap(), recordedAt: Instant = tick()): Pair<UUID, CommandAnswer> {
        val id = UUID.randomUUID()
        return id to command(user, "RecordTransaction", expensePayload(user, id, accountId, amount, method) + extra, recordedAt = recordedAt)
    }

    private fun transferPayload(id: UUID, source: UUID, destination: UUID, amount: Long) = mapOf(
        "id" to id, "type" to "transfer", "amountMinor" to amount, "sourceAccountId" to source, "destinationAccountId" to destination, "paymentMethod" to "bank_transfer",
    )

    private fun transfer(user: TestUser, source: UUID, destination: UUID, amount: Long, extra: Map<String, Any?> = emptyMap(), recordedAt: Instant = tick()): Pair<UUID, CommandAnswer> {
        val id = UUID.randomUUID()
        return id to command(user, "RecordTransaction", transferPayload(id, source, destination, amount) + extra, recordedAt = recordedAt)
    }

    private fun accepted(answer: CommandAnswer) = assertEquals("accepted", answer.outcome, answer.body.toString())

    private fun installments(user: TestUser, transactionId: UUID): List<Triple<LocalDate, Long, Long>> = asUser(user) {
        it.sql(
            """
            select i.due_date, i.principal_minor, i.interest_minor from app.installment i
            join app.installment_plan p on p.id = i.plan_id where p.origin_transaction_id = ? order by i.number
            """,
        ).param(transactionId).query { rs, _ -> Triple(rs.getObject(1, LocalDate::class.java), rs.getLong(2), rs.getLong(3)) }.list()
    }

    // ---- FR-TRX-001: income ----

    private fun original(user: TestUser, id: UUID): Pair<Long?, String?> = column(user, id, "original_amount_minor", Long::class.javaObjectType) to column(user, id, "original_currency", String::class.java)?.trim()

    @Test
    fun `AC-TRX-001-07 an income typed in another currency is recorded in the account's and keeps what was typed`() {
        val user = registerUser()
        val bank = account(user, "Bancolombia", "checking")
        // 100.00 USD at 4,100.00 COP, converted on the device.
        val (id, answer) = income(user, bank, 41_000_000, extra = mapOf("originalAmountMinor" to 10_000, "originalCurrency" to "usd"))
        assertEquals("accepted", answer.outcome, answer.body.toString())
        assertEquals(41_000_000L, balance(user, bank))
        assertEquals("COP", column(user, id, "currency", String::class.java)!!.trim())
        assertEquals(10_000L to "USD", original(user, id))
    }

    @Test
    fun `AC-TRX-002-11 an expense typed in the local currency from an account in another is worth exactly that`() {
        val user = registerUser()
        val dollars = account(user, "Dollars", "cash", 10_000, "USD")
        // 13,000.00 COP at 4,100.00 are 3.17 USD, which at that rate would come back as 12,997.00.
        val (id, answer) = expense(user, dollars, 317, extra = mapOf("originalAmountMinor" to 1_300_000, "originalCurrency" to "COP"))
        assertEquals("accepted", answer.outcome, answer.body.toString())
        assertEquals(9_683L, balance(user, dollars))
        val rate = column(user, id, "local_rate", java.math.BigDecimal::class.java)!!
        assertEquals(1_300_000L, com.yourfinanceapp.rules.currency.Conversion.convert(317, rate))
        // Edited into the account's own currency, nothing more is kept.
        val edited = command(user, "EditTransaction", expensePayload(user, id, dollars, 400) + mapOf("originalAmountMinor" to 400, "originalCurrency" to "USD"), recordedAt = tick())
        assertEquals("accepted", edited.outcome, edited.body.toString())
        assertEquals(null to null, original(user, id))
    }

    @Test
    fun `BR-TRX-027 what was typed needs its currency, one the app offers, and never a transfer`() {
        val user = registerUser()
        val wallet = account(user, "Wallet", balance = 1_000_000)
        val bank = account(user, "Bank", "checking", 1_000_000)
        assertEquals("BR-TRX-027", expense(user, wallet, 1_000, extra = mapOf("originalAmountMinor" to 100)).second.ruleId)
        assertEquals("BR-TRX-027", expense(user, wallet, 1_000, extra = mapOf("originalCurrency" to "USD")).second.ruleId)
        assertEquals("FR-CUR-002", expense(user, wallet, 1_000, extra = mapOf("originalAmountMinor" to 100, "originalCurrency" to "XXX")).second.ruleId)
        val transfer = command(
            user, "RecordTransaction",
            mapOf("id" to UUID.randomUUID(), "type" to "transfer", "amountMinor" to 1_000, "sourceAccountId" to wallet, "destinationAccountId" to bank, "paymentMethod" to "cash",
                "originalAmountMinor" to 100, "originalCurrency" to "USD"),
            recordedAt = tick(),
        )
        assertEquals("BR-TRX-027", transfer.ruleId)
        assertEquals(1_000_000L, balance(user, wallet))
    }

    @Test
    fun `AC-TRX-001-01 record an income`() {
        val user = registerUser()
        val checking = account(user, "Checking", "checking", 50_000_000)
        val (id, answer) = income(user, checking, 200_000_000)
        accepted(answer)
        assertEquals(250_000_000L, balance(user, checking))
        assertEquals(id, latest(user, checking))
        assertEquals(250_000_000L, answer.body.path("result").path("balances").path(0).path("balanceMinor").asLong())
    }

    @Test
    fun `AC-TRX-001-02 category required`() {
        val user = registerUser()
        val checking = account(user, "Checking", "checking")
        val answer = income(user, checking, 1_000, extra = mapOf("categoryId" to null)).second
        assertEquals("BR-TRX-002", answer.ruleId)
        assertEquals(0L, balance(user, checking))
    }

    @Test
    fun `AC-TRX-001-03 credit card not offered`() {
        val user = registerUser()
        val card = visa(user, balance = -10_000)
        assertEquals("BR-TRX-003", income(user, card, 1_000).second.ruleId)
        assertEquals(-10_000L, balance(user, card))
    }

    @Test
    fun `AC-TRX-001-04 amount bounds`() {
        val user = registerUser()
        val checking = account(user, "Checking", "checking")
        assertEquals("BR-TRX-001", income(user, checking, 0).second.ruleId)
        assertEquals("BR-TRX-001", income(user, checking, 100_000_000_000).second.ruleId)
        accepted(income(user, checking, 1).second)
        accepted(income(user, checking, 99_999_999_999).second)
    }

    @Test
    fun `AC-TRX-001-05 timestamp assigned`() {
        val user = registerUser()
        val checking = account(user, "Checking", "checking")
        val id = UUID.randomUUID()
        val recordedAt = Instant.parse("2026-03-10T19:30:00Z")
        accepted(
            command(
                user, "RecordTransaction",
                mapOf("id" to id, "type" to "income", "amountMinor" to 1_000, "accountId" to checking, "categoryId" to category(user, "income_salary"), "paymentMethod" to "cash"),
                recordedAt = recordedAt,
            ),
        )
        val stored = asUser(user) { it.sql("select recorded_at = ?::timestamptz and recorded_zone = 'America/Bogota' and received_at is not null from app.transaction where id = ?").params(recordedAt.toString(), id).query(Boolean::class.java).single() }
        assertTrue(stored)
    }

    @Test
    fun `BR-TRX-023 gross amount of an income`() {
        val user = registerUser()
        val checking = account(user, "Checking", "checking")
        val (id, answer) = income(user, checking, 200_000_000, extra = mapOf("grossAmountMinor" to 250_000_000))
        accepted(answer)
        assertEquals(250_000_000L, column(user, id, "gross_amount_minor", Long::class.javaObjectType))
        assertEquals("BR-TRX-023", income(user, checking, 200_000_000, extra = mapOf("grossAmountMinor" to 199_999_999)).second.ruleId)
    }

    @Test
    fun `DEC-190 an income with a gross amount keeps its itemized operating costs and sends them in the changes`() {
        val user = registerUser()
        val checking = account(user, "Checking", "checking")
        val costs = listOf(mapOf("concept" to " Fuel ", "amountMinor" to 30_000_000), mapOf("concept" to "Tolls", "amountMinor" to 20_000_000))
        val (id, answer) = income(user, checking, 200_000_000, extra = mapOf("grossAmountMinor" to 250_000_000, "operatingCosts" to costs))
        accepted(answer)
        val stored = asUser(user) { it.sql("select string_agg(concept || '=' || amount_minor, ',' order by position) from app.transaction_operating_cost where transaction_id = ?").param(id).query(String::class.java).single() }
        assertEquals("Fuel=30000000,Tolls=20000000", stored)
        val row = mapper.readTree(mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/v1/changes?since=0&limit=1000")
            .header(com.yourfinanceapp.backend.common.security.FakeTokenVerifier.HEADER, user.firebaseUid)).andReturn().response.contentAsString)
            .path("changes").first { it.path("table").asText() == "transaction" && it.path("row").path("id").asText() == id.toString() }.path("row")
        assertEquals(listOf("Fuel", "Tolls"), row.path("operating_costs").map { it.path("concept").asText() })
        // Costs that do not leave the net amount are refused.
        assertEquals("BR-TRX-023", income(user, checking, 200_000_000, extra = mapOf("grossAmountMinor" to 240_000_000, "operatingCosts" to costs)).second.ruleId)
    }

    // ---- FR-TRX-002: expense ----

    @Test
    fun `AC-TRX-002-01 record an expense`() {
        val user = registerUser()
        val wallet = account(user, "Wallet", balance = 8_000_000)
        accepted(expense(user, wallet, 2_500_000).second)
        assertEquals(5_500_000L, balance(user, wallet))
    }

    @Test
    fun `AC-TRX-002-02 exactly the whole balance`() {
        val user = registerUser()
        val wallet = account(user, "Wallet", balance = 5_500_000)
        accepted(expense(user, wallet, 5_500_000).second)
        assertEquals(0L, balance(user, wallet))
    }

    @Test
    fun `AC-TRX-002-03 one cent too much`() {
        val user = registerUser()
        val wallet = account(user, "Wallet", balance = 5_500_000)
        val (id, answer) = expense(user, wallet, 5_500_001)
        assertEquals(422, answer.status)
        assertEquals("BR-ACC-004", answer.ruleId)
        assertEquals(5_500_000L, answer.body.path("details").path("availableMinor").asLong())
        assertEquals(5_500_000L, balance(user, wallet))
        assertEquals(0L, asUser(user) { it.sql("select count(*) from app.transaction where id = ?").param(id).query(Long::class.java).single() })
    }

    @Test
    fun `AC-TRX-002-04 checked per account, not overall`() {
        val user = registerUser()
        val wallet = account(user, "Wallet", balance = 1_000_000)
        account(user, "Savings", "savings", 500_000_000)
        assertEquals("BR-ACC-004", expense(user, wallet, 2_000_000).second.ruleId)
    }

    @Test
    fun `AC-TRX-002-05 credit card within its limit`() {
        val user = registerUser()
        val card = visa(user, balance = -190_000_000)
        accepted(expense(user, card, 10_000_000, method = "credit_card").second)
        assertEquals(-200_000_000L, balance(user, card))
        val further = expense(user, card, 1, method = "credit_card").second
        assertEquals("BR-ACC-004", further.ruleId)
        assertEquals(0L, further.body.path("details").path("availableMinor").asLong())
    }

    @Test
    fun `AC-TRX-002-06 loan without lower bound`() {
        val user = registerUser()
        val loan = account(user, "Car loan", "loan", -1_000_000_000, extra = mapOf("interestRate" to "1.00", "rateType" to "mv", "termMonths" to 12))
        accepted(expense(user, loan, 50_000_000).second)
        assertEquals(-1_050_000_000L, balance(user, loan))
    }

    @Test
    fun `AC-TRX-002-07 expense category required`() {
        val user = registerUser()
        val wallet = account(user, "Wallet", balance = 1_000_000)
        val answer = expense(user, wallet, 1_000, extra = mapOf("categoryId" to category(user, "income_salary"))).second
        assertEquals("BR-CAT-008", answer.ruleId)
    }

    @Test
    fun `AC-TRX-002-08 amount bounds`() {
        val user = registerUser()
        val loan = account(user, "Car loan", "loan", extra = mapOf("interestRate" to "1.00", "rateType" to "mv", "termMonths" to 12))
        assertEquals("BR-TRX-001", expense(user, loan, 100_000_000_000).second.ruleId)
    }

    // ---- FR-TRX-003: transfer ----

    @Test
    fun `AC-TRX-003-01 transfer between same-currency accounts`() {
        val user = registerUser()
        val checking = account(user, "Checking", "checking", 100_000_000)
        val savings = account(user, "Savings", "savings")
        val (id, answer) = transfer(user, checking, savings, 30_000_000)
        accepted(answer)
        assertEquals(70_000_000L, balance(user, checking))
        assertEquals(30_000_000L, balance(user, savings))
        assertEquals(id, latest(user, checking))
        assertEquals(id, latest(user, savings))
        assertNull(column(user, id, "category_id", UUID::class.java))
    }

    @Test
    fun `AC-TRX-003-02 same account rejected`() {
        val user = registerUser()
        val checking = account(user, "Checking", "checking", 100_000_000)
        assertEquals("BR-TRX-004", transfer(user, checking, checking, 1_000).second.ruleId)
        assertEquals(100_000_000L, balance(user, checking))
    }

    @Test
    fun `AC-TRX-003-03 insufficient source balance`() {
        val user = registerUser()
        val checking = account(user, "Checking", "checking", 10_000_000)
        val savings = account(user, "Savings", "savings", 900_000_000)
        assertEquals("BR-ACC-004", transfer(user, checking, savings, 10_000_001).second.ruleId)
        assertEquals(900_000_000L, balance(user, savings))
    }

    @Test
    fun `AC-TRX-003-04 between currencies`() {
        val user = registerUser()
        val dollars = account(user, "Dollars", "savings", 50_000, currency = "USD")
        val checking = account(user, "Checking", "checking")
        val (id, answer) = transfer(user, dollars, checking, 10_000, extra = mapOf("destinationAmountMinor" to 40_000_000))
        accepted(answer)
        assertEquals(40_000L, balance(user, dollars))
        assertEquals(40_000_000L, balance(user, checking))
        assertEquals(0, BigDecimal("4000").compareTo(column(user, id, "effective_rate", BigDecimal::class.java)))
        assertEquals("USD", column(user, id, "currency", String::class.java)!!.trim())
        // Without the destination amount a cross-currency transfer is incomplete.
        assertEquals("BR-TRX-002", transfer(user, dollars, checking, 10_000).second.ruleId)
    }

    @Test
    fun `AC-TRX-003-05 paying a credit card`() {
        val user = registerUser()
        val checking = account(user, "Checking", "checking", 100_000_000)
        val card = visa(user, balance = -60_000_000)
        val (id, answer) = transfer(user, checking, card, 60_000_000)
        accepted(answer)
        assertEquals(0L, balance(user, card))
        assertEquals("transfer", column(user, id, "type", String::class.java))
        // Above its debt the card ends positive: there is no upper bound.
        accepted(transfer(user, checking, card, 1_000).second)
        assertEquals(1_000L, balance(user, card))
    }

    @Test
    fun `AC-TRX-003-06 no category`() {
        val user = registerUser()
        val checking = account(user, "Checking", "checking", 100_000_000)
        val savings = account(user, "Savings", "savings")
        val answer = transfer(user, checking, savings, 1_000, extra = mapOf("categoryId" to category(user, "food_drinks_groceries"))).second
        assertEquals("BR-TRX-024", answer.ruleId)
    }

    @Test
    fun `AC-TRX-003-08 one timestamp for both accounts`() {
        val user = registerUser()
        val checking = account(user, "Checking", "checking", 100_000_000)
        val savings = account(user, "Savings", "savings")
        val (id, answer) = transfer(user, checking, savings, 1_000)
        accepted(answer)
        val times = asUser(user) { it.sql("select count(distinct recorded_at) from app.account_entry where transaction_id = ?").param(id).query(Long::class.java).single() }
        assertEquals(1L, times)
    }

    // ---- FR-TRX-005 to FR-TRX-009: details ----

    @Test
    fun `AC-TRX-005-02 trimmed`() {
        val user = registerUser()
        val wallet = account(user, "Wallet", balance = 1_000_000)
        val (id, answer) = expense(user, wallet, 1_000, extra = mapOf("note" to "  lunch  "))
        accepted(answer)
        assertEquals("lunch", column(user, id, "note", String::class.java))
        assertEquals("BR-XCT-004", expense(user, wallet, 1_000, extra = mapOf("note" to "x".repeat(501))).second.ruleId)
    }

    @Test
    fun `AC-TRX-006-01 three tags maximum`() {
        val user = registerUser()
        val wallet = account(user, "Wallet", balance = 1_000_000)
        val tags = listOf("Trip", "Family", "Car", "Work").map { tag(user, it) }
        assertEquals("BR-TRX-006", expense(user, wallet, 1_000, extra = mapOf("tagIds" to tags)).second.ruleId)
        val (id, answer) = expense(user, wallet, 1_000, extra = mapOf("tagIds" to tags.take(3)))
        accepted(answer)
        assertEquals(3L, asUser(user) { it.sql("select count(*) from app.transaction_tag where transaction_id = ?").param(id).query(Long::class.java).single() })
    }

    @Test
    fun `AC-TRX-006-02 no duplicates`() {
        val user = registerUser()
        val wallet = account(user, "Wallet", balance = 1_000_000)
        val trip = tag(user, "Trip")
        val (id, answer) = expense(user, wallet, 1_000, extra = mapOf("tagIds" to listOf(trip, trip)))
        accepted(answer)
        assertEquals(1L, asUser(user) { it.sql("select count(*) from app.transaction_tag where transaction_id = ?").param(id).query(Long::class.java).single() })
    }

    @Test
    fun `AC-TRX-007-02 no counterparty on transfers`() {
        val user = registerUser()
        val checking = account(user, "Checking", "checking", 100_000_000)
        val savings = account(user, "Savings", "savings")
        val ana = UUID.randomUUID()
        asUser(user) { it.sql("insert into app.counterparty (id, user_id, first_name, last_name) values (?, ?, 'Ana', 'Pérez')").params(ana, user.id).update() }
        assertEquals("FR-TRX-007", transfer(user, checking, savings, 1_000, extra = mapOf("counterpartyId" to ana)).second.ruleId)
        // An expense keeps its payee.
        val (id, answer) = expense(user, checking, 1_000, extra = mapOf("counterpartyId" to ana))
        accepted(answer)
        assertEquals(ana, column(user, id, "counterparty_id", UUID::class.java))
    }

    @Test
    fun `AC-TRX-008-02 methods for expense`() {
        val user = registerUser()
        // DEC-178: a checking account pays by bank transfer whatever method is sent.
        val checking = account(user, "Checking", "checking", 100_000_000)
        accepted(expense(user, checking, 1_000, "cash").second)
        val savings = account(user, "Savings", "savings", 100_000_000)
        for (method in listOf("cash", "bank_transfer")) accepted(expense(user, savings, 1_000, method).second)
        assertEquals("BR-TRX-026", expense(user, savings, 1_000, "credit_card").second.ruleId)
        assertEquals("BR-TRX-005", expense(user, savings, 1_000, "promise_of_payment").second.ruleId)
        assertEquals("BR-TRX-005", income(user, savings, 1_000, extra = mapOf("paymentMethod" to "debit_card")).second.ruleId)
    }

    @Test
    fun `AC-TRX-008-03 fixed on credit card accounts`() {
        val user = registerUser()
        val card = visa(user)
        val (id, answer) = expense(user, card, 1_000, method = null)
        accepted(answer)
        assertEquals("credit_card", column(user, id, "payment_method", String::class.java))
        assertEquals("BR-TRX-026", expense(user, card, 1_000, method = "cash").second.ruleId)
    }

    @Test
    fun `AC-TRX-009-03 range`() {
        val user = registerUser()
        val wallet = account(user, "Wallet", balance = 1_000_000)
        assertEquals("BR-WAR-001", expense(user, wallet, 1_000, extra = mapOf("warrantyMonths" to 121)).second.ruleId)
        val (id, answer) = expense(user, wallet, 1_000, extra = mapOf("warrantyMonths" to 120, "warrantyProduct" to " Blender "))
        accepted(answer)
        assertEquals(120, column(user, id, "warranty_months", Int::class.javaObjectType))
        assertEquals("Blender", column(user, id, "warranty_product", String::class.java))
        // No warranty on an income, no product without a warranty.
        val checking = account(user, "Checking", "checking")
        assertEquals("BR-WAR-001", income(user, checking, 1_000, extra = mapOf("warrantyMonths" to 12)).second.ruleId)
        assertEquals("FR-WAR-005", expense(user, wallet, 1_000, extra = mapOf("warrantyProduct" to "Blender")).second.ruleId)
    }

    @Test
    fun `BR-CUR-002 the rate of the transaction's date is stored`() {
        TestDatabase.asOwner(
            """
            insert into app.exchange_rate (rate_date, currency, units_per_usd) values ('2020-03-09', 'COP', 4000), ('2020-03-11', 'COP', 4500)
            on conflict do nothing
            """,
        )
        val user = registerUser()
        val dollars = account(user, "Dollars", "savings", 50_000, currency = "USD")
        val wallet = account(user, "Wallet", balance = 1_000_000)
        // 2020-03-10 has no rates: the latest earlier date is used.
        val (usd, first) = expense(user, dollars, 1_000, recordedAt = Instant.parse("2020-03-10T15:00:00Z"))
        accepted(first)
        assertEquals(0, BigDecimal("4000").compareTo(column(user, usd, "local_rate", BigDecimal::class.java)))
        val (cop, second) = expense(user, wallet, 1_000)
        accepted(second)
        assertEquals(0, BigDecimal.ONE.compareTo(column(user, cop, "local_rate", BigDecimal::class.java)))
    }

    @Test
    fun `BR-XCT-007 an offline transaction earlier than the latest stored one is rejected`() {
        val user = registerUser()
        val wallet = account(user, "Wallet", balance = 10_000_000)
        val savings = account(user, "Savings", "savings", 10_000_000)
        val (latestId, stored) = expense(user, wallet, 1_000_000, recordedAt = Instant.parse("2026-03-10T15:00:00Z"))
        accepted(stored)
        // Recorded offline at 14:59 and uploaded after the 15:00 one was stored.
        val late = expense(user, wallet, 2_000_000, recordedAt = Instant.parse("2026-03-10T14:59:00Z")).second
        assertEquals(422, late.status)
        assertEquals("BR-XCT-007", late.ruleId)
        assertEquals("error.br_xct_007.before_latest", late.body.path("messageKey").asText())
        assertEquals(9_000_000L, balance(user, wallet))
        assertEquals(latestId, latest(user, wallet))
        // Every affected account is checked: a transfer into "Wallet" from an untouched account too.
        assertEquals("BR-XCT-007", transfer(user, savings, wallet, 1_000, recordedAt = Instant.parse("2026-03-10T14:00:00Z")).second.ruleId)
        assertEquals(10_000_000L, balance(user, savings))
        // The same time is accepted and goes after it, in order of arrival.
        val (sameTime, tie) = expense(user, wallet, 500_000, recordedAt = Instant.parse("2026-03-10T15:00:00Z"))
        accepted(tie)
        assertEquals(sameTime, latest(user, wallet))
    }

    @Test
    fun `AC-XCT-006-04 an expense another device uploaded first leaves no room for this one`() {
        val user = registerUser()
        val wallet = account(user, "Wallet", balance = 5_000_000)
        // Phone 2 uploads 20,000.00 while phone 1, offline, records 40,000.00 a few minutes later.
        accepted(expense(user, wallet, 2_000_000, recordedAt = Instant.parse("2026-03-10T14:00:00Z")).second)
        val phone1 = expense(user, wallet, 4_000_000, recordedAt = Instant.parse("2026-03-10T14:05:00Z")).second
        assertEquals(422, phone1.status)
        assertEquals("BR-ACC-004", phone1.ruleId, phone1.body.toString())
        assertEquals(3_000_000L, balance(user, wallet))
    }

    // ---- FR-TRX-025: full edit ----

    @Test
    fun `AC-TRX-025-01 lower the amount of the latest expense`() {
        val user = registerUser()
        val wallet = account(user, "Wallet", balance = 8_000_000)
        val (id, _) = expense(user, wallet, 3_000_000)
        accepted(command(user, "EditTransaction", expensePayload(user, id, wallet, 2_000_000)))
        assertEquals(6_000_000L, balance(user, wallet))
        assertEquals(6_000_000L, asUser(user) { it.sql("select balance_after_minor from app.account_entry where transaction_id = ?").param(id).query(Long::class.java).single() })
    }

    @Test
    fun `AC-TRX-010-01 edit keeps the timestamp`() {
        val user = registerUser()
        val wallet = account(user, "Wallet", balance = 8_000_000)
        val recordedAt = Instant.parse("2026-03-10T15:00:00Z")
        val (id, _) = expense(user, wallet, 3_000_000, recordedAt = recordedAt)
        accepted(command(user, "EditTransaction", expensePayload(user, id, wallet, 2_000_000), recordedAt = Instant.parse("2026-03-11T09:00:00Z")))
        assertTrue(asUser(user) { it.sql("select recorded_at = ?::timestamptz from app.transaction where id = ?").params(recordedAt.toString(), id).query(Boolean::class.java).single() })
    }

    @Test
    fun `AC-TRX-010-04 the day it happened is kept beside the server's order, which still decides the latest one`() {
        val user = registerUser()
        val cash = account(user, "Cash", balance = 100_000)
        val day = LocalDate.ofInstant(clock, java.time.ZoneId.of("America/Bogota"))
        val (old, _) = expense(user, cash, 10_000)
        val (dated, answer) = expense(user, cash, 20_000, extra = mapOf("occurredOn" to day.minusDays(5).toString()))
        accepted(answer)
        assertEquals(day.minusDays(5), column(user, dated, "occurred_on", LocalDate::class.java))
        assertEquals(1, asUser(user) { it.sql("select count(*) from app.transaction where id = ? and app.happened_at(occurred_on, recorded_at, recorded_zone)::date <= ?::date").params(dated, day.minusDays(4).toString()).query(Int::class.java).single() })
        // It was recorded last, so it is the one that can be changed, not the other.
        assertEquals("BR-TRX-010", command(user, "DeleteTransaction", mapOf("id" to old), recordedAt = tick()).ruleId)
        val edited = expensePayload(user, dated, cash, 20_000)
        accepted(command(user, "EditTransaction", edited + ("occurredOn" to day.minusDays(30).toString()), recordedAt = tick()))
        assertEquals(day.minusDays(30), column(user, dated, "occurred_on", LocalDate::class.java))
        // Without a day it happened when it was recorded.
        accepted(command(user, "EditTransaction", edited, recordedAt = tick()))
        assertNull(column(user, dated, "occurred_on", LocalDate::class.java))
        assertEquals(70_000L, balance(user, cash))
    }

    @Test
    fun `BR-TRX-009 with a card the latest is the last one recorded in its account, whatever its day`() {
        val user = registerUser()
        val savings = account(user, "Savings", "savings", balance = 100_000)
        val card = visa(user)
        val day = LocalDate.ofInstant(clock, java.time.ZoneId.of("America/Bogota"))
        fun remove(id: UUID) = command(user, "DeleteTransaction", mapOf("id" to id), recordedAt = tick())
        val (cash, _) = income(user, savings, 10_000)
        // Paid by debit card, it is of the account the card takes the money from.
        val (debit, paid) = expense(user, savings, 20_000, "debit_card", extra = mapOf("occurredOn" to day.minusDays(20).toString()))
        accepted(paid)
        assertEquals(debit, latest(user, savings))
        assertEquals("BR-TRX-010", remove(cash).ruleId)
        // A credit card has its own balance and its own latest one: it does not touch that of the savings.
        val (today, _) = expense(user, card, 5_000, "credit_card")
        val (before, _) = expense(user, card, 6_000, "credit_card", extra = mapOf("occurredOn" to day.minusDays(10).toString()))
        assertEquals(before, latest(user, card))
        assertEquals(debit, latest(user, savings))
        assertEquals("BR-TRX-010", remove(today).ruleId)
        assertEquals("BR-TRX-010", command(user, "EditTransaction", expensePayload(user, today, card, 1, "credit_card"), recordedAt = tick()).ruleId)
        // Only when the last one recorded goes does the one recorded before it become the latest.
        accepted(remove(before))
        accepted(remove(today))
        accepted(remove(debit))
        assertEquals(cash, latest(user, savings))
    }

    @Test
    fun `AC-TRX-010-05 a day in the future or more than 30 days ago is refused`() {
        val user = registerUser()
        val cash = account(user, "Cash", balance = 100_000)
        val day = LocalDate.ofInstant(clock, java.time.ZoneId.of("America/Bogota"))
        for (wrong in listOf(day.plusDays(1), day.minusDays(31))) assertEquals("BR-TRX-030", expense(user, cash, 100, extra = mapOf("occurredOn" to wrong.toString())).second.ruleId)
        val (id, _) = expense(user, cash, 100)
        assertEquals("BR-TRX-030", command(user, "EditTransaction", expensePayload(user, id, cash, 100) + ("occurredOn" to day.plusDays(1).toString()), recordedAt = tick()).ruleId)
        assertEquals(99_900L, balance(user, cash))
    }

    @Test
    fun `AC-TRX-025-02 not the latest`() {
        val user = registerUser()
        val wallet = account(user, "Wallet")
        val (a, _) = income(user, wallet, 1_000_000, extra = mapOf("paymentMethod" to "cash"))
        expense(user, wallet, 1_000_000)
        val answer = command(
            user, "EditTransaction",
            mapOf("id" to a, "type" to "income", "amountMinor" to 800_000, "accountId" to wallet, "categoryId" to category(user, "income_salary"), "paymentMethod" to "cash"),
        )
        assertEquals("BR-TRX-010", answer.ruleId)
        assertEquals(0L, balance(user, wallet))
    }

    @Test
    fun `AC-TRX-025-03 edit that would go negative`() {
        val user = registerUser()
        val wallet = account(user, "Wallet", balance = 2_000_000)
        val (id, _) = expense(user, wallet, 1_000_000)
        val answer = command(user, "EditTransaction", expensePayload(user, id, wallet, 2_500_000))
        assertEquals("BR-ACC-004", answer.ruleId)
        assertEquals(2_000_000L, answer.body.path("details").path("availableMinor").asLong())
        assertEquals(1_000_000L, balance(user, wallet))
    }

    @Test
    fun `AC-TRX-025-04 move an expense to another account`() {
        val user = registerUser()
        val wallet = account(user, "Wallet", balance = 5_000_000)
        val checking = account(user, "Checking", "checking", 10_000_000)
        val (id, _) = expense(user, wallet, 1_000_000)
        accepted(command(user, "EditTransaction", expensePayload(user, id, checking, 1_000_000)))
        assertEquals(5_000_000L, balance(user, wallet))
        assertEquals(9_000_000L, balance(user, checking))
        assertEquals(id, latest(user, checking))
        assertNull(latest(user, wallet))
    }

    @Test
    fun `AC-TRX-025-05 move to an account with newer transactions`() {
        val user = registerUser()
        val wallet = account(user, "Wallet", balance = 5_000_000)
        val checking = account(user, "Checking", "checking", 10_000_000)
        val (id, _) = expense(user, wallet, 1_000_000)
        income(user, checking, 500_000)
        assertEquals("BR-TRX-012", command(user, "EditTransaction", expensePayload(user, id, checking, 1_000_000)).ruleId)
        assertEquals(4_000_000L, balance(user, wallet))
        assertEquals(10_500_000L, balance(user, checking))
    }

    @Test
    fun `AC-TRX-025-06 transfer latest in one account only`() {
        val user = registerUser()
        val checking = account(user, "Checking", "checking", 10_000_000)
        val savings = account(user, "Savings", "savings")
        val (id, _) = transfer(user, checking, savings, 1_000_000)
        expense(user, checking, 500_000)
        assertEquals("BR-TRX-010", command(user, "EditTransaction", transferPayload(id, checking, savings, 2_000_000)).ruleId)
        assertEquals("BR-TRX-010", command(user, "DeleteTransaction", mapOf("id" to id)).ruleId)
        // Note and tags can still change.
        accepted(command(user, "ReclassifyTransaction", mapOf("id" to id, "note" to "to savings", "tagIds" to listOf(tag(user, "Trip")))))
        assertEquals("to savings", column(user, id, "note", String::class.java))
        assertEquals(1_000_000L, balance(user, savings))
    }

    @Test
    fun `BR-TRX-012 an expense becomes an income in one operation`() {
        val user = registerUser()
        val wallet = account(user, "Wallet", balance = 5_000_000)
        val (id, _) = expense(user, wallet, 1_000_000)
        // Changing the type needs a category of the new type.
        val same = expensePayload(user, id, wallet, 1_000_000) + ("type" to "income")
        assertEquals("BR-CAT-008", command(user, "EditTransaction", same).ruleId)
        accepted(command(user, "EditTransaction", same + ("categoryId" to category(user, "income_salary"))))
        assertEquals(6_000_000L, balance(user, wallet))
    }

    // ---- FR-TRX-026: reclassify ----

    @Test
    fun `AC-TRX-026-01 reclassify an old expense`() {
        val user = registerUser()
        val wallet = account(user, "Wallet", balance = 50_000_000)
        val (id, _) = expense(user, wallet, 20_000_000)
        expense(user, wallet, 1_000)
        val groceries = category(user, "food_drinks_groceries")
        accepted(command(user, "ReclassifyTransaction", mapOf("id" to id, "categoryId" to groceries, "note" to "market")))
        assertEquals(groceries, column(user, id, "category_id", UUID::class.java))
        assertEquals(29_999_000L, balance(user, wallet))
        // A category of the other type is not accepted.
        assertEquals("BR-CAT-008", command(user, "ReclassifyTransaction", mapOf("id" to id, "categoryId" to category(user, "income_salary"))).ruleId)
    }

    @Test
    fun `AC-TRX-026-02 amount not editable on an old transaction`() {
        val user = registerUser()
        val wallet = account(user, "Wallet", balance = 50_000_000)
        val (id, _) = expense(user, wallet, 20_000_000)
        expense(user, wallet, 1_000)
        assertEquals("BR-TRX-010", command(user, "EditTransaction", expensePayload(user, id, wallet, 10_000_000)).ruleId)
        assertEquals(20_000_000L, column(user, id, "amount_minor", Long::class.javaObjectType))
    }

    // ---- FR-TRX-027: delete ----

    @Test
    fun `AC-TRX-027-01 delete the latest expense`() {
        val user = registerUser()
        val wallet = account(user, "Wallet", balance = 10_000_000)
        val (previous, _) = expense(user, wallet, 2_000_000)
        val (id, _) = expense(user, wallet, 3_000_000)
        accepted(command(user, "DeleteTransaction", mapOf("id" to id)))
        assertEquals(8_000_000L, balance(user, wallet))
        assertEquals(previous, latest(user, wallet))
        assertEquals(true, column(user, id, "deleted", Boolean::class.javaObjectType))
        // The previous one can now be deleted in turn; a deleted one no longer exists for commands.
        accepted(command(user, "DeleteTransaction", mapOf("id" to previous)))
        assertEquals("BR-XCT-008", command(user, "DeleteTransaction", mapOf("id" to id)).ruleId)
        assertEquals(10_000_000L, balance(user, wallet))
    }

    @Test
    fun `AC-TRX-027-02 not the latest`() {
        val user = registerUser()
        val wallet = account(user, "Wallet", balance = 10_000_000)
        val (first, _) = expense(user, wallet, 2_000_000)
        expense(user, wallet, 3_000_000)
        assertEquals("BR-TRX-010", command(user, "DeleteTransaction", mapOf("id" to first)).ruleId)
        assertEquals(5_000_000L, balance(user, wallet))
    }

    @Test
    fun `AC-TRX-027-03 deletion restores the previous balance`() {
        val user = registerUser()
        val wallet = account(user, "Wallet")
        val (id, _) = income(user, wallet, 5_000_000, extra = mapOf("paymentMethod" to "cash"))
        accepted(command(user, "DeleteTransaction", mapOf("id" to id)))
        assertEquals(0L, balance(user, wallet))
        assertNull(latest(user, wallet))
    }

    @Test
    fun `AC-TRX-027-04 transfer deletion checks both accounts`() {
        val user = registerUser()
        val checking = account(user, "Checking", "checking", 10_000_000)
        val savings = account(user, "Savings", "savings")
        val (id, _) = transfer(user, checking, savings, 10_000_000)
        accepted(command(user, "DeleteTransaction", mapOf("id" to id)))
        assertEquals(10_000_000L, balance(user, checking))
        assertEquals(0L, balance(user, savings))
    }

    @Test
    fun `BR-TRX-008 deleting the incoming side of a transfer respects the bound`() {
        val user = registerUser()
        val checking = account(user, "Checking", "checking", 100_000_000)
        val cardId = visa(user, limit = 200_000_000, balance = -100_000_000)
        val (id, _) = transfer(user, checking, cardId, 100_000_000)
        // With no debt left, the limit is lowered below what the payment covered.
        accepted(
            command(
                user, "UpdateAccount",
                mapOf(
                    "id" to cardId, "name" to "Visa", "description" to "Visa", "type" to "credit_card", "currency" to "COP", "color" to "#2E7D32",
                    "initialBalanceMinor" to -100_000_000, "creditLimitMinor" to 50_000_000, "interestRate" to "24.00", "rateType" to "namv",
                ),
            ),
        )
        assertEquals("BR-ACC-004", command(user, "DeleteTransaction", mapOf("id" to id)).ruleId)
        assertEquals(0L, balance(user, cardId))
        assertEquals(0L, balance(user, checking))
    }

    // ---- FR-TRX-028, FR-TRX-029, FR-ACC-014: installments ----

    @Test
    fun `AC-TRX-028-01 installments asked only on credit cards`() {
        val user = registerUser()
        val checking = account(user, "Checking", "checking", 100_000_000)
        val savings = account(user, "Savings", "savings")
        assertEquals("BR-TRX-022", expense(user, checking, 1_000, extra = mapOf("installments" to 2)).second.ruleId)
        // BR-TRX-022: on a transfer only when its source is a credit card.
        assertEquals("BR-TRX-022", transfer(user, checking, savings, 1_000, extra = mapOf("installments" to 2)).second.ruleId)
        assertEquals(100_000_000L, balance(user, checking))
    }

    @Test
    fun `AC-TRX-028-02 range`() {
        val user = registerUser()
        val card = visa(user)
        assertEquals("BR-TRX-022", expense(user, card, 1_000_000, "credit_card", mapOf("installments" to 61)).second.ruleId)
        val (id, answer) = expense(user, card, 1_000_000, "credit_card", mapOf("installments" to 60))
        accepted(answer)
        assertEquals(60, installments(user, id).size)
    }

    @Test
    fun `AC-TRX-028-03 full amount charged at once`() {
        val user = registerUser()
        val card = visa(user, limit = 300_000_000)
        val (id, answer) = expense(user, card, 120_000_000, "credit_card", mapOf("installments" to 3))
        accepted(answer)
        assertEquals(-120_000_000L, balance(user, card))
        assertEquals(3, installments(user, id).size)
        // Above the available credit nothing is charged and no plan exists.
        val (rejected, tooMuch) = expense(user, card, 180_000_001, "credit_card", mapOf("installments" to 3))
        assertEquals("BR-ACC-004", tooMuch.ruleId)
        assertEquals(0, installments(user, rejected).size)
    }

    @Test
    fun `AC-ACC-014-01 installments that go down`() {
        val user = registerUser()
        val card = visa(user, limit = 300_000_000).also { goesDown(user, it) }
        val (id, answer) = expense(user, card, 120_000_000, "credit_card", mapOf("installments" to 3), recordedAt = Instant.parse("2026-01-15T17:00:00Z"))
        accepted(answer)
        assertEquals(
            listOf(
                Triple(LocalDate.parse("2026-02-15"), 40_000_000L, 2_400_000L),
                Triple(LocalDate.parse("2026-03-15"), 40_000_000L, 1_600_000L),
                Triple(LocalDate.parse("2026-04-15"), 40_000_000L, 800_000L),
            ),
            installments(user, id),
        )
        val plan = asUser(user) {
            it.sql("select id = ? and account_id = ? and method = 'constant_principal' and status = 'active' and monthly_rate = 0.02 from app.installment_plan where origin_transaction_id = ?")
                .params(TransactionLedger.planId(id), card, id).query(Boolean::class.java).single()
        }
        assertTrue(plan)
    }

    @Test
    fun `AC-ACC-014-03 single installment without interest`() {
        val user = registerUser()
        val card = visa(user, limit = 300_000_000)
        val (id, answer) = expense(user, card, 120_000_000, "credit_card")
        accepted(answer)
        assertEquals(0L, asUser(user) { it.sql("select count(*) from app.installment_plan where origin_transaction_id = ?").param(id).query(Long::class.java).single() })
    }

    @Test
    fun `AC-ACC-014-05 plan keeps its rate`() {
        val user = registerUser()
        val card = visa(user, limit = 300_000_000).also { goesDown(user, it) }
        val (id, _) = expense(user, card, 120_000_000, "credit_card", mapOf("installments" to 3))
        accepted(
            command(
                user, "UpdateAccount",
                mapOf(
                    "id" to card, "name" to "Visa", "description" to "Visa", "type" to "credit_card", "currency" to "COP", "color" to "#2E7D32",
                    "initialBalanceMinor" to 0, "creditLimitMinor" to 300_000_000, "interestRate" to "30.00", "rateType" to "namv",
                ),
            ),
        )
        assertEquals(listOf(2_400_000L, 1_600_000L, 800_000L), installments(user, id).map { it.third })
    }

    @Test
    fun `AC-TRX-029-01 cash advance in installments`() {
        val user = registerUser()
        val card = visa(user, limit = 200_000_000, rate = "2.00", rateType = "mv")
        val wallet = account(user, "Wallet")
        val (id, answer) = transfer(user, card, wallet, 50_000_000, extra = mapOf("installments" to 2))
        accepted(answer)
        assertEquals(-50_000_000L, balance(user, card))
        assertEquals(50_000_000L, balance(user, wallet))
        assertEquals(listOf(25_752_475L, 25_752_476L), installments(user, id).map { it.second + it.third })
        assertEquals("transfer", column(user, id, "type", String::class.java))
        assertEquals(2, column(user, id, "installments", Int::class.javaObjectType))
    }

    @Test
    fun `AC-TRX-029-02 above available credit`() {
        val user = registerUser()
        val card = visa(user, limit = 200_000_000, balance = -180_000_000)
        val wallet = account(user, "Wallet")
        val answer = transfer(user, card, wallet, 20_000_001).second
        assertEquals("BR-ACC-004", answer.ruleId)
        assertEquals(20_000_000L, answer.body.path("details").path("availableMinor").asLong())
        assertEquals(0L, balance(user, wallet))
    }

    @Test
    fun `FR-ACC-014 editing or deleting the purchase replaces or cancels its plan`() {
        val user = registerUser()
        val card = visa(user, limit = 300_000_000)
        val (id, _) = expense(user, card, 120_000_000, "credit_card", mapOf("installments" to 3))
        accepted(command(user, "EditTransaction", expensePayload(user, id, card, 60_000_000, "credit_card") + ("installments" to 2)))
        assertEquals(listOf(30_902_970L, 30_902_971L), installments(user, id).map { it.second + it.third })
        assertEquals(-60_000_000L, balance(user, card))
        accepted(command(user, "DeleteTransaction", mapOf("id" to id)))
        assertEquals("cancelled", asUser(user) { it.sql("select status from app.installment_plan where origin_transaction_id = ?").param(id).query(String::class.java).single() })
        assertEquals(0L, balance(user, card))
    }

    // ---- ADR-0002, ADR-0022 ----

    @Test
    fun `ADR-0002 a repeated transaction command changes the balance once`() {
        val user = registerUser()
        val wallet = account(user, "Wallet", balance = 1_000_000)
        val id = UUID.randomUUID()
        val commandId = UUID.randomUUID()
        repeat(2) { accepted(command(user, "RecordTransaction", expensePayload(user, id, wallet, 400_000), commandId)) }
        assertEquals(600_000L, balance(user, wallet))
        // The same transaction id under a new command is not applied twice either.
        assertEquals("BR-XCT-008", command(user, "RecordTransaction", expensePayload(user, id, wallet, 400_000)).ruleId)
        assertEquals(600_000L, balance(user, wallet))
    }

    @Test
    fun `ADR-0022 another user cannot touch a transaction or its accounts`() {
        val ana = registerUser()
        val luis = registerUser()
        val wallet = account(ana, "Wallet", balance = 1_000_000)
        val (id, _) = expense(ana, wallet, 400_000)
        assertEquals("BR-XCT-008", command(luis, "DeleteTransaction", mapOf("id" to id)).ruleId)
        assertEquals("BR-XCT-008", command(luis, "ReclassifyTransaction", mapOf("id" to id, "note" to "mine")).ruleId)
        assertEquals("BR-XCT-008", command(luis, "RecordTransaction", expensePayload(luis, UUID.randomUUID(), wallet, 1_000)).ruleId)
        assertEquals(600_000L, balance(ana, wallet))
    }
}
