package com.yourfinanceapp.backend.goals.application

import com.fasterxml.jackson.databind.ObjectMapper
import com.yourfinanceapp.backend.common.commands.CommandContext
import com.yourfinanceapp.backend.common.commands.CommandHandler
import com.yourfinanceapp.backend.common.commands.CommandObserver
import com.yourfinanceapp.backend.common.commands.CommandRejected
import com.yourfinanceapp.backend.common.commands.orReject
import com.yourfinanceapp.backend.common.commands.payloadOf
import com.yourfinanceapp.backend.debts.application.DebtMovements
import com.yourfinanceapp.backend.notifications.application.NotificationTexts
import com.yourfinanceapp.backend.notifications.application.Notifier
import com.yourfinanceapp.backend.notifications.application.Target
import com.yourfinanceapp.backend.transactions.application.TransactionLedger
import com.yourfinanceapp.rules.account.Accounts
import com.yourfinanceapp.rules.goal.GoalAccount
import com.yourfinanceapp.rules.goal.Goals
import com.yourfinanceapp.rules.goal.LinkedBalance
import com.yourfinanceapp.rules.ledger.AccountType
import com.yourfinanceapp.rules.notification.NotificationType
import java.time.LocalDate
import java.util.UUID
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component

/** A goal as the user left it; [accountIds] are the savings accounts linked to it (BR-GOL-002). */
data class GoalPayload(
    val id: UUID,
    val name: String = "",
    val description: String? = null,
    val targetMinor: Long = 0,
    val currency: String? = null,
    val manualSavedMinor: Long = 0,
    val desiredDate: LocalDate? = null,
    val color: String? = null,
    val icon: String? = null,
    val accountIds: List<UUID> = emptyList(),
)

data class GoalIdPayload(val id: UUID)

/**
 * FR-GOL-006: after a change of balances or of a goal, each goal of the user that reached its target for
 * the first time notifies, once and never again. The amount saved is the sum of the linked accounts'
 * balances at the latest rate, or the amount the user typed when none is linked (BR-GOL-003).
 */
@Component
class GoalWatcher(private val ledger: TransactionLedger, private val notifier: Notifier) : CommandObserver {
    override val types = setOf(
        "RecordTransaction", "EditTransaction", "DeleteTransaction", "ConfirmOccurrence", "CreateDebt", "AddDebtRecord", "DeleteDebtMovement",
        "CreateGoal", "UpdateGoal", "UpdateAccount",
    )

    override fun after(context: CommandContext) {
        val db = context.db
        data class Goal(val id: UUID, val name: String, val target: Long, val currency: String, val manual: Long)
        val today = context.receivedAt.atZone(java.time.ZoneOffset.UTC).toLocalDate()
        val pending = db.sql("select id, name, target_minor, currency, manual_saved_minor from app.goal where user_id = app.current_user_id() and not reached_notified order by id")
            .query { rs, _ -> Goal(rs.getObject(1, UUID::class.java), rs.getString(2), rs.getLong(3), rs.getString(4).trim(), rs.getLong(5)) }.list()
        for (goal in pending) {
            val linked = db.sql("select a.balance_minor, a.currency from app.goal_account g join app.account a on a.id = g.account_id where g.goal_id = ?")
                .param(goal.id).query { rs, _ -> rs.getLong(1) to rs.getString(2).trim() }.list()
                // An account without a known rate to the goal's currency adds nothing yet.
                .mapNotNull { (balance, currency) -> ledger.rate(db, currency, goal.currency, today)?.let { LinkedBalance(balance, it) } }
            val outcome = Goals.evaluateReached(goal.target, Goals.savedMinor(linked, goal.manual), reachedNotified = false)
            if (outcome.notify) {
                db.sql("update app.goal set reached_notified = true where id = ?").param(goal.id).update()
                notifier.notify(db, context.userId, NotificationType.GOALS, Target("goal", goal.id)) { NotificationTexts.goalReached(it, goal.name) }
            }
        }
    }
}

/** What saving a goal shares: every check of its data and of its linked accounts. */
@Component
class GoalSupport(private val mapper: ObjectMapper, private val debts: DebtMovements) {
    fun <T> payload(context: CommandContext, type: Class<T>): T = mapper.payloadOf(context, type)

    /** BR-GOL-001, BR-GOL-002, BR-GOL-004: writes the goal's row and its links; [exists] when it is an edit. */
    fun save(context: CommandContext, payload: GoalPayload, exists: Boolean) {
        val db = context.db
        val today = debts.today(context.request.recordedAt, context.request.recordedZone)
        val desired = payload.desiredDate ?: throw CommandRejected("BR-GOL-001", "desired_date")
        Goals.checkDefinition(payload.name, payload.targetMinor, desired, today, payload.manualSavedMinor, payload.description).orReject()
        val currency = payload.currency?.trim()?.uppercase()
        val owned = db.sql("select code from app.user_currency where user_id = app.current_user_id()").query(String::class.java).set()
        if (currency == null || currency !in owned) throw CommandRejected("BR-GOL-001", "currency")
        val color = (Accounts.checkColor(payload.color.orEmpty()) as? com.yourfinanceapp.rules.RuleResult.Ok)?.value ?: throw CommandRejected("BR-GOL-001", "color")
        val icon = payload.icon.orEmpty()
        val known = db.sql("select count(*) from app.icon_catalog where key = ?").param(icon).query(Long::class.java).single()
        if (known == 0L) throw CommandRejected("BR-GOL-001", "icon")
        val accounts = payload.accountIds.distinct()
        for (accountId in accounts) {
            val account = db.sql(
                "select a.type, (select g.goal_id::text from app.goal_account g where g.account_id = a.id) from app.account a where a.id = ? and a.user_id = app.current_user_id()",
            ).param(accountId).query { rs, _ -> GoalAccount(accountId.toString(), AccountType.fromCode(rs.getString(1)), rs.getString(2)) }.list().firstOrNull()
                ?: throw CommandRejected("BR-XCT-008", "not_found")
            Goals.checkLink(account, payload.id.toString()).orReject()
        }
        // BR-GOL-003: with linked accounts the amount saved is theirs; the typed one is not kept.
        val manual = if (Goals.manualSavedEditable(accounts.size)) payload.manualSavedMinor else 0
        val description = payload.description.orEmpty().trim().ifEmpty { null }
        if (exists) {
            db.sql("update app.goal set name = ?, description = ?, target_minor = ?, currency = ?, manual_saved_minor = ?, desired_date = ?, color = ?, icon = ? where id = ?")
                .params(payload.name.trim(), description, payload.targetMinor, currency, manual, desired, color, icon, payload.id).update()
            db.sql("delete from app.goal_account where goal_id = ?").param(payload.id).update()
        } else {
            db.sql("insert into app.goal (id, user_id, name, description, target_minor, currency, manual_saved_minor, desired_date, color, icon) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")
                .params(payload.id, context.userId, payload.name.trim(), description, payload.targetMinor, currency, manual, desired, color, icon).update()
        }
        for (accountId in accounts) {
            db.sql("insert into app.goal_account (user_id, goal_id, account_id) values (?, ?, ?)").params(context.userId, payload.id, accountId).update()
        }
    }

    fun version(db: JdbcClient, id: UUID): Map<String, Any?> =
        mapOf("version" to db.sql("select version from app.goal where id = ?").param(id).query(Long::class.java).single())
}

/** FR-GOL-001: a goal with its data and its linked savings accounts. */
@Component
class CreateGoalHandler(private val support: GoalSupport) : CommandHandler {
    override val type = "CreateGoal"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = support.payload(context, GoalPayload::class.java)
        support.save(context, payload, exists = false)
        return support.version(context.db, payload.id)
    }
}

/** FR-GOL-004: any field of a goal; a goal already reached and notified is not notified again (FR-GOL-006). */
@Component
class UpdateGoalHandler(private val support: GoalSupport) : CommandHandler {
    override val type = "UpdateGoal"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = support.payload(context, GoalPayload::class.java)
        context.db.sql("select id from app.goal where id = ? and user_id = app.current_user_id() for update").param(payload.id).query(UUID::class.java).list().firstOrNull()
            ?: throw CommandRejected("BR-XCT-008", "not_found")
        support.save(context, payload, exists = true)
        return support.version(context.db, payload.id)
    }
}

/** FR-GOL-005: the goal goes; its accounts are released and not modified. Repeating it changes nothing. */
@Component
class DeleteGoalHandler(private val support: GoalSupport) : CommandHandler {
    override val type = "DeleteGoal"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val id = support.payload(context, GoalIdPayload::class.java).id
        context.db.sql("delete from app.goal where id = ? and user_id = app.current_user_id()").param(id).update()
        return emptyMap()
    }
}
