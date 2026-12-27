package com.yourfinanceapp.backend.groups.application

import com.yourfinanceapp.backend.common.db.UserTransaction
import com.yourfinanceapp.backend.common.events.ChangesForOthers
import com.yourfinanceapp.backend.currencies.application.StoredRates
import com.yourfinanceapp.backend.notifications.application.NotificationTexts
import com.yourfinanceapp.backend.notifications.application.NotificationText
import com.yourfinanceapp.backend.notifications.application.Notifier
import com.yourfinanceapp.backend.notifications.application.Reader
import com.yourfinanceapp.backend.notifications.application.Target
import com.yourfinanceapp.rules.budget.BudgetAlertState
import com.yourfinanceapp.rules.budget.BudgetPeriod
import com.yourfinanceapp.rules.budget.BudgetScope
import com.yourfinanceapp.rules.budget.BudgetTransaction
import com.yourfinanceapp.rules.budget.Budgets
import com.yourfinanceapp.rules.ledger.OriginalAmount
import com.yourfinanceapp.rules.ledger.TransactionOrigin
import com.yourfinanceapp.rules.ledger.TransactionType
import com.yourfinanceapp.rules.notification.NotificationType
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import org.springframework.context.ApplicationEventPublisher
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener

/** FR-GRP-006: [payer] asks each member of [asked] for their share, in [currency]. */
data class SplitProposed(val groupId: UUID?, val payer: UUID, val currency: String, val asked: Map<UUID, Long>, val splitId: UUID? = null) : ChangesForOthers {
    override val affectedUsers get() = asked.keys
}

/** FR-GRP-006: [member] accepted or declined their share of [payer]'s split. */
data class SplitAnswered(val groupId: UUID?, val member: UUID, val payer: UUID, val accepted: Boolean, val splitId: UUID? = null) : ChangesForOthers {
    override val affectedUsers get() = setOf(payer)
}

/** DEC-138: [payer] cancelled a split; [asked] had not answered yet. */
data class SplitCancelled(val groupId: UUID?, val payer: UUID, val asked: Set<UUID>) : ChangesForOthers {
    override val affectedUsers get() = asked
}

/** DEC-139: [member] is no longer in the group; the shares they had not answered were cancelled, and their [payers] are told. */
data class PendingSharesCancelled(val groupId: UUID, val member: UUID, val payers: Set<UUID>) : ChangesForOthers {
    override val affectedUsers get() = payers
}

/** FR-GRP-005, BR-BUD-007, BR-BUD-008: a group budget is at risk or exceeded; every member is told. */
data class GroupBudgetAlert(val groupId: UUID, val budgetId: UUID, val name: String, val exceeded: Boolean, val members: Set<UUID>)

/**
 * FR-GRP-005, DEC-138: the alerts of a group's budgets. Spending is every expense attached to the group in
 * the budget's current period, in the budget's currency at the rate of each expense's date (BR-BUD-005);
 * the period follows the month start day and time zone of the budget's creator, kept with the budget.
 * Run in the transaction of the member who changed something; they see every attached expense.
 */
@Component
class GroupBudgetAlerts(private val rates: StoredRates, private val events: ApplicationEventPublisher) {
    private fun alert(db: JdbcClient, groupId: UUID, budget: Budget, exceeded: Boolean, members: Set<UUID>) {
        db.sql("insert into app.grp_activity (group_id, actor_id, kind, target_id) values (?, app.current_user_id(), ?, ?)")
            .params(groupId, if (exceeded) "budget_exceeded" else "budget_at_risk", budget.id).update()
        events.publishEvent(GroupBudgetAlert(groupId, budget.id, budget.name, exceeded, members))
    }

    private data class Budget(
        val id: UUID, val name: String, val period: BudgetPeriod, val start: LocalDate?, val end: LocalDate?, val amount: Long,
        val currency: String, val tendency: Boolean, val exceeded: Boolean, val monthStartDay: Int, val zone: ZoneId,
    )

    fun evaluate(db: JdbcClient, groupId: UUID, now: Instant = Instant.now(), notify: Boolean = true) {
        val budgets = db.sql(
            """
            select id, name, period, start_date, end_date, amount_minor, currency, tendency_alert, exceeded_alert, month_start_day, time_zone
            from app.grp_budget where group_id = ? order by id
            """,
        ).param(groupId).query { rs, _ ->
            Budget(
                rs.getObject(1, UUID::class.java), rs.getString(2), BudgetPeriod.fromCode(rs.getString(3)), rs.getObject(4, LocalDate::class.java),
                rs.getObject(5, LocalDate::class.java), rs.getLong(6), rs.getString(7).trim(), rs.getBoolean(8), rs.getBoolean(9), rs.getInt(10),
                runCatching { ZoneId.of(rs.getString(11)) }.getOrDefault(ZoneOffset.UTC),
            )
        }.list()
        if (budgets.isEmpty()) return
        data class Attached(val type: String, val origin: String, val amount: Long, val currency: String, val happenedAt: Instant, val category: String?, val account: String?, val original: OriginalAmount?, val refunded: Long)
        val attached = db.sql(
            "select type, origin, amount_minor, currency, app.happened_at(occurred_on, recorded_at, recorded_zone), category_id, account_id, original_amount_minor, original_currency, refunded_minor from app.transaction where group_id = ? and not deleted",
        ).param(groupId).query { rs, _ ->
            Attached(rs.getString(1), rs.getString(2), rs.getLong(3), rs.getString(4).trim(), rs.getTimestamp(5).toInstant(), rs.getString(6), rs.getString(7),
                OriginalAmount.of(rs.getObject(8) as Long?, rs.getString(9)), rs.getLong(10))
        }.list()
        val members = db.sql("select user_id from app.membership where kind = 'group' and thing_id = ?").param(groupId).query(UUID::class.java).set()
        for (budget in budgets) {
            val today = now.atZone(budget.zone).toLocalDate()
            val period = Budgets.currentPeriod(budget.period, today, budget.monthStartDay, budget.start, budget.end)
            val spent = Budgets.spentMinor(
                BudgetScope(), period,
                attached.map {
                    val date = it.happenedAt.atZone(budget.zone).toLocalDate()
                    BudgetTransaction(
                        TransactionType.fromCode(it.type), TransactionOrigin.fromCode(it.origin), deleted = false, accountExcludedFromStatistics = false,
                        date = date, amountMinor = it.amount - it.refunded,
                        rateToBudgetCurrency = OriginalAmount.exactRate(it.amount, it.original, budget.currency) ?: rates.rate(db, it.currency, budget.currency, date) ?: BigDecimal.ZERO,
                        categoryId = it.category, parentCategoryId = null, accountId = it.account,
                    )
                },
            )
            val state = db.sql("select tendency_fired, exceeded_fired from app.grp_budget_period_state where budget_id = ? and period_start = ?")
                .params(budget.id, period.start).query { rs, _ -> BudgetAlertState(rs.getBoolean(1), rs.getBoolean(2)) }.list().firstOrNull() ?: BudgetAlertState()
            val outcome = Budgets.evaluateAlerts(budget.amount, spent, period, today, budget.tendency, budget.exceeded, state)
            db.sql(
                """
                insert into app.grp_budget_period_state (budget_id, period_start, tendency_fired, exceeded_fired) values (?, ?, ?, ?)
                on conflict (budget_id, period_start) do update set tendency_fired = excluded.tendency_fired, exceeded_fired = excluded.exceeded_fired
                """,
            ).params(budget.id, period.start, outcome.state.tendencyFired, outcome.state.exceededFired).update()
            // BR-BUD-008: saving a budget only records where it stands; an alert turned on while it already holds does not notify.
            if (notify && outcome.notifyExceeded) alert(db, groupId, budget, exceeded = true, members)
            if (notify && outcome.notifyTendency) alert(db, groupId, budget, exceeded = false, members)
        }
    }
}

/**
 * Observer of groups (ADR-0029): after commit, the people a split concerns and every member of a group
 * whose budget is at risk or exceeded are told, each in their own transaction, language and preferences.
 */
@Component
class GroupNotifications(private val userTransaction: UserTransaction, private val notifier: Notifier) {
    /**
     * Tells [user], in their own transaction, about [groupId] and what [person] did. Nothing is said when
     * the group or the person is no longer there for the user by the time this runs.
     */
    /** [group] is null for a split with friends outside any group (DEC-209); the text then names no group. */
    /** A split's notification opens the split (its shares to answer, or the debts it made); others open the group. */
    private fun tell(user: UUID, groupId: UUID?, person: UUID, type: NotificationType, splitId: UUID? = null, text: (JdbcClient, Reader, String?, String) -> NotificationText) {
        userTransaction.runSeparately(user) { db ->
            val group = groupId?.let { db.sql("select name from app.grp where id = ?").param(it).query(String::class.java).list().firstOrNull() }
            // The reader's own name is theirs to read; anyone else's only while they are related (BR-SOC-005).
            val name = db.sql(
                """
                select first_name || ' ' || last_name from app.app_user where id = ? and id = app.current_user_id()
                union all
                select first_name || ' ' || last_name from app.related_user(?) where id <> app.current_user_id()
                """,
            ).params(person, person).query(String::class.java).list().firstOrNull()
            if ((groupId == null || group != null) && name != null) notifier.notify(db, user, type, splitId?.let { Target("split", it) } ?: groupId?.let { Target("group", it) }) { text(db, it, group, name) }
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun on(event: SplitProposed) {
        for ((user, amount) in event.asked) {
            tell(user, event.groupId, event.payer, NotificationType.SHARING, event.splitId) { db, reader, group, payer ->
                NotificationTexts.splitProposed(reader, payer, reader.money(amount, notifier.symbol(db, event.currency), event.currency), group)
            }
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun on(event: SplitAnswered) =
        tell(event.payer, event.groupId, event.member, NotificationType.SHARING, event.splitId) { _, reader, group, member ->
            NotificationTexts.splitAnswered(reader, member, event.accepted, group)
        }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun on(event: SplitCancelled) {
        for (user in event.asked) {
            tell(user, event.groupId, event.payer, NotificationType.SHARING) { _, reader, group, payer -> NotificationTexts.splitCancelled(reader, payer, group) }
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun on(event: PendingSharesCancelled) {
        for (user in event.payers) {
            tell(user, event.groupId, event.member, NotificationType.SHARING) { _, reader, group, member -> NotificationTexts.shareCancelled(reader, member, group.orEmpty()) }
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun on(event: GroupBudgetAlert) {
        for (user in event.members) {
            tell(user, event.groupId, user, NotificationType.BUDGETS) { _, reader, group, _ -> NotificationTexts.groupBudgetAlert(reader, event.name, group.orEmpty(), event.exceeded) }
        }
    }
}
