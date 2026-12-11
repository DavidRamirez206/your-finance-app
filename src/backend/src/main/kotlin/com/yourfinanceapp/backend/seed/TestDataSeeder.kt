package com.yourfinanceapp.backend.seed

import com.fasterxml.jackson.databind.ObjectMapper
import com.yourfinanceapp.backend.common.commands.CommandProcessor
import com.yourfinanceapp.backend.common.commands.CommandRequest
import com.yourfinanceapp.backend.common.db.SystemDatabase
import com.yourfinanceapp.rules.debt.Debts
import com.yourfinanceapp.rules.interest.RateType
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.UUID
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.context.ApplicationContext
import org.springframework.boot.SpringApplication
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component
import kotlin.system.exitProcess

/**
 * Test data for one user, so every card and chart has something to show (profile `seed`, never in production).
 *
 * It finds the user by email and records, as that user and through the same commands the app sends, six
 * months of income, expenses, transfers, a card purchase in installments, a currency, debts with a person,
 * a bank loan with its installments, a budget, a goal and a planned payment. Every rule applies, so the
 * data is consistent. All of it lives on accounts named "Prueba · …" with the description "Datos de prueba",
 * and on the person "Luis Prueba" and the bank "Banco Prueba": `--yfa.seed.remove=true` deletes exactly that,
 * and nothing of other users or of the user's own accounts.
 */
@Component
@Profile("seed")
class TestDataSeeder(
    private val commands: CommandProcessor,
    private val system: SystemDatabase,
    private val mapper: ObjectMapper,
    private val context: ApplicationContext,
    @Value("\${yfa.seed.email:}") private val email: String,
    @Value("\${yfa.seed.remove:false}") private val remove: Boolean,
    @Value("\${yfa.seed.zone:America/Bogota}") private val zoneId: String,
) : ApplicationRunner {
    private val log = LoggerFactory.getLogger(javaClass)

    override fun run(args: ApplicationArguments) {
        val code = try {
            require(email.isNotBlank()) { "missing --yfa.seed.email" }
            val userId = system.run { db ->
                db.sql("select id from app.app_user where email_key = lower(?)").param(email.trim()).query(UUID::class.java).list().firstOrNull()
            } ?: error("no user with that email")
            val data = TestData(commands, system, mapper, ZoneId.of(zoneId))
            if (remove) { data.remove(userId); 0 } else if (data.seed(userId) == 0) 0 else 2
        } catch (e: Exception) {
            log.error("seed failed: {}", e.message)
            1
        }
        exitProcess(SpringApplication.exit(context, { code }))
    }
}

/** The test data itself: [seed] answers how many commands were rejected, [remove] how many test accounts it deleted. */
class TestData(private val commands: CommandProcessor, private val system: SystemDatabase, private val mapper: ObjectMapper, private val zone: ZoneId) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val zoneId = zone.id
    private var clock: Instant = Instant.now().minus(200, ChronoUnit.DAYS)
    private var failures = 0

    // ---------------------------------------------------------------- seeding

    private fun at(day: LocalDate, hour: Int): Instant {
        val wanted = day.atTime(hour, (clock.epochSecond % 50).toInt()).atZone(zone).toInstant()
        // Always later than the previous command: the order of recording is the order by time (BR-XCT-007).
        clock = if (wanted.isAfter(clock)) wanted else clock.plusSeconds(61)
        return clock
    }

    private fun send(userId: UUID, type: String, payload: Map<String, Any?>, time: Instant = clock.plusSeconds(61).also { clock = it }): Boolean {
        val request = CommandRequest(UUID.randomUUID(), type, time, zoneId, null, mapper.valueToTree(payload))
        val answer = commands.process(userId, request)
        if (answer.outcome != "accepted") {
            failures++
            log.warn("{} rejected: {} {}", type, answer.ruleId, answer.messageKey)
        }
        return answer.outcome == "accepted"
    }

    fun seed(userId: UUID): Int {
        val categories = system.run { db ->
            db.sql("select default_key, id from app.category where user_id = ? and default_key is not null and parent_id is not null")
                .param(userId).query { rs, _ -> rs.getString(1) to rs.getObject(2, UUID::class.java) }.list().toMap()
        }
        val local = system.run { db -> db.sql("select local_currency from app.app_user where id = ?").param(userId).query(String::class.java).single().trim() }
        fun category(vararg keys: String): UUID = keys.firstNotNullOfOrNull { k -> categories.entries.firstOrNull { it.key.contains(k) }?.value }
            ?: error("no category like ${keys.toList()}")
        val salary = category("salary")
        val groceries = category("groceries", "food")
        val restaurant = category("restaurant", "food")
        val transport = category("public_transport")
        val utilities = category("housing_energy", "housing_services")
        val rent = category("housing_rent")
        val fun_ = category("life_entertainment_hobbies", "life_entertainment_culture")
        val health = category("pharmacy", "health_care")

        val today = LocalDate.now(zone)
        val start = today.minusMonths(6).withDayOfMonth(1)
        val foreign = if (local == "USD") "EUR" else "USD"
        send(userId, "AddCurrency", mapOf("code" to foreign), at(start, 7))

        fun account(name: String, type: String, currency: String, initial: Long, extra: Map<String, Any?> = emptyMap()): UUID = UUID.randomUUID().also { id ->
            send(userId, "CreateAccount", mapOf("id" to id, "name" to "Prueba · $name", "description" to MARK, "type" to type, "currency" to currency,
                "color" to "#0094CE", "initialBalanceMinor" to initial) + extra)
        }
        val cash = account("Efectivo", "cash", local, 50_000_000)
        val bank = account("Banco", "checking", local, 200_000_000)
        val savings = account("Ahorros", "savings", local, 0)
        val dollars = account("Dólares", "savings", foreign, 30_000)
        val card = account("Visa", "credit_card", local, 0,
            mapOf("creditLimitMinor" to 500_000_000, "interestRate" to "28", "rateType" to "ea", "cashAdvanceRate" to "32"))
        val tag = UUID.randomUUID().also { send(userId, "CreateTag", mapOf("id" to it, "name" to "prueba", "color" to "#0094CE")) }
        val luis = UUID.randomUUID().also { send(userId, "CreateCounterparty", mapOf("id" to it, "firstName" to "Luis", "lastName" to "Prueba")) }
        val bankParty = UUID.randomUUID().also { send(userId, "CreateCounterparty", mapOf("id" to it, "firstName" to "Banco Prueba", "kind" to "bank")) }

        fun expense(day: LocalDate, hour: Int, account: UUID, amount: Long, category: UUID, method: String, note: String? = null, installments: Int = 1) =
            send(userId, "RecordTransaction", mapOf("id" to UUID.randomUUID(), "type" to "expense", "amountMinor" to amount, "accountId" to account, "categoryId" to category,
                "paymentMethod" to method, "note" to note, "tagIds" to listOf(tag), "installments" to installments), at(day, hour))
        fun transfer(day: LocalDate, hour: Int, from: UUID, to: UUID, amount: Long) =
            send(userId, "RecordTransaction", mapOf("id" to UUID.randomUUID(), "type" to "transfer", "amountMinor" to amount, "sourceAccountId" to from,
                "destinationAccountId" to to, "paymentMethod" to "bank_transfer"), at(day, hour))

        // A bank loan in the second month: its installments, as the server scheduled them, are confirmed as they come due.
        val loanDay = start.plusMonths(1).plusDays(4)
        val loanTx = UUID.randomUUID()
        val loanAmount = 120_000_000L
        val installments = (Debts.bankLoanPlan(loanAmount, BigDecimal("24"), RateType.NAMV, 12, loanDay) as com.yourfinanceapp.rules.RuleResult.Ok).value
        var dues: List<Pair<UUID, LocalDate>> = emptyList()

        for (m in 0 until 6) {
            val month = start.plusMonths(m.toLong())
            val salaryMinor = 450_000_000L + m * 5_000_000
            send(userId, "RecordTransaction", mapOf("id" to UUID.randomUUID(), "type" to "income", "amountMinor" to salaryMinor, "accountId" to bank, "categoryId" to salary,
                "paymentMethod" to "bank_transfer", "grossAmountMinor" to salaryMinor + 40_000_000), at(month.plusDays(1), 9))
            transfer(month.plusDays(2), 10, bank, cash, 60_000_000)
            transfer(month.plusDays(3), 11, bank, savings, 30_000_000 + m * 2_000_000L)
            expense(month.plusDays(4), 18, cash, 18_500_000 + m * 700_000L, groceries, "cash", "Mercado")
            expense(month.plusDays(6), 13, bank, 9_800_000, utilities, "bank_transfer", "Servicios")
            expense(month.plusDays(9), 20, cash, 6_200_000 + m * 300_000L, restaurant, "cash", "Almuerzo")
            expense(month.plusDays(12), 8, cash, 3_000_000, transport, "cash")
            expense(month.plusDays(15), 19, card, 12_000_000 + m * 1_000_000L, fun_, "credit_card", "Cine y salida")
            expense(month.plusDays(18), 17, bank, 4_500_000, health, "bank_transfer")
            expense(month.plusDays(21), 12, dollars, 1_500 + m * 100L, restaurant, "cash", "Café en dólares")
            expense(month.plusDays(24), 18, cash, 14_000_000, groceries, "cash", "Mercado")
            if (m == 2) expense(month.plusDays(10), 16, card, 90_000_000, fun_, "credit_card", "Televisor", installments = 6)
            if (m == 1) {
                // The person: Ana lends 200,000.00 and Luis lends her 300,000.00.
                send(userId, "CreateDebt", mapOf("id" to UUID.randomUUID().also { lent = it }, "transactionId" to UUID.randomUUID(), "kind" to "lent", "counterpartyId" to luis,
                    "accountId" to cash, "amountMinor" to 20_000_000, "dueDate" to month.plusMonths(3).toString(), "note" to "Le presté a Luis Prueba"), at(month.plusDays(2), 15))
                send(userId, "CreateDebt", mapOf("id" to loanDebt, "transactionId" to loanTx, "kind" to "borrowed", "source" to "bank_loan", "counterpartyId" to bankParty,
                    "accountId" to bank, "amountMinor" to loanAmount, "dueDate" to installments.last().dueDate.plusMonths(1).toString(), "interestRate" to "24", "rateType" to "namv",
                    "termMonths" to 12, "note" to "Banco Prueba me prestó"), at(loanDay, 10))
                dues = system.run { db ->
                    db.sql("""select o.id, o.due_date from app.occurrence o join app.planned_payment p on p.id = o.planned_payment_id
                        join app.installment_plan i on i.id = p.installment_plan_id where i.debt_id = ? order by o.due_date""")
                        .param(loanDebt).query { rs, _ -> rs.getObject(1, UUID::class.java) to rs.getObject(2, LocalDate::class.java) }.list()
                }
            }
            if (m == 2) send(userId, "CreateDebt", mapOf("id" to UUID.randomUUID(), "transactionId" to UUID.randomUUID(), "kind" to "borrowed", "counterpartyId" to luis,
                "accountId" to bank, "amountMinor" to 30_000_000, "dueDate" to today.plusMonths(2).toString(), "note" to "Luis Prueba me prestó"), at(month.plusDays(5), 14))
            if (m == 3) lent?.let { debt ->
                send(userId, "AddDebtRecord", mapOf("id" to UUID.randomUUID(), "debtId" to debt, "transactionId" to UUID.randomUUID(), "action" to "repay",
                    "accountId" to cash, "amountMinor" to 10_000_000), at(month.plusDays(7), 16))
            }
            // Bank loan installments due this month.
            dues.filter { (_, due) -> !due.isBefore(month) && due.isBefore(month.plusMonths(1)) && due.isBefore(today) }.forEach { (occurrence, due) ->
                send(userId, "ConfirmOccurrence", mapOf("occurrenceId" to occurrence, "payingAccountId" to bank,
                    "transferId" to UUID.randomUUID(), "interestId" to UUID.randomUUID()), at(due, 9))
            }
        }

        // What looks ahead: a budget for the month, a goal on the savings and the rent each month.
        send(userId, "CreateBudget", mapOf("id" to UUID.randomUUID(), "name" to "Prueba · Mercado", "description" to MARK, "period" to "monthly", "amountMinor" to 30_000_000,
            "currency" to local, "categoryIds" to listOf(groceries), "tendencyAlert" to true, "exceededAlert" to true))
        send(userId, "CreateGoal", mapOf("id" to UUID.randomUUID(), "name" to "Prueba · Viaje", "description" to MARK, "targetMinor" to 400_000_000, "currency" to local,
            "desiredDate" to today.plusMonths(8).toString(), "color" to "#0094CE", "icon" to "cat_travel_holidays", "accountIds" to listOf(savings)))
        send(userId, "CreatePlannedPayment", mapOf("id" to UUID.randomUUID(), "type" to "expense", "name" to "Prueba · Arriendo", "categoryId" to rent, "accountId" to bank,
            "amountMinor" to 80_000_000, "currency" to local, "paymentMethod" to "bank_transfer", "paymentDate" to today.plusDays(5).toString(), "reminder" to "none",
            "recurrence" to mapOf("unit" to "month", "every" to 1, "monthlyMode" to "by_day", "monthDay" to today.plusDays(5).dayOfMonth.coerceAtMost(28))))
        log.info("seed done for {} with {} rejected commands", userId, failures)
        return failures
    }

    private var lent: UUID? = null
    private val loanDebt: UUID = UUID.randomUUID()

    // ---------------------------------------------------------------- removing

    /** Deletes the test data of [userId] only: what lives on its test accounts, its test person and bank. */
    fun remove(userId: UUID): Int = system.run { db ->
        fun ids(sql: String): List<UUID> = db.sql(sql).param(userId).query(UUID::class.java).list()
        val accounts = ids("select id from app.account where user_id = ? and description = '$MARK'")
        val parties = ids("select id from app.counterparty where user_id = ? and ((first_name = 'Luis' and last_name = 'Prueba') or (first_name = 'Banco Prueba' and kind = 'bank'))")
        if (accounts.isEmpty() && parties.isEmpty()) { log.info("nothing to remove"); return@run 0 }
        val a = accounts.joinToString(",") { "'$it'" }.ifEmpty { "null" }
        val p = parties.joinToString(",") { "'$it'" }.ifEmpty { "null" }
        val u = "'$userId'"
        // Children before parents, along the foreign keys of data.sql; each delete leaves its tombstone.
        val plans = "select id from app.installment_plan where user_id = $u and (account_id in ($a) or debt_id in (select id from app.debt where user_id = $u and account_id in ($a)))"
        val payments = "select id from app.planned_payment where user_id = $u and (account_id in ($a) or installment_plan_id in ($plans))"
        val debts = "select id from app.debt where user_id = $u and account_id in ($a)"
        val txs = "select id from app.transaction where user_id = $u and (account_id in ($a) or source_account_id in ($a) or destination_account_id in ($a))"
        val statements = listOf(
            "delete from app.budget where user_id = $u and description = '$MARK'",
            "delete from app.goal where user_id = $u and description = '$MARK'",
            "delete from app.installment where user_id = $u and plan_id in ($plans)",
            "delete from app.occurrence where user_id = $u and planned_payment_id in ($payments)",
            "delete from app.planned_payment_tag where user_id = $u and planned_payment_id in ($payments)",
            "delete from app.planned_payment where user_id = $u and id in ($payments)",
            "delete from app.installment_plan where user_id = $u and id in ($plans)",
            "delete from app.debt_record where user_id = $u and (account_id in ($a) or debt_id in ($debts))",
            "delete from app.debt_due_date_change where user_id = $u and debt_id in ($debts)",
            "delete from app.debt where user_id = $u and id in ($debts)",
            "delete from app.transaction_tag where user_id = $u and transaction_id in ($txs)",
            "delete from app.account_entry where user_id = $u and account_id in ($a)",
            "delete from app.transaction where user_id = $u and id in ($txs)",
            "delete from app.account where user_id = $u and id in ($a)",
            "delete from app.counterparty where user_id = $u and id in ($p)",
            "delete from app.tag where user_id = $u and name = 'prueba'",
        )
        statements.forEach { db.sql(it).update() }
        log.info("removed the test data of {}: {} accounts", userId, accounts.size)
        accounts.size
    }

    private companion object {
        const val MARK = "Datos de prueba"
    }
}
