package com.yourfinanceapp.backend.budgets.application

import com.fasterxml.jackson.databind.ObjectMapper
import com.yourfinanceapp.backend.common.commands.CommandContext
import com.yourfinanceapp.backend.common.commands.CommandHandler
import com.yourfinanceapp.backend.common.commands.CommandObserver
import com.yourfinanceapp.backend.common.commands.CommandRejected
import com.yourfinanceapp.backend.common.commands.CurrentCommand
import com.yourfinanceapp.backend.common.commands.orReject
import com.yourfinanceapp.backend.common.commands.payloadOf
import com.yourfinanceapp.backend.currencies.application.StoredRates
import com.yourfinanceapp.backend.notifications.application.Notifier
import com.yourfinanceapp.backend.notifications.application.Target
import com.yourfinanceapp.rules.budget.BudgetAlertState
import com.yourfinanceapp.rules.budget.BudgetPeriod
import com.yourfinanceapp.rules.budget.BudgetScope
import com.yourfinanceapp.rules.budget.BudgetTransaction
import com.yourfinanceapp.rules.budget.Budgets
import com.yourfinanceapp.rules.group.SharedExpenses
import com.yourfinanceapp.rules.ledger.OriginalAmount
import com.yourfinanceapp.rules.ledger.TransactionOrigin
import com.yourfinanceapp.rules.ledger.TransactionType
import com.yourfinanceapp.rules.notification.AlertedBy
import com.yourfinanceapp.rules.notification.NotificationKeys
import com.yourfinanceapp.rules.notification.NotificationTexts
import com.yourfinanceapp.rules.notification.NotificationType
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component

/** A budget as the user left it, with its scope (BR-BUD-003): an empty dimension does not restrict. */
data class BudgetPayload(
    val id: UUID,
    val name: String = "",
    val description: String? = null,
    val period: String? = null,
    val startDate: LocalDate? = null,
    val endDate: LocalDate? = null,
    val amountMinor: Long = 0,
    val currency: String? = null,
    val categoryIds: List<UUID> = emptyList(),
    val accountIds: List<UUID> = emptyList(),
    val tagIds: List<UUID> = emptyList(),
    val tendencyAlert: Boolean = false,
    val exceededAlert: Boolean = false,
)

data class BudgetIdPayload(val id: UUID)

/**
 * FR-BUD-006, FR-BUD-007, BR-BUD-008: the alerts of the user's budgets. Spending is the user's own
 * expenses of the current period that match the scope (BR-BUD-003, BR-BUD-004, BR-ACC-023: in a joint
 * account only what the user recorded), in the budget's currency at the rate of each expense's date
 * (BR-BUD-005). Each alert notifies once per crossing; saving a budget only records where it stands, so an
 * alert turned on while its condition already holds does not notify (BR-NOT-006).
 */
@Component
class BudgetWatcher(private val rates: StoredRates, private val notifier: Notifier) : CommandObserver {
    override val types = AlertedBy.BUDGETS

    override fun after(context: CommandContext) = evaluate(context.db, context.userId, context.receivedAt, notify = true)

    private data class Budget(
        val id: UUID, val name: String, val period: BudgetPeriod, val start: LocalDate?, val end: LocalDate?, val amount: Long, val currency: String,
        val tendency: Boolean, val exceeded: Boolean,
    )

    private data class Expense(
        val id: String, val type: String, val origin: String, val amount: Long, val currency: String, val happenedAt: Instant, val category: String?,
        val parent: String?, val account: String?, val excluded: Boolean, val original: OriginalAmount?,
        /** BR-GRP-006: what others owe of it, which the user did not spend. */
        val othersPart: Long,
    )

    fun evaluate(db: JdbcClient, userId: UUID, now: Instant, notify: Boolean, only: UUID? = null) {
        val budgets = db.sql(
            "select id, name, period, start_date, end_date, amount_minor, currency, tendency_alert, exceeded_alert from app.budget where user_id = app.current_user_id() order by id",
        ).query { rs, _ ->
            Budget(
                rs.getObject(1, UUID::class.java), rs.getString(2), BudgetPeriod.fromCode(rs.getString(3)), rs.getObject(4, LocalDate::class.java),
                rs.getObject(5, LocalDate::class.java), rs.getLong(6), rs.getString(7).trim(), rs.getBoolean(8), rs.getBoolean(9),
            )
        }.list().filter { only == null || it.id == only }
        if (budgets.isEmpty()) return
        val (monthStartDay, zone) = db.sql("select month_start_day, time_zone from app.app_user where id = app.current_user_id()")
            .query { rs, _ -> rs.getInt(1) to runCatching { ZoneId.of(rs.getString(2)) }.getOrDefault(ZoneOffset.UTC) }.single()
        val today = now.atZone(zone).toLocalDate()
        // BR-ACC-023: only what the user recorded; the oldest period any budget can be in starts within a year.
        val expenses = db.sql(
            """
            select t.id::text, t.type, t.origin, t.amount_minor, t.currency, app.happened_at(t.occurred_on, t.recorded_at, t.recorded_zone), t.category_id::text, c.parent_id::text, t.account_id::text,
                   coalesce(a.excluded_from_statistics, false), t.original_amount_minor, t.original_currency,
                   -- BR-TRX-031: what came back was not spent.
                   t.refunded_minor + coalesce((select sum(d.shared_minor) from app.debt d where d.shared_transaction_id = t.id), 0)
            from app.transaction t
            left join app.category c on c.id = t.category_id
            left join app.account a on a.id = t.account_id and a.user_id = app.current_user_id()
            where t.user_id = app.current_user_id() and not t.deleted and t.type = 'expense'
            union all
            -- BR-GRP-006: the parts of the expenses others paid are the user's own.
            select d.id::text, 'expense', 'manual', d.shared_minor, d.currency, d.shared_at, d.shared_category_id::text, c.parent_id::text, d.account_id::text,
                   coalesce(a.excluded_from_statistics, false), null, null, 0
            from app.debt d
            left join app.category c on c.id = d.shared_category_id
            left join app.account a on a.id = d.account_id and a.user_id = app.current_user_id()
            where d.user_id = app.current_user_id() and d.kind = 'borrowed' and d.shared_minor > 0
            """,
        ).query { rs, _ ->
            Expense(
                rs.getString(1), rs.getString(2), rs.getString(3), rs.getLong(4), rs.getString(5).trim(), rs.getTimestamp(6).toInstant(), rs.getString(7),
                rs.getString(8), rs.getString(9), rs.getBoolean(10), OriginalAmount.of(rs.getObject(11) as Long?, rs.getString(12)), rs.getLong(13),
            )
        }.list()
        val tags = db.sql("select transaction_id::text, tag_id::text from app.transaction_tag where user_id = app.current_user_id()")
            .query { rs, _ -> rs.getString(1) to rs.getString(2) }.list().groupBy({ it.first }, { it.second })
        for (budget in budgets) {
            fun ids(table: String, column: String) =
                db.sql("select $column::text from app.$table where budget_id = ?").param(budget.id).query(String::class.java).set()
            val scope = BudgetScope(ids("budget_category", "category_id"), ids("budget_account", "account_id"), ids("budget_tag", "tag_id"))
            val period = Budgets.currentPeriod(budget.period, today, monthStartDay, budget.start, budget.end)
            val counted = expenses.mapNotNull { expense ->
                val date = expense.happenedAt.atZone(zone).toLocalDate()
                // An expense without a known rate to the budget's currency does not count yet.
                val rate = OriginalAmount.exactRate(expense.amount, expense.original, budget.currency)
                    ?: rates.rate(db, expense.currency, budget.currency, date) ?: return@mapNotNull null
                BudgetTransaction(
                    TransactionType.fromCode(expense.type), TransactionOrigin.fromCode(expense.origin), deleted = false,
                    accountExcludedFromStatistics = expense.excluded, date = date, amountMinor = SharedExpenses.ownPart(expense.amount, expense.othersPart), rateToBudgetCurrency = rate,
                    categoryId = expense.category, parentCategoryId = expense.parent, accountId = expense.account, tagIds = tags[expense.id].orEmpty().toSet(),
                )
            }
            val spent = Budgets.spentMinor(scope, period, counted)
            val state = db.sql("select tendency_fired, exceeded_fired from app.budget_period_state where budget_id = ? and period_start = ?")
                .params(budget.id, period.start).query { rs, _ -> BudgetAlertState(rs.getBoolean(1), rs.getBoolean(2)) }.list().firstOrNull() ?: BudgetAlertState()
            val outcome = Budgets.evaluateAlerts(budget.amount, spent, period, today, budget.tendency, budget.exceeded, state)
            db.sql(
                """
                insert into app.budget_period_state (user_id, budget_id, period_start, tendency_fired, exceeded_fired) values (?, ?, ?, ?, ?)
                on conflict (budget_id, period_start) do update set tendency_fired = excluded.tendency_fired, exceeded_fired = excluded.exceeded_fired
                """,
            ).params(userId, budget.id, period.start, outcome.state.tendencyFired, outcome.state.exceededFired).update()
            if (notify && outcome.notifyExceeded) tell(db, userId, budget, exceeded = true)
            if (notify && outcome.notifyTendency) tell(db, userId, budget, exceeded = false)
        }
    }

    private fun tell(db: JdbcClient, userId: UUID, budget: Budget, exceeded: Boolean) {
        val key = CurrentCommand.id?.let { NotificationKeys.budget(exceeded, budget.id.toString(), it.toString()) }
        notifier.notify(db, userId, NotificationType.BUDGETS, Target("budget", budget.id), key) { NotificationTexts.budgetAlert(it, budget.name, exceeded) }
    }
}

/** What saving a budget shares: every check of its data and of its scope. */
@Component
class BudgetSupport(private val mapper: ObjectMapper, private val watcher: BudgetWatcher) {
    fun <T> payload(context: CommandContext, type: Class<T>): T = mapper.payloadOf(context, type)

    /** BR-BUD-001 to BR-BUD-003: writes the budget's row and its scope; [exists] when it is an edit. */
    fun save(context: CommandContext, payload: BudgetPayload, exists: Boolean) {
        val db = context.db
        val period = BudgetPeriod.entries.firstOrNull { it.code == payload.period } ?: throw CommandRejected("BR-BUD-002", "period")
        Budgets.checkDefinition(payload.name, payload.amountMinor, period, payload.startDate, payload.endDate, payload.description).orReject()
        val currency = payload.currency?.trim()?.uppercase()
        val owned = db.sql("select code from app.user_currency where user_id = app.current_user_id()").query(String::class.java).set()
        if (currency == null || currency !in owned) throw CommandRejected("BR-BUD-001", "currency")
        val scope = listOf(
            Triple("category", "budget_category", payload.categoryIds.distinct()),
            Triple("account", "budget_account", payload.accountIds.distinct()),
            Triple("tag", "budget_tag", payload.tagIds.distinct()),
        )
        for ((table, _, ids) in scope) {
            for (id in ids) {
                // BR-BUD-003: the user's own categories and tags, and accounts they use.
                val found = db.sql("select count(*) from app.$table where id = ?").param(id).query(Long::class.java).single()
                if (found == 0L) throw CommandRejected("BR-XCT-008", "not_found")
            }
        }
        val dates = period == BudgetPeriod.ONE_TIME
        val description = payload.description.orEmpty().trim().ifEmpty { null }
        if (exists) {
            db.sql(
                """
                update app.budget set name = ?, description = ?, period = ?, start_date = ?, end_date = ?, amount_minor = ?, currency = ?,
                  tendency_alert = ?, exceeded_alert = ? where id = ?
                """,
            ).params(
                payload.name.trim(), description, period.code, payload.startDate.takeIf { dates }, payload.endDate.takeIf { dates }, payload.amountMinor,
                currency, payload.tendencyAlert, payload.exceededAlert, payload.id,
            ).update()
            for ((_, link, _) in scope) db.sql("delete from app.$link where budget_id = ?").param(payload.id).update()
        } else {
            db.sql(
                """
                insert into app.budget (id, user_id, name, description, period, start_date, end_date, amount_minor, currency, tendency_alert, exceeded_alert, created_at)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
            ).params(
                payload.id, context.userId, payload.name.trim(), description, period.code, payload.startDate.takeIf { dates }, payload.endDate.takeIf { dates },
                payload.amountMinor, currency, payload.tendencyAlert, payload.exceededAlert,
                // DEC-290: when it was created on the phone, not when it arrived; a period that ended in between counts.
                java.sql.Timestamp.from(context.request.recordedAt),
            ).update()
        }
        for ((table, link, ids) in scope) {
            for (id in ids) db.sql("insert into app.$link (user_id, budget_id, ${table}_id) values (?, ?, ?)").params(context.userId, payload.id, id).update()
        }
        // BR-BUD-008: where the budget stands now is recorded without notifying.
        watcher.evaluate(db, context.userId, context.receivedAt, notify = false, only = payload.id)
    }

    fun version(db: JdbcClient, id: UUID): Map<String, Any?> =
        mapOf("version" to db.sql("select version from app.budget where id = ?").param(id).query(Long::class.java).single())
}

/** FR-BUD-001: a budget with its period, amount, scope and alerts. */
@Component
class CreateBudgetHandler(private val support: BudgetSupport) : CommandHandler {
    override val type = "CreateBudget"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = support.payload(context, BudgetPayload::class.java)
        com.yourfinanceapp.backend.accounts.application.EnabledAccounts.require(context.db, payload.accountIds)
        support.save(context, payload, exists = false)
        return support.version(context.db, payload.id)
    }
}

/** FR-BUD-004: any field of a budget; its progress is recalculated. */
@Component
class UpdateBudgetHandler(private val support: BudgetSupport) : CommandHandler {
    override val type = "UpdateBudget"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = support.payload(context, BudgetPayload::class.java)
        context.db.sql("select id from app.budget where id = ? and user_id = app.current_user_id() for update").param(payload.id).query(UUID::class.java).list().firstOrNull()
            ?: throw CommandRejected("BR-XCT-008", "not_found")
        // DEC-195: a closed account is not chosen; one it had before closing stays.
        val had = context.db.sql("select account_id from app.budget_account where budget_id = ?").param(payload.id).query(UUID::class.java).list()
        com.yourfinanceapp.backend.accounts.application.EnabledAccounts.require(context.db, payload.accountIds - had.toSet())
        support.save(context, payload, exists = true)
        return support.version(context.db, payload.id)
    }
}

/** FR-BUD-005: the budget goes with its scope; repeating it changes nothing. */
@Component
class DeleteBudgetHandler(private val support: BudgetSupport) : CommandHandler {
    override val type = "DeleteBudget"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val id = support.payload(context, BudgetIdPayload::class.java).id
        context.db.sql("delete from app.budget where id = ? and user_id = app.current_user_id()").param(id).update()
        return emptyMap()
    }
}
