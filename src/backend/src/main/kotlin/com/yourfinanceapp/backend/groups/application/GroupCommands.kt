package com.yourfinanceapp.backend.groups.application

import com.fasterxml.jackson.databind.ObjectMapper
import com.yourfinanceapp.backend.common.commands.CommandContext
import com.yourfinanceapp.backend.common.commands.CommandHandler
import com.yourfinanceapp.backend.common.commands.CommandRejected
import com.yourfinanceapp.backend.common.commands.orRejectWithReason
import com.yourfinanceapp.backend.common.commands.CommandRequest
import com.yourfinanceapp.backend.common.commands.idIn
import com.yourfinanceapp.backend.common.commands.payloadOf
import com.yourfinanceapp.backend.common.commands.orReject
import com.yourfinanceapp.backend.debts.application.DebtMovements
import com.yourfinanceapp.backend.sharing.application.SharedThingDeleted
import com.yourfinanceapp.backend.sharing.application.Thing
import com.yourfinanceapp.backend.transactions.application.TransactionLedger
import com.yourfinanceapp.rules.ledger.Refunds
import com.yourfinanceapp.rules.account.JointAccounts
import com.yourfinanceapp.rules.budget.BudgetPeriod
import com.yourfinanceapp.rules.budget.Budgets
import com.yourfinanceapp.rules.debt.DebtKind
import com.yourfinanceapp.rules.debt.DebtSource
import com.yourfinanceapp.rules.debt.Debts
import com.yourfinanceapp.rules.group.GroupRole
import com.yourfinanceapp.rules.group.Groups
import com.yourfinanceapp.rules.group.ShareRequest
import com.yourfinanceapp.rules.group.SplitMode
import com.yourfinanceapp.rules.ledger.TransactionType
import com.yourfinanceapp.rules.sharing.ShareKind
import com.yourfinanceapp.rules.sharing.Memberships
import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID
import org.springframework.context.ApplicationEventPublisher
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component

data class GroupPayload(val id: UUID, val name: String = "", val color: String? = null)

data class GroupIdPayload(val id: UUID)

data class GroupAccountPayload(val groupId: UUID, val accountId: UUID)

/** DEC-138: [groupId] null detaches the expense. */
data class AttachExpensePayload(val transactionId: UUID, val groupId: UUID? = null)

data class GroupBudgetPayload(
    val id: UUID,
    val groupId: UUID,
    val name: String = "",
    val description: String? = null,
    val period: String? = null,
    val startDate: LocalDate? = null,
    val endDate: LocalDate? = null,
    val amountMinor: Long = 0,
    val currency: String? = null,
    val tendencyAlert: Boolean = false,
    val exceededAlert: Boolean = false,
)

data class GroupBudgetIdPayload(val id: UUID, val groupId: UUID)

data class SharePayload(val userId: UUID, val amountMinor: Long? = null, val percent: BigDecimal? = null)

/** DEC-209: [groupId] is null for a split with friends outside any group. */
data class SplitPayload(val id: UUID, val groupId: UUID? = null, val transactionId: UUID, val mode: String? = null, val shares: List<SharePayload> = emptyList())

/** DEC-138: on accepting, the member's account and due date, and the ids of both debts. */
data class AnswerSharePayload(
    val groupId: UUID? = null,
    val shareId: UUID,
    val accept: Boolean,
    val accountId: UUID? = null,
    val dueDate: LocalDate? = null,
    val debtId: UUID? = null,
    val payerDebtId: UUID? = null,
    /** BR-GRP-006: what the member spent their part on; null leaves it without a category. */
    val categoryId: UUID? = null,
)

data class SplitIdPayload(val id: UUID, val groupId: UUID? = null)

/** What the group commands share: payloads, the user's role, the group's lock and the events after commit. */
@Component
class GroupSupport(private val mapper: ObjectMapper, private val events: ApplicationEventPublisher) {
    fun <T> payload(context: CommandContext, type: Class<T>): T = mapper.payloadOf(context, type)

    /** The group named by [field] of the payload, whose lock the command takes (ADR-0030). */
    fun idIn(request: CommandRequest, field: String): Collection<UUID> = request.idIn(field)

    /** BR-GRP-001: the current user's role in [groupId]; a group they are not in is not there (BR-XCT-008). */
    fun role(db: JdbcClient, groupId: UUID): GroupRole =
        when (
            db.sql("select role from app.membership where kind = 'group' and thing_id = ? and user_id = app.current_user_id()")
                .param(groupId).query(String::class.java).list().firstOrNull()
        ) {
            "owner" -> GroupRole.OWNER
            "member" -> GroupRole.MEMBER
            else -> GroupRole.NONE
        }

    fun members(db: JdbcClient, groupId: UUID): Set<UUID> =
        db.sql("select user_id from app.membership where kind = 'group' and thing_id = ?").param(groupId).query(UUID::class.java).set()

    fun activity(db: JdbcClient, groupId: UUID, kind: String, target: UUID?) {
        db.sql("insert into app.grp_activity (group_id, actor_id, kind, target_id) values (?, app.current_user_id(), ?, ?)")
            .params(groupId, kind, target).update()
    }

    fun publish(event: Any) = events.publishEvent(event)

    fun version(db: JdbcClient, table: String, id: UUID): Map<String, Any?> =
        mapOf("version" to db.sql("select version from app.$table where id = ?").param(id).query(Long::class.java).single())
}

/** FR-GRP-001, BR-GRP-001, BR-GRP-004: the creator owns the group; nobody is in more than 5 groups. */
@Component
class CreateGroupHandler(private val support: GroupSupport) : CommandHandler {
    override val type = "CreateGroup"

    override fun sharedThings(request: CommandRequest) = support.idIn(request, "id")

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = support.payload(context, GroupPayload::class.java)
        val db = context.db
        val group = Groups.checkGroup(payload.name, payload.color).orReject()
        val groups = db.sql("select count(*) from app.membership where kind = 'group' and user_id = app.current_user_id()").query(Int::class.java).single()
        Memberships.checkJoinGroup(groups).orReject()
        db.sql("insert into app.grp (id, owner_id, name, color) values (?, ?, ?, ?)").params(payload.id, context.userId, group.name, group.color).update()
        return support.version(db, "grp", payload.id)
    }
}

/** FR-GRP-001, BR-GRP-001: only the owner renames or recolors the group. */
@Component
class UpdateGroupHandler(private val support: GroupSupport) : CommandHandler {
    override val type = "UpdateGroup"

    override fun sharedThings(request: CommandRequest) = support.idIn(request, "id")

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = support.payload(context, GroupPayload::class.java)
        val db = context.db
        Groups.checkOwner(support.role(db, payload.id)).orReject()
        val group = Groups.checkGroup(payload.name, payload.color).orReject()
        db.sql("update app.grp set name = ?, color = ? where id = ?").params(group.name, group.color, payload.id).update()
        return support.version(db, "grp", payload.id)
    }
}

/** FR-GRP-003, BR-GRP-001, BR-GRP-005: the owner deletes the group; debts of splits remain; members are told. */
@Component
class DeleteGroupHandler(private val support: GroupSupport) : CommandHandler {
    override val type = "DeleteGroup"

    override fun sharedThings(request: CommandRequest) = support.idIn(request, "id")

    override fun handle(context: CommandContext): Map<String, Any?> {
        val id = support.payload(context, GroupIdPayload::class.java).id
        val db = context.db
        Groups.checkOwner(support.role(db, id)).orReject()
        val name = db.sql("select name from app.grp where id = ?").param(id).query(String::class.java).single()
        val members = support.members(db, id) - context.userId
        db.sql("delete from app.grp where id = ?").param(id).update()
        support.publish(SharedThingDeleted(Thing(ShareKind.GROUP.code, id), name, context.userId, members))
        return emptyMap()
    }
}

/** FR-GRP-004, BR-GRP-002, BR-ACC-018: a member shares one of their own accounts, never a joint one. */
@Component
class ShareAccountWithGroupHandler(private val support: GroupSupport) : CommandHandler {
    override val type = "ShareAccountWithGroup"

    override fun sharedThings(request: CommandRequest) = support.idIn(request, "groupId")

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = support.payload(context, GroupAccountPayload::class.java)
        val db = context.db
        Groups.checkMember(support.role(db, payload.groupId)).orReject()
        val joint = db.sql("select app.is_joint(id) from app.account where id = ? and user_id = app.current_user_id()")
            .param(payload.accountId).query(Boolean::class.java).list().firstOrNull() ?: throw CommandRejected("BR-XCT-008", "not_found")
        JointAccounts.checkShareWithGroup(joint).orReject()
        db.sql("insert into app.grp_shared_account (group_id, user_id, account_id) values (?, ?, ?) on conflict do nothing")
            .params(payload.groupId, context.userId, payload.accountId).update()
        return emptyMap()
    }
}

/** FR-GRP-004, BR-GRP-005: the member stops sharing the account; repeating it changes nothing. */
@Component
class StopSharingAccountHandler(private val support: GroupSupport) : CommandHandler {
    override val type = "StopSharingAccount"

    override fun sharedThings(request: CommandRequest) = support.idIn(request, "groupId")

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = support.payload(context, GroupAccountPayload::class.java)
        context.db.sql("delete from app.grp_shared_account where group_id = ? and account_id = ? and user_id = app.current_user_id()")
            .params(payload.groupId, payload.accountId).update()
        return emptyMap()
    }
}

/** FR-GRP-005, DEC-138: the author attaches one of their expenses to one group, or detaches it, at any time. */
@Component
class AttachExpenseToGroupHandler(private val support: GroupSupport, private val budgets: GroupBudgetAlerts) : CommandHandler {
    override val type = "AttachExpenseToGroup"

    override fun sharedThings(request: CommandRequest) = support.idIn(request, "groupId")

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = support.payload(context, AttachExpensePayload::class.java)
        val db = context.db
        val expense = db.sql("select type = 'expense' and not deleted from app.transaction where id = ? and user_id = app.current_user_id() for update")
            .param(payload.transactionId).query(Boolean::class.java).list().firstOrNull() ?: throw CommandRejected("BR-XCT-008", "not_found")
        if (!expense) throw CommandRejected("BR-GRP-002", "not_expense")
        payload.groupId?.let { Groups.checkMember(support.role(db, it)).orReject() }
        db.sql("update app.transaction set group_id = ? where id = ?").params(payload.groupId, payload.transactionId).update()
        payload.groupId?.let { budgets.evaluate(db, it) }
        return support.version(db, "transaction", payload.transactionId)
    }
}

/** FR-GRP-005, BR-BUD-001, BR-BUD-002, DEC-139: only the owner creates or changes a budget of the group. */
@Component
class SaveGroupBudgetHandler(private val support: GroupSupport, private val budgets: GroupBudgetAlerts) : CommandHandler {
    override val type = "SaveGroupBudget"

    override fun sharedThings(request: CommandRequest) = support.idIn(request, "groupId")

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = support.payload(context, GroupBudgetPayload::class.java)
        val db = context.db
        Groups.checkOwner(support.role(db, payload.groupId)).orReject()
        val period = BudgetPeriod.entries.firstOrNull { it.code == payload.period } ?: throw CommandRejected("BR-BUD-001", "period")
        Budgets.checkDefinition(payload.name, payload.amountMinor, period, payload.startDate, payload.endDate, payload.description).orReject()
        val currency = payload.currency?.trim()?.uppercase()
        val currencies = db.sql("select code from app.user_currency where user_id = app.current_user_id()").query(String::class.java).set()
        if (currency == null || currency !in currencies) throw CommandRejected("BR-BUD-001", "currency")
        val dates = period == BudgetPeriod.ONE_TIME
        val stored = db.sql("select group_id from app.grp_budget where id = ? for update").param(payload.id).query(UUID::class.java).list().firstOrNull()
        when (stored) {
            null -> db.sql(
                """
                insert into app.grp_budget (id, group_id, created_by, name, description, period, start_date, end_date, amount_minor, currency,
                  tendency_alert, exceeded_alert, month_start_day, time_zone)
                select ?, ?, u.id, ?, ?, ?, ?, ?, ?, ?, ?, ?, u.month_start_day, u.time_zone from app.app_user u where u.id = app.current_user_id()
                """,
            ).params(
                payload.id, payload.groupId, payload.name.trim(), payload.description?.trim()?.ifEmpty { null }, period.code,
                payload.startDate.takeIf { dates }, payload.endDate.takeIf { dates }, payload.amountMinor, currency,
                payload.tendencyAlert, payload.exceededAlert,
            ).update()
            payload.groupId -> db.sql(
                """
                update app.grp_budget set name = ?, description = ?, period = ?, start_date = ?, end_date = ?, amount_minor = ?, currency = ?,
                  tendency_alert = ?, exceeded_alert = ?
                where id = ?
                """,
            ).params(
                payload.name.trim(), payload.description?.trim()?.ifEmpty { null }, period.code, payload.startDate.takeIf { dates },
                payload.endDate.takeIf { dates }, payload.amountMinor, currency, payload.tendencyAlert, payload.exceededAlert, payload.id,
            ).update()
            else -> throw CommandRejected("BR-XCT-008", "not_found")
        }
        budgets.evaluate(db, payload.groupId, notify = false)
        return support.version(db, "grp_budget", payload.id)
    }
}

/** FR-GRP-005, DEC-139: only the owner deletes a budget of the group; repeating it changes nothing. */
@Component
class DeleteGroupBudgetHandler(private val support: GroupSupport) : CommandHandler {
    override val type = "DeleteGroupBudget"

    override fun sharedThings(request: CommandRequest) = support.idIn(request, "groupId")

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = support.payload(context, GroupBudgetIdPayload::class.java)
        Groups.checkOwner(support.role(context.db, payload.groupId)).orReject()
        context.db.sql("delete from app.grp_budget where id = ? and group_id = ?").params(payload.id, payload.groupId).update()
        return emptyMap()
    }
}

/**
 * FR-GRP-006, BR-GRP-003: the payer splits one of their expenses among members of the group. The payer's
 * own share is accepted at once and creates no debt; the others are told.
 */
@Component
class ProposeSplitHandler(private val support: GroupSupport) : CommandHandler {
    override val type = "ProposeSplit"

    override fun sharedThings(request: CommandRequest) = support.idIn(request, "groupId")

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = support.payload(context, SplitPayload::class.java)
        val db = context.db
        payload.groupId?.let { Groups.checkMember(support.role(db, it)).orReject() }
        data class Expense(val expense: Boolean, val amount: Long, val currency: String, val ownAccount: Boolean)
        val expense = db.sql("select type = 'expense' and origin <> 'debt' and not deleted, amount_minor, currency, exists (select 1 from app.account a where a.id = account_id and a.user_id = app.current_user_id()) from app.transaction where id = ? and user_id = app.current_user_id()")
            .param(payload.transactionId).query { rs, _ -> Expense(rs.getBoolean(1), rs.getLong(2), rs.getString(3).trim(), rs.getBoolean(4)) }.list().firstOrNull()
            ?: throw CommandRejected("BR-XCT-008", "not_found")
        if (!expense.expense) throw CommandRejected("BR-GRP-003", "not_expense")
        // The debt of the payer is theirs alone, so it needs an account of theirs.
        if (!expense.ownAccount) throw CommandRejected("BR-GRP-003", "joint_account")
        Refunds.checkDivide(db.sql("select refunded_minor from app.transaction where id = ?").param(payload.transactionId).query(Long::class.java).single()).orRejectWithReason()
        val taken = db.sql("select exists (select 1 from app.split where transaction_id = ?) or app.shared_with_others(?) > 0").params(payload.transactionId, payload.transactionId)
            .query(Boolean::class.java).single()
        if (taken) throw CommandRejected("BR-GRP-003", "already_split")
        val mode = SplitMode.of(payload.mode ?: SplitMode.EQUAL.code) ?: throw CommandRejected("BR-GRP-003", "mode")
        val others = payload.shares.map { it.userId }.filter { it != context.userId }
        if (payload.groupId != null) {
            val members = support.members(db, payload.groupId)
            if (payload.shares.any { it.userId !in members }) throw CommandRejected("BR-GRP-003", "not_member")
        } else {
            // DEC-209: without a group, 1 to 9 friends of the payer.
            if (others.size > Groups.MAX_FRIENDS_IN_SPLIT) throw CommandRejected("BR-GRP-003", "too_many")
            for (other in others.distinct()) {
                val friend = db.sql("select app.is_friend(?)").param(other).query(Boolean::class.java).single()
                if (!friend) throw CommandRejected("BR-SHR-003", "not_friend")
            }
        }
        val shares = Groups.split(
            mode, expense.amount, context.userId.toString(),
            payload.shares.map { ShareRequest(it.userId.toString(), it.amountMinor, it.percent) },
        ).orReject()
        db.sql("insert into app.split (id, user_id, group_id, transaction_id, mode, currency) values (?, ?, ?, ?, ?, ?)")
            .params(payload.id, context.userId, payload.groupId, payload.transactionId, mode.code, expense.currency).update()
        for (share in shares) {
            val payer = share.userId == context.userId.toString()
            db.sql("insert into app.split_share (id, split_id, user_id, amount_minor, state, decided_at) values (?, ?, ?, ?, ?, case when ? then now() end)")
                .params(UUID.randomUUID(), payload.id, UUID.fromString(share.userId), share.amountMinor, if (payer) "accepted" else "pending", payer).update()
        }
        payload.groupId?.let { support.activity(db, it, "split_proposed", payload.id) }
        val asked = shares.filter { it.userId != context.userId.toString() }.associate { UUID.fromString(it.userId) to it.amountMinor }
        support.publish(SplitProposed(payload.groupId, context.userId, expense.currency, asked, payload.id))
        return support.version(db, "split", payload.id)
    }
}

/**
 * FR-GRP-006, BR-GRP-003, DEC-138: a member accepts or declines their share. Accepting creates their
 * borrowed debt and the payer's lent debt, with no money moving; the payer is told either way.
 */
@Component
class AnswerSplitShareHandler(private val support: GroupSupport, private val debts: DebtMovements, private val ledger: TransactionLedger) : CommandHandler {
    override val type = "AnswerSplitShare"

    override fun sharedThings(request: CommandRequest) = support.idIn(request, "groupId")

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = support.payload(context, AnswerSharePayload::class.java)
        val db = context.db
        payload.groupId?.let { Groups.checkMember(support.role(db, it)).orReject() }
        data class Pending(val state: String, val amount: Long, val split: UUID, val payer: UUID)
        val share = db.sql(
            """
            select sh.state, sh.amount_minor, s.id, s.user_id
            from app.split_share sh join app.split s on s.id = sh.split_id
            where sh.id = ? and sh.user_id = app.current_user_id() and s.group_id is not distinct from ?
            for update of sh
            """,
        ).params(payload.shareId, payload.groupId).query { rs, _ ->
            Pending(rs.getString(1), rs.getLong(2), rs.getObject(3, UUID::class.java), rs.getObject(4, UUID::class.java))
        }.list().firstOrNull() ?: throw CommandRejected("BR-XCT-008", "not_found")
        Groups.checkAnswer(share.state).orReject()
        if (payload.accept) {
            // The payer may have deleted the expense or lost its account since proposing the split.
            when (db.sql("select app.split_expense_state(?)").param(payload.shareId).query(String::class.java).single()) {
                "deleted" -> throw CommandRejected("BR-GRP-003", "expense_deleted")
                "payer_account" -> throw CommandRejected("BR-GRP-003", "payer_account")
                "changed" -> throw CommandRejected("BR-GRP-003", "expense_changed")
            }
            val accountId = payload.accountId ?: throw CommandRejected("BR-DBT-009", "account required")
            val debtId = payload.debtId ?: throw CommandRejected("BR-XCT-008", "debt_id")
            val payerDebtId = payload.payerDebtId ?: throw CommandRejected("BR-XCT-008", "debt_id")
            val today = debts.today(context.request.recordedAt, context.request.recordedZone)
            Debts.checkDefinition(DebtKind.BORROWED, DebtSource.PERSON, share.amount, payload.dueDate, today, hasCounterparty = true, hasAccount = true, needsDueDate = true).orReject()
            val usable = db.sql("select app.account_usable(app.current_user_id(), ?)").param(accountId).query(Boolean::class.java).single()
            if (!usable) throw CommandRejected("BR-XCT-008", "not_found")
            if (payload.categoryId != null) ledger.categoryType(db, payload.categoryId, TransactionType.EXPENSE)
                .let { if (it != TransactionType.EXPENSE) throw CommandRejected("BR-CAT-008", "type") }
            db.sql("select app.accept_split_share(?, ?, ?, ?, ?, ?)").params(payload.shareId, accountId, payload.dueDate, debtId, payerDebtId, payload.categoryId)
                .query { _, _ -> 0 }.list()
        } else {
            db.sql("update app.split_share set state = 'declined', decided_at = now() where id = ?").param(payload.shareId).update()
        }
        payload.groupId?.let { support.activity(db, it, "split_answered", share.split) }
        support.publish(SplitAnswered(payload.groupId, context.userId, share.payer, payload.accept, share.split))
        return support.version(db, "split_share", payload.shareId)
    }
}

/** DEC-138: the payer cancels a split while no other member has accepted; those still asked are told. */
@Component
class CancelSplitHandler(private val support: GroupSupport) : CommandHandler {
    override val type = "CancelSplit"

    override fun sharedThings(request: CommandRequest) = support.idIn(request, "groupId")

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = support.payload(context, SplitIdPayload::class.java)
        val db = context.db
        db.sql("select id from app.split where id = ? and group_id is not distinct from ? and user_id = app.current_user_id() for update")
            .params(payload.id, payload.groupId).query(UUID::class.java).list().firstOrNull() ?: throw CommandRejected("BR-XCT-008", "not_found")
        val shares = db.sql("select user_id, state from app.split_share where split_id = ? and user_id <> app.current_user_id()")
            .param(payload.id).query { rs, _ -> rs.getObject(1, UUID::class.java) to rs.getString(2) }.list()
        Groups.checkCancel(shares.count { it.second == "accepted" }).orReject()
        payload.groupId?.let { db.sql("delete from app.grp_activity where group_id = ? and target_id = ?").params(it, payload.id).update() }
        db.sql("delete from app.split where id = ?").param(payload.id).update()
        support.publish(SplitCancelled(payload.groupId, context.userId, shares.filter { it.second == "pending" }.map { it.first }.toSet()))
        return emptyMap()
    }
}
