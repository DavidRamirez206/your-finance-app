package com.yourfinanceapp.backend.goals.application

import com.fasterxml.jackson.databind.ObjectMapper
import com.yourfinanceapp.backend.common.commands.CommandContext
import com.yourfinanceapp.backend.common.commands.CommandHandler
import com.yourfinanceapp.backend.common.commands.CommandObserver
import com.yourfinanceapp.backend.common.commands.CommandRejected
import com.yourfinanceapp.backend.common.commands.CommandRequest
import com.yourfinanceapp.backend.common.commands.CurrentCommand
import com.yourfinanceapp.backend.common.db.UserTransaction
import com.yourfinanceapp.backend.common.events.ChangesForOthers
import com.yourfinanceapp.backend.currencies.application.StoredRates
import com.yourfinanceapp.backend.sharing.application.SharedThingDeleted
import com.yourfinanceapp.backend.sharing.application.Thing
import com.yourfinanceapp.backend.common.commands.orReject
import com.yourfinanceapp.backend.common.commands.orRejectWithReason
import com.yourfinanceapp.backend.common.commands.payloadOf
import com.yourfinanceapp.backend.debts.application.DebtMovements
import com.yourfinanceapp.backend.notifications.application.Notifier
import com.yourfinanceapp.backend.notifications.application.Target
import com.yourfinanceapp.rules.account.Accounts
import com.yourfinanceapp.rules.goal.GoalAccount
import com.yourfinanceapp.rules.goal.GoalPocket
import com.yourfinanceapp.rules.goal.Goals
import com.yourfinanceapp.rules.goal.LinkedBalance
import com.yourfinanceapp.rules.ledger.AccountType
import com.yourfinanceapp.rules.notification.AlertedBy
import com.yourfinanceapp.rules.notification.NotificationKeys
import com.yourfinanceapp.rules.notification.NotificationTexts
import com.yourfinanceapp.rules.notification.NotificationType
import java.time.LocalDate
import java.util.UUID
import org.springframework.context.ApplicationEventPublisher
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener
import org.springframework.stereotype.Component

/** A goal as the user left it; [accountIds] are the savings and general accounts linked to it (BR-GOL-002). */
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
    /** BR-GOL-009: the pockets that save for it; null from a version of the app that does not know them, which leaves them as they are. */
    val pocketIds: List<UUID>? = null,
)

data class GoalIdPayload(val id: UUID)

/**
 * FR-GOL-006: after a change of balances or of a goal, each goal of the user that got to half of its target or
 * reached it for the first time notifies, once and never again. The amount saved is the sum of the linked accounts'
 * balances at the latest rate, or the amount the user typed when none is linked (BR-GOL-003).
 */
@Component
class GoalWatcher(private val rates: StoredRates, private val events: ApplicationEventPublisher) : CommandObserver {
    override val types = AlertedBy.GOALS

    override fun after(context: CommandContext) {
        val db = context.db
        // [half] is null until the goal is looked at for the first time, which only notes where it stands (BR-GOL-010).
        data class Goal(val id: UUID, val name: String, val target: Long, val currency: String, val manual: Long, val half: Boolean?)
        val today = context.receivedAt.atZone(java.time.ZoneOffset.UTC).toLocalDate()
        // The user's own goals and the shared goals of the joint accounts they are in (BR-GOL-005).
        val pending = db.sql("select id, name, target_minor, currency, manual_saved_minor, half_notified from app.goal where not reached_notified order by id")
            .query { rs, _ -> Goal(rs.getObject(1, UUID::class.java), rs.getString(2), rs.getLong(3), rs.getString(4).trim(), rs.getLong(5), rs.getObject(6) as Boolean?) }.list()
        for (goal in pending) {
            val linked = db.sql(LINKED_MONEY).params(goal.id, goal.id).query { rs, _ -> rs.getLong(1) to rs.getString(2).trim() }.list()
                // An account without a known rate to the goal's currency adds nothing yet.
                .mapNotNull { (balance, currency) -> rates.rate(db, currency, goal.currency, today)?.let { LinkedBalance(balance, it) } }
            val saved = Goals.savedMinor(linked, goal.manual)
            val outcome = Goals.evaluateReached(goal.target, saved, reachedNotified = false)
            if (goal.half != true) {
                val half = Goals.hasHalf(goal.target, saved)
                // Everyone who sees it, the first time that it has half; only noted when it began there or the target came with it.
                val people = if (half || goal.half == null) db.sql("select app.half_goal(?, ?)").params(goal.id, half).query(UUID::class.java).set() else emptySet()
                if (half && goal.half == false && !outcome.notify) events.publishEvent(GoalHalfway(goal.id, goal.name, people))
            }
            if (outcome.notify) {
                // BR-GOL-006: reaching a shared goal tells every member of its account; only the first time (FR-GOL-006).
                val people = db.sql("select app.reach_goal(?)").param(goal.id).query(UUID::class.java).set()
                events.publishEvent(GoalReached(goal.id, goal.name, people))
            }
        }
    }
}

/** BR-GOL-003, BR-GOL-009: the balance of each account linked to a goal and what each linked pocket holds, with their currency; the goal is given twice. */
internal const val LINKED_MONEY = """
    select a.balance_minor, a.currency from app.goal_account g join app.account a on a.id = g.account_id where g.goal_id = ?
    union all
    select p.amount_minor, a.currency from app.goal_pocket g join app.pocket p on p.id = g.pocket_id join app.account a on a.id = p.account_id where g.goal_id = ?
"""

/** FR-GOL-006, BR-GOL-006: [goalId], named [name], reached its target; [people] see it. */
data class GoalReached(val goalId: UUID, val name: String, val people: Set<UUID>)

/** BR-GOL-010: [goalId], named [name], got to half of its target; [people] see it. */
data class GoalHalfway(val goalId: UUID, val name: String, val people: Set<UUID>)

/** BR-GOL-006: the owner changed the shared goal [goalId]; the other [members] of its account are told. */
data class SharedGoalChanged(val goalId: UUID, val name: String, val ownerId: UUID, val members: Set<UUID>) : ChangesForOthers {
    override val affectedUsers get() = members
}

/** Observer of goals (ADR-0029): after commit, each person is told in their own transaction, language and preferences. */
@Component
class GoalNotifications(private val userTransaction: UserTransaction, private val notifier: Notifier) {
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun on(event: GoalReached) {
        for (user in event.people) {
            val key = CurrentCommand.id?.let { NotificationKeys.goal(event.goalId.toString(), it.toString()) }
            userTransaction.runSeparately(user) { db ->
                notifier.notify(db, user, NotificationType.GOALS, Target("goal", event.goalId), key) { NotificationTexts.goalReached(it, event.name) }
            }
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun on(event: GoalHalfway) {
        for (user in event.people) {
            val key = CurrentCommand.id?.let { NotificationKeys.goalHalfway(event.goalId.toString(), it.toString()) }
            userTransaction.runSeparately(user) { db ->
                notifier.notify(db, user, NotificationType.GOALS, Target("goal", event.goalId), key) { NotificationTexts.goalHalfway(it, event.name) }
            }
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun on(event: SharedGoalChanged) {
        for (user in event.members) {
            userTransaction.runSeparately(user) { db ->
                val owner = db.sql("select first_name || ' ' || last_name from app.related_user(?)").param(event.ownerId).query(String::class.java).list().firstOrNull()
                if (owner != null) notifier.notify(db, user, NotificationType.SHARING, Target("goal", event.goalId)) { NotificationTexts.sharedGoalChanged(it, owner, event.name) }
            }
        }
    }
}

/** What saving a goal shares: every check of its data and of its linked accounts. */
@Component
class GoalSupport(private val mapper: ObjectMapper, private val debts: DebtMovements, private val events: ApplicationEventPublisher) {
    /** The accounts named by the payload, whose locks a goal's command takes: a shared goal lives on a joint account (ADR-0030). */
    fun accountsIn(request: CommandRequest): Collection<UUID> =
        request.payload.path("accountIds").mapNotNull { runCatching { UUID.fromString(it.asText()) }.getOrNull() }

    /** The other members of the joint accounts linked to [goalId]: who a shared goal's change is told to. */
    fun members(db: JdbcClient, goalId: UUID): Set<UUID> =
        db.sql("select app.goal_people(?)").param(goalId).query(UUID::class.java).set() - db.sql("select app.current_user_id()").query(UUID::class.java).single()

    fun publish(event: Any) = events.publishEvent(event)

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
            val pocketGoals = db.sql("select g.goal_id::text from app.goal_pocket g join app.pocket p on p.id = g.pocket_id where p.account_id = ?").param(accountId)
                .query(String::class.java).list()
            Goals.checkAccountPockets(pocketGoals, payload.id.toString()).orRejectWithReason()
        }
        val pockets = payload.pocketIds?.distinct() ?: db.sql("select pocket_id from app.goal_pocket where goal_id = ?").param(payload.id).query(UUID::class.java).list()
        for (pocketId in pockets) {
            val pocket = db.sql(
                """
                select p.account_id::text, (select g.goal_id::text from app.goal_pocket g where g.pocket_id = p.id), (select g.goal_id::text from app.goal_account g where g.account_id = p.account_id)
                from app.pocket p where p.id = ? and p.user_id = app.current_user_id()
                """,
            ).param(pocketId).query { rs, _ -> GoalPocket(pocketId.toString(), rs.getString(1), rs.getString(2), rs.getString(3)) }.list().firstOrNull()
                ?: throw CommandRejected("BR-XCT-008", "not_found")
            Goals.checkPocketLink(pocket, payload.id.toString(), accounts.map(UUID::toString)).orRejectWithReason()
        }
        // BR-GOL-005: a goal on a joint account is that account's alone.
        val joint = accounts.count { db.sql("select app.is_joint(?)").param(it).query(Boolean::class.java).single() }
        Goals.checkShared(accounts.size + pockets.size, joint).orReject()
        // BR-GOL-003: with linked accounts the amount saved is theirs; the typed one is not kept.
        val manual = if (Goals.manualSavedEditable(accounts.size + pockets.size)) payload.manualSavedMinor else 0
        val description = payload.description.orEmpty().trim().ifEmpty { null }
        if (exists) {
            db.sql("update app.goal set name = ?, description = ?, target_minor = ?, currency = ?, manual_saved_minor = ?, desired_date = ?, color = ?, icon = ? where id = ?")
                .params(payload.name.trim(), description, payload.targetMinor, currency, manual, desired, color, icon, payload.id).update()
            db.sql("delete from app.goal_account where goal_id = ?").param(payload.id).update()
            db.sql("delete from app.goal_pocket where goal_id = ?").param(payload.id).update()
        } else {
            db.sql("insert into app.goal (id, user_id, name, description, target_minor, currency, manual_saved_minor, desired_date, color, icon) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")
                .params(payload.id, context.userId, payload.name.trim(), description, payload.targetMinor, currency, manual, desired, color, icon).update()
        }
        for (accountId in accounts) {
            db.sql("insert into app.goal_account (user_id, goal_id, account_id) values (?, ?, ?)").params(context.userId, payload.id, accountId).update()
        }
        for (pocketId in pockets) {
            db.sql("insert into app.goal_pocket (user_id, goal_id, pocket_id) values (?, ?, ?)").params(context.userId, payload.id, pocketId).update()
        }
    }

    fun version(db: JdbcClient, id: UUID): Map<String, Any?> =
        mapOf("version" to db.sql("select version from app.goal where id = ?").param(id).query(Long::class.java).single())
}

/** FR-GOL-001: a goal with its data and its linked accounts. */
@Component
class CreateGoalHandler(private val support: GoalSupport) : CommandHandler {
    override val type = "CreateGoal"

    override fun sharedThings(request: CommandRequest) = support.accountsIn(request)

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = support.payload(context, GoalPayload::class.java)
        com.yourfinanceapp.backend.accounts.application.EnabledAccounts.require(context.db, payload.accountIds)
        support.save(context, payload, exists = false)
        return support.version(context.db, payload.id)
    }
}

/** FR-GOL-004: any field of a goal; a goal already reached and notified is not notified again (FR-GOL-006). */
@Component
class UpdateGoalHandler(private val support: GoalSupport) : CommandHandler {
    override val type = "UpdateGoal"

    override fun sharedThings(request: CommandRequest) = support.accountsIn(request)

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = support.payload(context, GoalPayload::class.java)
        // BR-GOL-006: only its owner changes a goal; a member sees a shared goal and changes nothing of it.
        val owned = context.db.sql("select user_id = app.current_user_id() from app.goal where id = ?").param(payload.id).query(Boolean::class.java).list().firstOrNull()
            ?: throw CommandRejected("BR-XCT-008", "not_found")
        Goals.checkOwner(owned).orReject()
        // DEC-195: a closed account is not chosen; one it had before closing stays.
        val had = context.db.sql("select account_id from app.goal_account where goal_id = ?").param(payload.id).query(UUID::class.java).list()
        com.yourfinanceapp.backend.accounts.application.EnabledAccounts.require(context.db, payload.accountIds - had.toSet())
        val before = support.members(context.db, payload.id)
        support.save(context, payload, exists = true)
        val told = before + support.members(context.db, payload.id)
        if (told.isNotEmpty()) support.publish(SharedGoalChanged(payload.id, payload.name.trim(), context.userId, told))
        return support.version(context.db, payload.id)
    }
}

/** FR-GOL-005: the goal goes; its accounts are released and not modified. Repeating it changes nothing. */
@Component
class DeleteGoalHandler(private val support: GoalSupport) : CommandHandler {
    override val type = "DeleteGoal"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val id = support.payload(context, GoalIdPayload::class.java).id
        val db = context.db
        val goal = db.sql("select name, user_id = app.current_user_id() from app.goal where id = ?").param(id).query { rs, _ -> rs.getString(1) to rs.getBoolean(2) }.list().firstOrNull()
            ?: return emptyMap()
        Goals.checkOwner(goal.second).orReject()
        val members = support.members(db, id)
        db.sql("delete from app.goal where id = ?").param(id).update()
        // BR-GOL-006: the members of a shared goal are told it is gone.
        if (members.isNotEmpty()) support.publish(SharedThingDeleted(Thing("goal", id), goal.first, context.userId, members))
        return emptyMap()
    }
}
