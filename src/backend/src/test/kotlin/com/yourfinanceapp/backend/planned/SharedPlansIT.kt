package com.yourfinanceapp.backend.planned

import com.fasterxml.jackson.databind.JsonNode
import com.yourfinanceapp.backend.common.security.FakeTokenVerifier
import com.yourfinanceapp.backend.notifications.application.RemindersJob
import com.yourfinanceapp.backend.planned.application.SharedPlanChanged
import com.yourfinanceapp.backend.planned.application.SharedPlanNotifications
import com.yourfinanceapp.backend.support.CommandAnswer
import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestDatabase
import com.yourfinanceapp.backend.support.TestUser
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post

/** Shared fixed expenses (FR-PLN-009 to FR-PLN-011, DEC-114, DEC-117, DEC-125, DEC-126, DEC-144, DEC-145). */
class SharedPlansIT : IntegrationTest() {
    @Autowired private lateinit var reminders: RemindersJob
    @Autowired private lateinit var notifications: SharedPlanNotifications

    private class House(val ana: TestUser, val luis: TestUser, val marta: TestUser, val id: UUID)

    /** 10:00 in Bogotá on [day]; each call one minute later, so the ledger order follows the calls. */
    private var minute = 0L
    private fun at(day: String): Instant = Instant.parse("${day}T15:00:00Z").plusSeconds(60 * ++minute)

    private fun call(user: TestUser, method: String, path: String, body: Any? = null): MockHttpServletResponse {
        val builder = when (method) {
            "POST" -> post(path)
            "DELETE" -> delete(path)
            else -> get(path)
        }.header(FakeTokenVerifier.HEADER, user.firebaseUid)
        if (body != null) builder.contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(body))
        return mockMvc.perform(builder).andReturn().response
    }

    /** A write through the joint account's endpoint (ADR-0027). */
    private fun joint(user: TestUser, account: UUID, type: String, payload: Map<String, Any?>, day: String, commandId: UUID = UUID.randomUUID()): CommandAnswer {
        val body = mapOf("commandId" to commandId, "type" to type, "recordedAt" to at(day).toString(), "recordedZone" to "America/Bogota", "payload" to payload)
        val response = call(user, "POST", "/v1/joint-accounts/$account/transactions", body)
        return CommandAnswer(response.status, mapper.readTree(response.contentAsString))
    }

    private fun ok(answer: CommandAnswer): CommandAnswer = answer.also { assertEquals("accepted", it.outcome, it.body.toString()) }

    private fun refused(answer: CommandAnswer): String = answer.also { assertEquals("rejected", it.outcome, it.body.toString()) }.body.path("messageKey").asText()

    private fun account(user: TestUser, name: String, balance: Long = 0, currency: String = "COP"): UUID = UUID.randomUUID().also { id ->
        ok(
            command(
                user, "CreateAccount",
                mapOf("id" to id, "name" to name, "description" to name, "type" to "checking", "currency" to currency, "color" to "#2E7D32", "initialBalanceMinor" to balance),
                recordedAt = Instant.parse("2025-12-01T12:00:00Z"),
            ),
        )
    }

    private fun join(owner: TestUser, member: TestUser, account: UUID) {
        befriend(owner, member)
        val sent = call(owner, "POST", "/v1/invitations", mapOf("kind" to "account", "thingId" to account, "userIds" to listOf(member.id)))
        val invitation = mapper.readTree(sent.contentAsString).path("ids")[0].asText()
        assertEquals(204, call(member, "POST", "/v1/invitations/$invitation/answer", mapOf("accept" to true)).status)
    }

    /** Ana's joint account "House" with [balance], where Luis joined before Marta. */
    private fun house(balance: Long = 0): House {
        val ana = registerUser()
        val luis = registerUser()
        val marta = registerUser()
        val house = account(ana, "House", balance)
        join(ana, luis, house)
        join(ana, marta, house)
        return House(ana, luis, marta, house)
    }

    private fun category(user: TestUser, key: String = "housing_rent"): UUID =
        asUser(user) { it.sql("select id from app.category where default_key = ?").param(key).query(UUID::class.java).single() }

    private val monthly = mapOf("unit" to "month", "every" to 1, "end" to "never")

    private fun plan(
        owner: TestUser,
        account: UUID,
        id: UUID = UUID.randomUUID(),
        name: String = "Rent",
        amount: Long = 150_000_000,
        split: String? = "equal",
        perPerson: Map<UUID, Long>? = null,
        paymentDate: String = "2026-04-01",
        type: String = "expense",
        currency: String = "COP",
        categoryId: UUID? = null,
    ): Map<String, Any?> = mapOf(
        "id" to id, "type" to type, "name" to name, "categoryId" to (categoryId ?: category(owner, if (type == "expense") "housing_rent" else "income_salary")),
        "accountId" to account, "amountMinor" to amount, "currency" to currency, "paymentMethod" to "bank_transfer", "paymentDate" to paymentDate,
        "reminder" to "none", "recurrence" to monthly, "split" to split, "perPerson" to perPerson,
    )

    private fun occurrence(user: TestUser, plan: UUID, due: String): UUID = asUser(user) {
        it.sql("select id from app.occurrence where planned_payment_id = ? and due_date = ?").params(plan, LocalDate.parse(due)).query(UUID::class.java).single()
    }

    private fun state(user: TestUser, occurrence: UUID): String =
        asUser(user) { it.sql("select state from app.occurrence where id = ?").param(occurrence).query(String::class.java).single() }

    private fun balance(user: TestUser, account: UUID): Long =
        asUser(user) { it.sql("select balance_minor from app.account where id = ?").param(account).query(Long::class.java).single() }

    /** Accepting a share is written through the joint account's endpoint (DEC-147). */
    private fun accept(user: TestUser, plan: UUID, source: UUID, commandId: UUID = UUID.randomUUID()): CommandAnswer {
        val account = asUser(user) { it.sql("select account_id from app.planned_payment where id = ?").param(plan).query(UUID::class.java).list() }.firstOrNull() ?: source
        return joint(user, account, "AcceptPlanShare", mapOf("planId" to plan, "sourceAccountId" to source), "2026-03-21", commandId)
    }

    /** The owner and category of [plan] as [reader] sees it. */
    private fun ownerAndCategory(reader: TestUser, plan: UUID): Pair<UUID, UUID?> = asUser(reader) {
        it.sql("select user_id, category_id from app.planned_payment where id = ?").param(plan)
            .query { rs, _ -> rs.getObject(1, UUID::class.java) to rs.getObject(2, UUID::class.java) }.single()
    }

    private fun share(user: TestUser, house: UUID, occurrence: UUID, day: String, transaction: UUID = UUID.randomUUID(), commandId: UUID = UUID.randomUUID(), sourceAmount: Long? = null) =
        joint(user, house, "ConfirmPlanShare", mapOf("occurrenceId" to occurrence, "transactionId" to transaction, "sourceAmountMinor" to sourceAmount), day, commandId)

    private fun pay(user: TestUser, house: UUID, occurrence: UUID, day: String, category: UUID? = null, transaction: UUID = UUID.randomUUID()) =
        joint(user, house, "PaySharedOccurrence", mapOf("occurrenceId" to occurrence, "transactionId" to transaction, "categoryId" to category), day)

    /** Who confirmed their share of [occurrence], and how much, as [reader] sees it (FR-PLN-011). */
    private fun paid(reader: TestUser, occurrence: UUID): Map<UUID, Long> = asUser(reader) {
        it.sql("select user_id, amount_minor from app.share_payment where occurrence_id = ?").param(occurrence)
            .query { rs, _ -> rs.getObject(1, UUID::class.java) to rs.getLong(2) }.list().toMap()
    }

    private fun rows(user: TestUser, table: String): List<JsonNode> =
        mapper.readTree(call(user, "GET", "/v1/changes?since=0&limit=1000").contentAsString).path("changes")
            .filter { it.path("table").asText() == table }.map { it.path("row") }

    private fun gone(user: TestUser, table: String): Set<String> =
        mapper.readTree(call(user, "GET", "/v1/changes?since=0&limit=1000").contentAsString).path("tombstones")
            .filter { it.path("table").asText() == table }.map { it.path("id").asText() }.toSet()

    private fun told(user: TestUser, type: String, column: String = "body"): List<String> =
        TestDatabase.queryAsOwner("select coalesce(string_agg($column, '|' order by created_at), '') from app.notification where user_id = '${user.id}' and type = '$type'")
            .split('|').filter { it.isNotEmpty() }

    /** The entries of the account's activity, as `event amount`. */
    private fun activity(account: UUID): List<String> =
        TestDatabase.queryAsOwner(
            """
            select coalesce(string_agg(m.event || ' ' || coalesce(m.amount_minor::text, '-'), '|' order by m.received_at, m.version), '')
            from app.chat_message m join app.conversation c on c.id = m.conversation_id where c.thing_id = '$account' and m.kind = 'event' and m.event in ('spent', 'withdrew')
            """,
        ).split('|').filter { it.isNotEmpty() }

    @Test
    fun `AC-PLN-009-01 each member has a planned transfer of an equal part`() {
        val h = house()
        val rent = UUID.randomUUID()
        ok(joint(h.ana, h.id, "CreatePlannedPayment", plan(h.ana, h.id, rent), "2026-03-20"))
        // Every member reads the plan and its occurrences, read only and without Ana's category.
        val seen = rows(h.luis, "planned_payment").single()
        assertEquals(listOf(rent.toString(), "equal", "joint", "same_day"), listOf("id", "split", "access", "reminder").map { seen.path(it).asText() })
        assertTrue(seen.path("category_id").isNull)
        assertTrue(rows(h.ana, "planned_payment").single().path("access").isMissingNode)
        assertTrue(rows(h.marta, "occurrence").isNotEmpty())
        val april = occurrence(h.luis, rent, "2026-04-01")
        // AC-PLN-010-01: Luis accepts his share from "Bank" and confirms it.
        val bank = account(h.luis, "Bank", 100_000_000)
        ok(accept(h.luis, rent, bank))
        val transfer = UUID.randomUUID()
        val confirmed = ok(share(h.luis, h.id, april, "2026-03-25", transfer))
        assertEquals(50_000_000, confirmed.body.path("result").path("shareMinor").asLong(), confirmed.body.toString())
        assertEquals(50_000_000, balance(h.luis, bank))
        assertEquals(50_000_000, balance(h.ana, h.id))
        val row = rows(h.ana, "transaction").single { it.path("id").asText() == transfer.toString() }
        assertEquals(listOf(h.luis.id.toString(), "transfer"), listOf("author_id", "type").map { row.path(it).asText() })
        assertEquals("error.br_pln_015.confirmed", refused(share(h.luis, h.id, april, "2026-03-25")))
        // Marta has not accepted hers yet.
        assertEquals("error.br_pln_015.not_accepted", refused(share(h.marta, h.id, april, "2026-03-25")))
        // AC-PLN-011-01: Ana pays hers; any member sees who paid and who is pending.
        val wallet = account(h.ana, "Wallet", 60_000_000)
        ok(accept(h.ana, rent, wallet))
        ok(share(h.ana, h.id, april, "2026-03-26"))
        assertEquals(mapOf(h.ana.id to 50_000_000L, h.luis.id to 50_000_000L), paid(h.marta, april))
        assertEquals(2, rows(h.marta, "share_payment").size)
        assertEquals(emptyMap(), paid(registerUser(), april))
    }

    @Test
    fun `AC-PLN-010-04 a share is confirmed online and once`() {
        val h = house()
        val rent = UUID.randomUUID()
        ok(joint(h.ana, h.id, "CreatePlannedPayment", plan(h.ana, h.id, rent), "2026-03-20"))
        val april = occurrence(h.luis, rent, "2026-04-01")
        val bank = account(h.luis, "Bank", 100_000_000)
        ok(accept(h.luis, rent, bank))
        // Without the account's endpoint, nothing is recorded.
        val offline = command(h.luis, "ConfirmPlanShare", mapOf("occurrenceId" to april, "transactionId" to UUID.randomUUID()), recordedAt = at("2026-03-25"))
        assertEquals("error.br_acc_020.online_only", refused(offline))
        // The answer is lost and the same command is sent again: one transfer.
        val commandId = UUID.randomUUID()
        val transfer = UUID.randomUUID()
        ok(share(h.luis, h.id, april, "2026-03-25", transfer, commandId))
        assertTrue(ok(share(h.luis, h.id, april, "2026-03-25", transfer, commandId)).body.path("replayed").asBoolean())
        assertEquals(50_000_000, balance(h.luis, bank))
        assertEquals(1, paid(h.ana, april).size)
        // In another currency, the amount that leaves the source account is given.
        val dollars = account(h.marta, "Dollars", 100_000, currency = "USD")
        ok(accept(h.marta, rent, dollars))
        assertTrue(refused(share(h.marta, h.id, april, "2026-03-26")).startsWith("error.br_pln_010"))
        ok(share(h.marta, h.id, april, "2026-03-26", sourceAmount = 12_500))
        assertEquals(87_500, balance(h.marta, dollars))
        assertEquals(100_000_000, balance(h.ana, h.id))
    }

    @Test
    fun `AC-PLN-010-03 the member chooses the source account and can change it`() {
        val h = house()
        val rent = UUID.randomUUID()
        ok(joint(h.ana, h.id, "CreatePlannedPayment", plan(h.ana, h.id, rent), "2026-03-20"))
        val bank = account(h.luis, "Bank", 100_000_000)
        val savings = account(h.luis, "Savings", 100_000_000)
        ok(accept(h.luis, rent, bank))
        ok(accept(h.luis, rent, savings))
        ok(share(h.luis, h.id, occurrence(h.luis, rent, "2026-04-01"), "2026-03-25"))
        assertEquals(listOf(100_000_000L, 50_000_000L), listOf(balance(h.luis, bank), balance(h.luis, savings)))
        // Only an account of the member's own, never the joint account itself; only a shared fixed expense.
        assertEquals("error.br_pln_015.source", refused(accept(h.luis, rent, h.id)))
        assertEquals("error.br_xct_008.not_found", refused(accept(h.luis, rent, account(h.marta, "Hers"))))
        assertEquals("error.br_xct_008.not_found", refused(accept(h.luis, UUID.randomUUID(), bank)))
        assertEquals(1, rows(h.luis, "plan_member").size)
        assertEquals(emptyList(), rows(h.ana, "plan_member"))
    }

    @Test
    fun `AC-PLN-009-02 amounts per person add up to the expense`() {
        val h = house()
        val wrong = mapOf(h.ana.id to 70_000_000L, h.luis.id to 50_000_000L, h.marta.id to 20_000_000L)
        assertEquals("error.br_pln_015.sum", refused(joint(h.ana, h.id, "CreatePlannedPayment", plan(h.ana, h.id, split = "per_person", perPerson = wrong), "2026-03-20")))
        val stranger = registerUser()
        assertEquals(
            "error.br_pln_015.not_member",
            refused(joint(h.ana, h.id, "CreatePlannedPayment", plan(h.ana, h.id, split = "per_person", perPerson = mapOf(stranger.id to 150_000_000L)), "2026-03-20")),
        )
        val rent = UUID.randomUUID()
        val right = mapOf(h.ana.id to 80_000_000L, h.luis.id to 50_000_000L, h.marta.id to 20_000_000L)
        ok(joint(h.ana, h.id, "CreatePlannedPayment", plan(h.ana, h.id, rent, split = "per_person", perPerson = right), "2026-03-20"))
        assertEquals(20_000_000, rows(h.marta, "planned_payment").single().path("per_person").path(h.marta.id.toString()).asLong())
        val bank = account(h.marta, "Bank", 100_000_000)
        ok(accept(h.marta, rent, bank))
        ok(share(h.marta, h.id, occurrence(h.marta, rent, "2026-04-01"), "2026-03-25"))
        assertEquals(80_000_000, balance(h.marta, bank))
        // AC-PLN-009-05: Marta leaves; her amount passes to Ana, and Marta stops seeing the plan.
        assertEquals(204, call(h.marta, "DELETE", "/v1/memberships/account/${h.id}").status)
        assertTrue(rent.toString() in gone(h.marta, "planned_payment"))
        assertEquals(emptyList(), rows(h.marta, "plan_member"))
        val wallet = account(h.ana, "Wallet", 200_000_000)
        ok(accept(h.ana, rent, wallet))
        ok(share(h.ana, h.id, occurrence(h.ana, rent, "2026-05-01"), "2026-04-02"))
        assertEquals(100_000_000, balance(h.ana, wallet))
    }

    @Test
    fun `AC-PLN-009-04 changes by the owner apply forward, and a member leaving recalculates equal parts`() {
        val h = house()
        val rent = UUID.randomUUID()
        ok(joint(h.ana, h.id, "CreatePlannedPayment", plan(h.ana, h.id, rent), "2026-03-20"))
        val bank = account(h.luis, "Bank", 300_000_000)
        ok(accept(h.luis, rent, bank))
        val april = occurrence(h.luis, rent, "2026-04-01")
        ok(share(h.luis, h.id, april, "2026-03-25"))
        ok(joint(h.ana, h.id, "UpdatePlannedPayment", plan(h.ana, h.id, rent, amount = 180_000_000), "2026-03-26"))
        assertTrue(told(h.luis, "sharing").any { "changed the fixed expense Rent" in it })
        assertTrue(told(h.marta, "sharing").any { "changed the fixed expense Rent" in it })
        assertEquals(emptyList(), told(h.ana, "sharing").filter { "fixed expense" in it })
        // Luis's April share stays; May's is 600,000.00.
        val may = occurrence(h.luis, rent, "2026-05-01")
        ok(share(h.luis, h.id, may, "2026-04-02"))
        assertEquals(mapOf(h.luis.id to 50_000_000L), paid(h.ana, april))
        assertEquals(mapOf(h.luis.id to 60_000_000L), paid(h.ana, may))
        // AC-PLN-009-05: Marta leaves; from the next occurrence, the rest share it.
        assertEquals(204, call(h.marta, "DELETE", "/v1/memberships/account/${h.id}").status)
        ok(share(h.luis, h.id, occurrence(h.luis, rent, "2026-06-01"), "2026-05-02"))
        assertEquals(mapOf(h.luis.id to 90_000_000L), paid(h.ana, occurrence(h.ana, rent, "2026-06-01")))
        // A new schedule keeps an occurrence whose share was already confirmed.
        ok(share(h.luis, h.id, occurrence(h.luis, rent, "2026-07-01"), "2026-05-03"))
        ok(joint(h.ana, h.id, "UpdatePlannedPayment", plan(h.ana, h.id, rent, amount = 180_000_000, paymentDate = "2026-07-05"), "2026-05-04"))
        val dates = asUser(h.ana) { it.sql("select due_date::text from app.occurrence where planned_payment_id = ? and due_date >= '2026-07-01' order by 1 limit 2").param(rent).query(String::class.java).list() }
        assertEquals(listOf("2026-07-01", "2026-07-05"), dates)
        assertTrue(gone(h.luis, "occurrence").isNotEmpty())
    }

    @Test
    fun `AC-PLN-009-06 the cents left go by seniority`() {
        val h = house()
        val internet = UUID.randomUUID()
        ok(joint(h.ana, h.id, "CreatePlannedPayment", plan(h.ana, h.id, internet, name = "Internet", amount = 10_000), "2026-03-20"))
        val april = occurrence(h.ana, internet, "2026-04-01")
        for (user in listOf(h.ana, h.luis, h.marta)) {
            ok(accept(user, internet, account(user, "Bank", 100_000)))
            ok(share(user, h.id, april, "2026-03-25"))
        }
        assertEquals(mapOf(h.ana.id to 3_334L, h.luis.id to 3_333L, h.marta.id to 3_333L), paid(h.luis, april))
    }

    @Test
    fun `AC-PLN-009-07 any member pays the expense from the joint account`() {
        val h = house(150_000_000)
        val rent = UUID.randomUUID()
        ok(joint(h.ana, h.id, "CreatePlannedPayment", plan(h.ana, h.id, rent), "2026-03-20"))
        val april = occurrence(h.marta, rent, "2026-04-01")
        val payment = UUID.randomUUID()
        ok(pay(h.marta, h.id, april, "2026-04-01", category(h.marta), payment))
        assertEquals(0, balance(h.ana, h.id))
        assertEquals("confirmed", state(h.ana, april))
        val row = rows(h.ana, "transaction").single { it.path("id").asText() == payment.toString() }
        assertEquals(listOf(h.marta.id.toString(), "expense", "Rent"), listOf("author_id", "type", "note").map { row.path(it).asText() })
        assertEquals(listOf("spent 150000000"), activity(h.id))
        assertTrue(told(h.luis, "joint_account_activity").isNotEmpty())
        // AC-PLN-009-10: paid once, for everyone.
        assertEquals("error.br_pln_016.paid", refused(pay(h.luis, h.id, april, "2026-04-01", category(h.luis))))
        // Deleting Marta's payment leaves the occurrence pending again.
        ok(joint(h.marta, h.id, "DeleteTransaction", mapOf("id" to payment), "2026-04-02"))
        assertEquals("pending", state(h.ana, april))
        // The owner pays with the plan's category, and the horizon is completed.
        val paidByAna = UUID.randomUUID()
        ok(pay(h.ana, h.id, april, "2026-04-03", transaction = paidByAna))
        assertEquals(category(h.ana).toString(), rows(h.ana, "transaction").single { it.path("id").asText() == paidByAna.toString() }.path("category_id").asText())
        // A plan's occurrence is not confirmed by the command of a personal planned payment.
        assertEquals("error.br_pln_016.shared", refused(joint(h.ana, h.id, "ConfirmOccurrence", mapOf("occurrenceId" to occurrence(h.ana, rent, "2026-05-01"), "transactionId" to UUID.randomUUID()), "2026-04-04")))
        assertEquals("error.br_xct_008.not_found", refused(pay(h.luis, h.id, UUID.randomUUID(), "2026-04-04", category(h.luis))))
    }

    @Test
    fun `AC-PLN-009-09 another member pays with a category of their own, remembered for them`() {
        val h = house(450_000_000)
        val rent = UUID.randomUUID()
        ok(joint(h.ana, h.id, "CreatePlannedPayment", plan(h.ana, h.id, rent), "2026-03-20"))
        assertEquals("error.br_pln_016.category", refused(pay(h.luis, h.id, occurrence(h.luis, rent, "2026-04-01"), "2026-04-01")))
        val home = category(h.luis, "housing_maintenance")
        ok(pay(h.luis, h.id, occurrence(h.luis, rent, "2026-04-01"), "2026-04-01", home))
        val may = UUID.randomUUID()
        ok(pay(h.luis, h.id, occurrence(h.luis, rent, "2026-05-01"), "2026-05-01", transaction = may))
        assertEquals(home.toString(), rows(h.luis, "transaction").single { it.path("id").asText() == may.toString() }.path("category_id").asText())
    }

    @Test
    fun `AC-PLN-009-10 the payment's reminder reaches every member, and one payment closes it`() {
        val h = house(300_000_000)
        val rent = UUID.randomUUID()
        ok(joint(h.ana, h.id, "CreatePlannedPayment", plan(h.ana, h.id, rent), "2026-03-20"))
        ok(accept(h.luis, rent, account(h.luis, "Bank", 100_000_000)))
        // Marta pays April before the reminders of the day go out: nobody is reminded of the payment.
        ok(pay(h.marta, h.id, occurrence(h.marta, rent, "2026-04-01"), "2026-04-01", category(h.marta)))
        reminders.run(Instant.parse("2026-04-01T20:00:00Z"))
        val members = listOf(h.ana, h.luis, h.marta)
        assertEquals(listOf(0, 0, 0), members.map { user -> told(user, "planned_payments", "title").count { it.startsWith("Rent") } })
        // AC-PLN-010-02: each share reminds only its own member, while it is not confirmed.
        assertEquals(listOf(1, 1, 1), members.map { user -> told(user, "planned_payments", "title").count { it.startsWith("Your share") } })
        // May: every member gets the payment's reminder once.
        reminders.run(Instant.parse("2026-05-01T20:00:00Z"))
        reminders.run(Instant.parse("2026-05-01T21:00:00Z"))
        assertEquals(listOf(1, 1, 1), members.map { user -> told(user, "planned_payments", "title").count { it.startsWith("Rent") } })
        // AC-PLN-006-10: nobody is asked the day after about a shared fixed expense.
        val asked = members.map { user -> told(user, "planned_payments", "title").size }
        reminders.run(Instant.parse("2026-05-02T20:00:00Z"))
        assertEquals(asked, members.map { user -> told(user, "planned_payments", "title").size })
        ok(share(h.luis, h.id, occurrence(h.luis, rent, "2026-06-01"), "2026-05-02"))
        reminders.run(Instant.parse("2026-06-01T20:00:00Z"))
        assertEquals(listOf(3, 2, 3), members.map { user -> told(user, "planned_payments", "title").count { it.startsWith("Your share") } })
    }

    @Test
    fun `AC-PLN-009-08 only the owner creates, changes and deletes it`() {
        val h = house()
        val rent = UUID.randomUUID()
        assertEquals("error.br_pln_017.owner_only", refused(joint(h.luis, h.id, "CreatePlannedPayment", plan(h.luis, h.id), "2026-03-20")))
        ok(joint(h.ana, h.id, "CreatePlannedPayment", plan(h.ana, h.id, rent), "2026-03-20"))
        assertEquals("error.br_pln_017.owner_only", refused(joint(h.luis, h.id, "UpdatePlannedPayment", plan(h.luis, h.id, rent, amount = 1), "2026-03-21")))
        assertEquals("error.br_pln_017.owner_only", refused(joint(h.luis, h.id, "DeletePlannedPayment", mapOf("id" to rent), "2026-03-21")))
        assertEquals("error.br_pln_017.owner_only", refused(command(h.luis, "SkipOccurrence", mapOf("occurrenceId" to occurrence(h.luis, rent, "2026-04-01")), recordedAt = at("2026-03-21"))))
        // Written online only, as an expense in the account's currency, with a known split.
        assertEquals("error.br_acc_020.online_only", refused(command(h.ana, "UpdatePlannedPayment", plan(h.ana, h.id, rent, amount = 1), recordedAt = at("2026-03-21"))))
        assertEquals("error.br_pln_015.split", refused(joint(h.ana, h.id, "UpdatePlannedPayment", plan(h.ana, h.id, rent, split = "thirds"), "2026-03-21")))
        assertEquals("error.br_pln_015.expense", refused(joint(h.ana, h.id, "UpdatePlannedPayment", plan(h.ana, h.id, rent, type = "income"), "2026-03-21")))
        account(h.ana, "Dollars", currency = "USD")
        assertEquals("error.br_pln_015.currency", refused(joint(h.ana, h.id, "UpdatePlannedPayment", plan(h.ana, h.id, rent, currency = "USD"), "2026-03-21")))
        // It stays shared, on its account; a personal planned payment does not become one.
        assertEquals("error.br_pln_017.shared", refused(joint(h.ana, h.id, "UpdatePlannedPayment", plan(h.ana, h.id, rent, split = null), "2026-03-21")))
        val other = account(h.ana, "Other")
        assertEquals("error.br_pln_017.account", refused(joint(h.ana, h.id, "UpdatePlannedPayment", plan(h.ana, other, rent), "2026-03-21")))
        val personal = UUID.randomUUID()
        ok(command(h.ana, "CreatePlannedPayment", plan(h.ana, other, personal, split = null), recordedAt = at("2026-03-21")))
        assertEquals("error.br_pln_017.shared", refused(command(h.ana, "UpdatePlannedPayment", plan(h.ana, other, personal), recordedAt = at("2026-03-21"))))
        // Only on a joint account.
        assertEquals("error.br_pln_015.not_joint", refused(command(h.ana, "CreatePlannedPayment", plan(h.ana, other), recordedAt = at("2026-03-21"))))
        // Deleted: gone for every member, who are told.
        ok(joint(h.ana, h.id, "DeletePlannedPayment", mapOf("id" to rent), "2026-03-22"))
        assertTrue(rent.toString() in gone(h.luis, "planned_payment"))
        assertTrue(told(h.marta, "sharing").any { "Rent" in it })
        // Someone who no longer sees the owner is told nothing (ADR-0029).
        val before = told(h.luis, "sharing").size
        notifications.on(SharedPlanChanged(rent, "Rent", registerUser().id, setOf(h.luis.id)))
        assertEquals(before, told(h.luis, "sharing").size)
    }

    @Test
    fun `BR-PLN-015 an account nobody shares any more leaves its owner the whole amount`() {
        val h = house(150_000_000)
        val rent = UUID.randomUUID()
        // Amounts per person are required with that split.
        assertEquals("error.br_pln_015.sum", refused(joint(h.ana, h.id, "CreatePlannedPayment", plan(h.ana, h.id, rent, split = "per_person"), "2026-03-20")))
        ok(joint(h.ana, h.id, "CreatePlannedPayment", plan(h.ana, h.id, rent), "2026-03-20"))
        assertEquals(204, call(h.luis, "DELETE", "/v1/memberships/account/${h.id}").status)
        assertEquals(204, call(h.marta, "DELETE", "/v1/memberships/account/${h.id}").status)
        // Nobody else to tell.
        val before = told(h.luis, "sharing").size
        ok(command(h.ana, "UpdatePlannedPayment", plan(h.ana, h.id, rent, amount = 120_000_000), recordedAt = at("2026-03-21")))
        assertEquals(before, told(h.luis, "sharing").size)
        val wallet = account(h.ana, "Wallet", 200_000_000)
        ok(accept(h.ana, rent, wallet))
        ok(command(h.ana, "ConfirmPlanShare", mapOf("occurrenceId" to occurrence(h.ana, rent, "2026-04-01"), "transactionId" to UUID.randomUUID()), recordedAt = at("2026-03-22")))
        assertEquals(80_000_000, balance(h.ana, wallet))
        ok(command(h.ana, "PaySharedOccurrence", mapOf("occurrenceId" to occurrence(h.ana, rent, "2026-04-01"), "transactionId" to UUID.randomUUID()), recordedAt = at("2026-04-01")))
        assertEquals(150_000_000, balance(h.ana, h.id))
    }

    @Test
    fun `BR-PLN-016 a personal planned payment has no shares and no shared payment`() {
        val ana = registerUser()
        val wallet = account(ana, "Wallet", 100_000_000)
        val own = UUID.randomUUID()
        ok(command(ana, "CreatePlannedPayment", plan(ana, wallet, own, split = null), recordedAt = at("2026-03-20")))
        val april = occurrence(ana, own, "2026-04-01")
        assertEquals("error.br_xct_008.not_found", refused(accept(ana, own, account(ana, "Bank"))))
        assertEquals("error.br_xct_008.not_found", refused(command(ana, "ConfirmPlanShare", mapOf("occurrenceId" to april, "transactionId" to UUID.randomUUID()), recordedAt = at("2026-03-21"))))
        assertEquals("error.br_xct_008.not_found", refused(command(ana, "PaySharedOccurrence", mapOf("occurrenceId" to april, "transactionId" to UUID.randomUUID()), recordedAt = at("2026-03-21"))))
    }

    @Test
    fun `BR-PLN-015 a member without a share, or a skipped occurrence, confirms nothing`() {
        val h = house()
        val rent = UUID.randomUUID()
        val amounts = mapOf(h.ana.id to 150_000_000L)
        ok(joint(h.ana, h.id, "CreatePlannedPayment", plan(h.ana, h.id, rent, split = "per_person", perPerson = amounts), "2026-03-20"))
        val bank = account(h.luis, "Bank", 100_000_000)
        ok(accept(h.luis, rent, bank))
        assertEquals("error.br_pln_015.no_share", refused(share(h.luis, h.id, occurrence(h.luis, rent, "2026-04-01"), "2026-03-25")))
        val wallet = account(h.ana, "Wallet", 300_000_000)
        ok(accept(h.ana, rent, wallet))
        val april = mapOf("occurrenceId" to occurrence(h.ana, rent, "2026-04-01"))
        // BR-PLN-012: never from the queue of a device.
        assertEquals("error.br_acc_020.online_only", refused(command(h.ana, "SkipOccurrence", april, recordedAt = at("2026-03-25"))))
        ok(joint(h.ana, h.id, "SkipOccurrence", april, "2026-03-25"))
        assertEquals("error.br_pln_015.skipped", refused(share(h.ana, h.id, occurrence(h.ana, rent, "2026-04-01"), "2026-03-25")))
        // A confirmed share that is deleted is no longer paid.
        val transfer = UUID.randomUUID()
        ok(share(h.ana, h.id, occurrence(h.ana, rent, "2026-05-01"), "2026-03-26", transfer))
        ok(joint(h.ana, h.id, "DeleteTransaction", mapOf("id" to transfer), "2026-03-27"))
        assertEquals(emptyMap(), paid(h.ana, occurrence(h.ana, rent, "2026-05-01")))
        assertTrue(gone(h.luis, "share_payment").contains(transfer.toString()))
        assertEquals("error.br_xct_008.not_found", refused(share(h.ana, h.id, UUID.randomUUID(), "2026-03-27")))
    }

    @Test
    fun `AC-PLN-009-11 in the account's currency, and every member is told when it is created and deleted`() {
        val h = house()
        account(h.ana, "Dollars", currency = "USD")
        assertEquals("error.br_pln_015.currency", refused(joint(h.ana, h.id, "CreatePlannedPayment", plan(h.ana, h.id, currency = "USD"), "2026-03-20")))
        val rent = UUID.randomUUID()
        ok(joint(h.ana, h.id, "CreatePlannedPayment", plan(h.ana, h.id, rent), "2026-03-20"))
        assertEquals(1, told(h.luis, "sharing").count { "fixed expense Rent" in it })
        assertEquals(1, told(h.marta, "sharing").count { "fixed expense Rent" in it })
        ok(joint(h.ana, h.id, "DeletePlannedPayment", mapOf("id" to rent), "2026-03-21"))
        assertEquals(2, told(h.luis, "sharing").count { "fixed expense Rent" in it })
    }

    @Test
    fun `AC-PLN-010-05 accepting a share and changing its source account are online writes, saved once`() {
        val h = house()
        val rent = UUID.randomUUID()
        ok(joint(h.ana, h.id, "CreatePlannedPayment", plan(h.ana, h.id, rent), "2026-03-20"))
        val bank = account(h.luis, "Bank")
        val savings = account(h.luis, "Savings")
        // Without a connection (the queued path) nothing is saved.
        val queued = command(h.luis, "AcceptPlanShare", mapOf("planId" to rent, "sourceAccountId" to bank), recordedAt = at("2026-03-21"))
        assertEquals("error.br_acc_020.online_only", refused(queued))
        assertEquals(emptyList(), rows(h.luis, "plan_member"))
        // Sent twice with the same key, it is saved once.
        val key = UUID.randomUUID()
        ok(accept(h.luis, rent, bank, key))
        assertTrue(ok(accept(h.luis, rent, bank, key)).body.path("replayed").asBoolean())
        // Changing the source account: refused without a connection, saved with one.
        assertEquals("error.br_acc_020.online_only", refused(command(h.luis, "AcceptPlanShare", mapOf("planId" to rent, "sourceAccountId" to savings), recordedAt = at("2026-03-22"))))
        assertEquals(bank.toString(), rows(h.luis, "plan_member").single().path("source_account_id").asText())
        ok(accept(h.luis, rent, savings))
        assertEquals(savings.toString(), rows(h.luis, "plan_member").single().path("source_account_id").asText())
        // Only through the endpoint of the expense's own joint account.
        assertTrue(refused(joint(h.luis, bank, "AcceptPlanShare", mapOf("planId" to rent, "sourceAccountId" to savings), "2026-03-23")).isNotEmpty())
        assertEquals(savings.toString(), rows(h.luis, "plan_member").single().path("source_account_id").asText())
    }

    @Test
    fun `AC-PLN-009-12 the owner leaves and the expense passes to the new owner with his default category`() {
        val h = house()
        val rent = UUID.randomUUID()
        ok(joint(h.ana, h.id, "CreatePlannedPayment", plan(h.ana, h.id, rent), "2026-03-20"))
        val april = occurrence(h.ana, rent, "2026-04-01")
        // AC-ACC-021-08: a shared fixed expense does not stop the owner leaving.
        assertEquals(204, call(h.ana, "DELETE", "/v1/memberships/account/${h.id}").status)
        assertEquals(h.luis.id to category(h.luis), ownerAndCategory(h.luis, rent))
        assertEquals("pending", state(h.luis, april))
        assertTrue(rows(h.luis, "planned_payment").single().path("access").isMissingNode)
        assertEquals(h.luis.id.toString(), rows(h.marta, "planned_payment").single().path("user_id").asText())
        assertTrue(rent.toString() in gone(h.ana, "planned_payment"))
        assertTrue(told(h.luis, "sharing").any { it == "The fixed expense Rent is now yours" })
        assertTrue(told(h.marta, "sharing").any { "The fixed expense Rent is now" in it && "yours" !in it })
        // The new owner changes it, and his shares go on.
        ok(joint(h.luis, h.id, "UpdatePlannedPayment", plan(h.luis, h.id, rent, amount = 120_000_000), "2026-03-22"))
        ok(accept(h.marta, rent, account(h.marta, "Bank", 100_000_000)))
        ok(share(h.marta, h.id, april, "2026-03-25"))
        assertEquals(mapOf(h.marta.id to 60_000_000L), paid(h.luis, april))
    }

    @Test
    fun `AC-PLN-009-12 the category the new owner last paid it with comes first`() {
        val h = house(balance = 300_000_000)
        val rent = UUID.randomUUID()
        ok(joint(h.ana, h.id, "CreatePlannedPayment", plan(h.ana, h.id, rent), "2026-03-20"))
        val home = category(h.luis, "shopping")
        ok(pay(h.luis, h.id, occurrence(h.luis, rent, "2026-04-01"), "2026-04-01", home))
        assertEquals(204, call(h.ana, "DELETE", "/v1/memberships/account/${h.id}").status)
        assertEquals(h.luis.id to home, ownerAndCategory(h.luis, rent))
    }

    @Test
    fun `AC-PLN-009-13 a category of the former owner's own leaves the new owner to choose one`() {
        val h = house(balance = 300_000_000)
        val flat = UUID.randomUUID()
        assertEquals("accepted", command(h.ana, "CreateCategory", mapOf("id" to flat, "parentId" to category(h.ana, "housing"), "name" to "Flat", "icon" to "cat_home_house")).outcome)
        val rent = UUID.randomUUID()
        ok(joint(h.ana, h.id, "CreatePlannedPayment", plan(h.ana, h.id, rent, categoryId = flat), "2026-03-20"))
        // A personal planned payment of hers on the account still stops her (BR-ACC-026).
        val gym = UUID.randomUUID()
        ok(joint(h.ana, h.id, "CreatePlannedPayment", plan(h.ana, h.id, gym, name = "Gym", split = null), "2026-03-20"))
        assertTrue(call(h.ana, "DELETE", "/v1/memberships/account/${h.id}").contentAsString.contains("br_acc_026"))
        ok(joint(h.ana, h.id, "DeletePlannedPayment", mapOf("id" to gym), "2026-03-21"))
        assertEquals(204, call(h.ana, "DELETE", "/v1/memberships/account/${h.id}").status)
        assertEquals(h.luis.id to null, ownerAndCategory(h.luis, rent))
        assertTrue(told(h.luis, "sharing").any { it == "The fixed expense Rent is now yours. Choose its category" })
        // Recording April's payment asks him for one.
        val april = occurrence(h.luis, rent, "2026-04-01")
        assertEquals("error.br_pln_016.category", refused(pay(h.luis, h.id, april, "2026-04-01")))
        ok(pay(h.luis, h.id, april, "2026-04-01", category(h.luis, "housing_rent")))
        // He chooses its category.
        ok(joint(h.luis, h.id, "UpdatePlannedPayment", plan(h.luis, h.id, rent), "2026-04-02"))
        assertEquals(h.luis.id to category(h.luis), ownerAndCategory(h.luis, rent))
    }

    @Test
    fun `AC-PLN-009-12 deleting her data passes the expense on too`() {
        val h = house()
        val rent = UUID.randomUUID()
        ok(joint(h.ana, h.id, "CreatePlannedPayment", plan(h.ana, h.id, rent), "2026-03-20"))
        val deleted = mockMvc.perform(
            post("/v1/account-deletion").header(FakeTokenVerifier.HEADER, h.ana.firebaseUid)
                .header(FakeTokenVerifier.SIGNED_IN_AT_HEADER, Instant.now().minusSeconds(60).toString())
                .contentType(MediaType.APPLICATION_JSON).content("""{"scope":"data"}"""),
        ).andReturn().response
        assertEquals(204, deleted.status)
        assertEquals(h.luis.id, ownerAndCategory(h.luis, rent).first)
        assertTrue(told(h.marta, "sharing").any { "The fixed expense Rent is now" in it })
    }
}
