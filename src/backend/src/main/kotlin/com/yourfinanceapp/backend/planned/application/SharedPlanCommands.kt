package com.yourfinanceapp.backend.planned.application

import com.yourfinanceapp.rules.account.JointAccounts
import com.yourfinanceapp.backend.common.commands.CommandContext
import com.yourfinanceapp.backend.common.commands.CommandHandler
import com.yourfinanceapp.backend.common.commands.CommandRejected
import com.yourfinanceapp.backend.common.commands.orReject
import com.yourfinanceapp.backend.common.db.UserTransaction
import com.yourfinanceapp.backend.common.events.ChangesForOthers
import com.yourfinanceapp.backend.joint.application.JointAccountWrites
import com.yourfinanceapp.backend.notifications.application.NotificationTexts
import com.yourfinanceapp.backend.notifications.application.Notifier
import com.yourfinanceapp.backend.notifications.application.Target
import com.yourfinanceapp.backend.transactions.application.TransactionLedger
import com.yourfinanceapp.backend.transactions.application.TransactionPayload
import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.ledger.PaymentMethod
import com.yourfinanceapp.rules.ledger.TransactionOrigin
import com.yourfinanceapp.rules.ledger.TransactionType
import com.yourfinanceapp.rules.notification.NotificationType
import com.yourfinanceapp.rules.notification.ReminderOffset
import com.yourfinanceapp.rules.planned.PlanMember
import com.yourfinanceapp.rules.planned.PlanShare
import com.yourfinanceapp.rules.planned.PlanSplit
import com.yourfinanceapp.rules.planned.PlannedConfirmation
import com.yourfinanceapp.rules.planned.SharedPlans
import java.time.Instant
import java.util.UUID
import org.springframework.context.ApplicationEventPublisher
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener

/** A rule of a shared fixed expense rejects the command with its reason, which the app explains. */
internal fun <T> RuleResult<T>.orRefuse(): T = when (this) {
    is RuleResult.Ok -> value
    is RuleResult.Rejected -> throw CommandRejected(violation.ruleId, violation.detail)
}

/** BR-PLN-017: the owner created, changed or deleted the shared fixed expense [planId]; the other [members] are told. */
data class SharedPlanChanged(val planId: UUID, val name: String, val ownerId: UUID, val members: Set<UUID>) : ChangesForOthers {
    override val affectedUsers get() = members
}

/** What every command of a shared fixed expense shares (FR-PLN-009 to FR-PLN-011). */
@Component
class SharedPlanSupport(
    private val ledger: TransactionLedger,
    private val joint: JointAccountWrites,
    private val events: ApplicationEventPublisher,
) {
    /** The members of the joint account [accountId], the owner first (DEC-125). */
    fun members(db: JdbcClient, accountId: UUID): List<PlanMember> =
        db.sql("select user_id, role = 'owner', joined_at from app.membership where kind = 'account' and thing_id = ?").param(accountId)
            .query { rs, _ -> PlanMember(rs.getObject(1, UUID::class.java).toString(), rs.getBoolean(2), rs.getObject(3, java.time.OffsetDateTime::class.java).toInstant()) }
            .list()
            // An account nobody shares any more has only its owner left.
            .ifEmpty { listOf(PlanMember(ownerOf(db, accountId).toString(), owner = true, joinedAt = Instant.EPOCH)) }

    private fun ownerOf(db: JdbcClient, accountId: UUID): UUID =
        db.sql("select user_id from app.account where id = ?").param(accountId).query(UUID::class.java).single()

    /** BR-PLN-015, BR-PLN-017: each current member's share of [plan]. */
    fun shares(db: JdbcClient, plan: StoredPlanned): List<PlanShare> =
        SharedPlans.shares(PlanSplit.of(plan.split)!!, plan.amountMinor, members(db, plan.accountId), plan.perPerson.mapKeys { it.key.toString() })

    /**
     * FR-PLN-009, BR-PLN-015 to BR-PLN-017: a shared fixed expense is an expense of the joint account's
     * owner, written online, in the account's currency; its amounts per person add up to its amount. It
     * stays shared and on its account once created. Its reminder reaches every member on the payment date
     * (DEC-145).
     */
    fun checkPlan(context: CommandContext, payload: PlannedPaymentPayload, stored: StoredPlanned?): PlannedPaymentPayload {
        val db = context.db
        if (stored != null && (stored.split == null || payload.split == null)) throw CommandRejected(SharedPlans.CHANGE_RULE, "shared")
        if (stored != null && payload.accountId != stored.accountId) throw CommandRejected(SharedPlans.CHANGE_RULE, "account")
        val split = PlanSplit.of(payload.split) ?: throw CommandRejected(SharedPlans.SHARE_RULE, "split")
        if (payload.type != TransactionType.EXPENSE.code) throw CommandRejected(SharedPlans.SHARE_RULE, "expense")
        val account = ledger.lockAccounts(db, listOf(payload.accountId), context.online).getValue(payload.accountId)
        joint.requireAccount(context, listOf(payload.accountId))
        if (stored == null) SharedPlans.checkCreate(account.joint, account.ownerId == context.userId).orRefuse()
        if (payload.currency != account.currency) throw CommandRejected(SharedPlans.SHARE_RULE, "currency")
        val perPerson = when (split) {
            PlanSplit.EQUAL -> null
            PlanSplit.PER_PERSON -> SharedPlans.checkPerPerson(
                payload.amountMinor, payload.perPerson.orEmpty().mapKeys { it.key.toString() }, members(db, payload.accountId).map { it.userId }.toSet(),
            ).orRefuse().mapKeys { UUID.fromString(it.key) }
        }
        return payload.copy(perPerson = perPerson, reminder = ReminderOffset.SAME_DAY.code, reminders = null)
    }

    /** BR-PLN-017: every other member of the account is told after commit. */
    fun changed(context: CommandContext, planId: UUID, name: String, accountId: UUID) {
        val others = members(context.db, accountId).map { UUID.fromString(it.userId) }.toSet() - context.userId
        if (others.isNotEmpty()) events.publishEvent(SharedPlanChanged(planId, name, context.userId, others))
    }
}

data class AcceptPlanSharePayload(val planId: UUID, val sourceAccountId: UUID)

/**
 * FR-PLN-010, DEC-144: a member accepts their share choosing the account it comes from, and can change it.
 * Both are online writes (DEC-147).
 */
@Component
class AcceptPlanShareHandler(
    private val ledger: TransactionLedger,
    private val store: PlannedPaymentStore,
    private val joint: JointAccountWrites,
) : CommandHandler {
    override val type = "AcceptPlanShare"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = ledger.payload(context, AcceptPlanSharePayload::class.java)
        val db = context.db
        if (!context.online) throw CommandRejected(JointAccounts.ONLINE_RULE, "online_only")
        val plan = store.read(db, payload.planId).takeIf { it.split != null } ?: throw CommandRejected("BR-XCT-008", "not_found")
        joint.requireAccount(context, listOf(plan.accountId))
        if (payload.sourceAccountId == plan.accountId) throw CommandRejected(SharedPlans.SHARE_RULE, "source")
        val owner = db.sql("select user_id from app.account where id = ?").param(payload.sourceAccountId).query(UUID::class.java).list().firstOrNull()
        if (owner != context.userId) throw CommandRejected("BR-XCT-008", "not_found")
        db.sql(
            """
            insert into app.plan_member (plan_id, user_id, source_account_id) values (?, ?, ?)
            on conflict (plan_id, user_id) do update set source_account_id = excluded.source_account_id
            """,
        ).params(plan.id, context.userId, payload.sourceAccountId).update()
        return mapOf("planId" to plan.id, "sourceAccountId" to payload.sourceAccountId)
    }
}

/** An occurrence of a shared fixed expense as its commands read it. */
private class SharedOccurrence(val planId: UUID, val state: String)

private fun sharedOccurrence(db: JdbcClient, occurrenceId: UUID): SharedOccurrence =
    db.sql("select planned_payment_id, state from app.occurrence where id = ?").param(occurrenceId)
        .query { rs, _ -> SharedOccurrence(rs.getObject(1, UUID::class.java), rs.getString(2)) }.list().firstOrNull()
        ?: throw CommandRejected("BR-XCT-008", "not_found")

/** A member's own settings of a plan: the source account of their share and their remembered category. */
private class MemberSettings(val sourceAccountId: UUID?, val categoryId: UUID?)

private fun settings(db: JdbcClient, planId: UUID, userId: UUID): MemberSettings =
    db.sql("select source_account_id, category_id from app.plan_member where plan_id = ? and user_id = ?").params(planId, userId)
        .query { rs, _ -> MemberSettings(rs.getObject(1, UUID::class.java), rs.getObject(2, UUID::class.java)) }.list().firstOrNull()
        ?: MemberSettings(null, null)

private fun balances(balances: Map<UUID, Long>) = balances.map { (accountId, balance) -> mapOf("accountId" to accountId, "balanceMinor" to balance) }

/** The share to confirm; [sourceAmountMinor] is what leaves the source account when its currency differs (BR-PLN-010). */
data class ConfirmPlanSharePayload(val occurrenceId: UUID, val transactionId: UUID, val sourceAmountMinor: Long? = null)

/**
 * FR-PLN-010, DEC-144: the member's share of an occurrence becomes a transfer from their source account
 * into the joint account, online and once; who paid shows for every member (FR-PLN-011).
 */
@Component
class ConfirmPlanShareHandler(
    private val ledger: TransactionLedger,
    private val store: PlannedPaymentStore,
    private val shared: SharedPlanSupport,
    private val joint: JointAccountWrites,
) : CommandHandler {
    override val type = "ConfirmPlanShare"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = ledger.payload(context, ConfirmPlanSharePayload::class.java)
        val db = context.db
        val occurrence = sharedOccurrence(db, payload.occurrenceId)
        val plan = store.read(db, occurrence.planId).takeIf { it.split != null } ?: throw CommandRejected("BR-XCT-008", "not_found")
        val source = settings(db, plan.id, context.userId).sourceAccountId
        val share = shared.shares(db, plan).firstOrNull { it.userId == context.userId.toString() }?.amountMinor ?: 0
        val confirmed = db.sql("select count(*) from app.share_payment where occurrence_id = ? and user_id = ?")
            .params(payload.occurrenceId, context.userId).query(Long::class.java).single() > 0
        SharedPlans.checkShare(source != null, share, confirmed, occurrence.state == "skipped").orRefuse()
        val accounts = ledger.lockAccounts(db, listOf(source!!, plan.accountId), context.online)
        joint.requireAccount(context, accounts.keys)
        val sameCurrency = accounts.getValue(source).currency == accounts.getValue(plan.accountId).currency
        val sent = PlannedConfirmation.amount(sameCurrency, share, payload.sourceAmountMinor).orReject().paidMinor
        val prepared = ledger.prepare(
            db,
            TransactionPayload(
                id = payload.transactionId, type = TransactionType.TRANSFER.code, amountMinor = sent,
                sourceAccountId = source, destinationAccountId = plan.accountId, destinationAmountMinor = share.takeIf { !sameCurrency },
                note = PlannedConfirmation.note(plan.name, null), paymentMethod = PaymentMethod.BANK_TRANSFER.code,
            ),
            accounts,
        )
        val recordedAt = context.request.recordedAt
        ledger.requireNotBeforeLatest(db, prepared.deltas.keys, recordedAt)
        ledger.insert(db, context.userId, prepared, recordedAt, context.request.recordedZone, context.receivedAt, TransactionOrigin.PLANNED_PAYMENT, payload.occurrenceId)
        val result = ledger.replaceEffects(db, context.userId, payload.transactionId, recordedAt, accounts, emptyMap(), prepared.deltas)
        db.sql("insert into app.share_payment (id, occurrence_id, user_id, amount_minor, transaction_id) values (?, ?, ?, ?, ?)")
            .params(payload.transactionId, payload.occurrenceId, context.userId, share, payload.transactionId).update()
        joint.recorded(db, context.userId, payload.transactionId)
        return mapOf("transactionId" to payload.transactionId, "shareMinor" to share, "balances" to balances(result))
    }
}

/**
 * The payment to record; [categoryId] is the member's own category, remembered for them (DEC-145), and
 * [amountMinor] the amount in the account's currency when it differs (BR-PLN-010).
 */
data class PaySharedOccurrencePayload(val occurrenceId: UUID, val transactionId: UUID, val categoryId: UUID? = null, val amountMinor: Long? = null)

/**
 * FR-PLN-009, DEC-126, DEC-145: any member records the payment of an occurrence from the joint account,
 * an ordinary outflow that adds its entry to the activity; the first payment closes the occurrence
 * for everyone, so no other reminder of it is sent.
 */
@Component
class PaySharedOccurrenceHandler(
    private val ledger: TransactionLedger,
    private val store: PlannedPaymentStore,
    private val joint: JointAccountWrites,
) : CommandHandler {
    override val type = "PaySharedOccurrence"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = ledger.payload(context, PaySharedOccurrencePayload::class.java)
        val db = context.db
        val occurrence = sharedOccurrence(db, payload.occurrenceId)
        val plan = store.read(db, occurrence.planId).takeIf { it.split != null } ?: throw CommandRejected("BR-XCT-008", "not_found")
        SharedPlans.checkPayment(occurrence.state == "pending").orRefuse()
        val owner = plan.userId == context.userId
        val category = UUID.fromString(
            SharedPlans.paymentCategory(owner, plan.categoryId?.toString(), payload.categoryId?.toString(), settings(db, plan.id, context.userId).categoryId?.toString()).orRefuse(),
        )
        val accounts = ledger.lockAccounts(db, listOf(plan.accountId), context.online)
        joint.requireAccount(context, accounts.keys)
        val amount = PlannedConfirmation.amount(accounts.getValue(plan.accountId).currency == plan.currency, plan.amountMinor, payload.amountMinor).orReject()
        val prepared = ledger.prepare(
            db,
            TransactionPayload(
                id = payload.transactionId, type = plan.type, amountMinor = amount.paidMinor, accountId = plan.accountId, categoryId = category,
                note = PlannedConfirmation.note(plan.name, plan.description),
                // The owner's tags and payee are theirs only.
                tagIds = if (owner) plan.tagIds else emptyList(), counterpartyId = plan.counterpartyId.takeIf { owner }, paymentMethod = plan.paymentMethod,
                originalAmountMinor = plan.amountMinor, originalCurrency = plan.currency,
            ),
            accounts,
        )
        joint.checkRecord(prepared.type, plan.accountId, accounts)
        val recordedAt = context.request.recordedAt
        ledger.requireNotBeforeLatest(db, prepared.deltas.keys, recordedAt)
        ledger.insert(db, context.userId, prepared, recordedAt, context.request.recordedZone, context.receivedAt, TransactionOrigin.PLANNED_PAYMENT, payload.occurrenceId)
        val result = ledger.replaceEffects(db, context.userId, payload.transactionId, recordedAt, accounts, emptyMap(), prepared.deltas)
        ledger.replaceTags(db, context.userId, payload.transactionId, prepared.draft.tagIds)
        // The owner closes their own occurrence; another member through the account they share (DEC-126).
        val closed = if (owner) {
            db.sql("update app.occurrence set state = 'confirmed', transaction_id = ?, effective_rate = ? where id = ? and state = 'pending'")
                .params(payload.transactionId, amount.effectiveRate, payload.occurrenceId).update() == 1
        } else {
            db.sql("select app.pay_shared_occurrence(?, ?, ?)").params(payload.occurrenceId, payload.transactionId, amount.effectiveRate)
                .query(Boolean::class.java).single()
        }
        SharedPlans.checkPayment(closed).orRefuse()
        if (owner) {
            store.extend(db, context.userId, plan, store.today(context))
        } else if (payload.categoryId != null) {
            db.sql(
                """
                insert into app.plan_member (plan_id, user_id, category_id) values (?, ?, ?)
                on conflict (plan_id, user_id) do update set category_id = excluded.category_id
                """,
            ).params(plan.id, context.userId, payload.categoryId).update()
        }
        joint.recorded(db, context.userId, payload.transactionId)
        return mapOf("transactionId" to payload.transactionId, "balances" to balances(result))
    }
}

/** DEC-148: the shared fixed expense [planId] passed to [newOwner]; [noCategory] when they must choose one. */
data class SharedPlanHandedOver(val planId: UUID, val name: String, val newOwner: UUID, val noCategory: Boolean, val members: Set<UUID>) : ChangesForOthers {
    override val affectedUsers get() = members
}

/** DEC-148: what passes to another member when the current user leaves a joint account they own, or deletes. */
@Component
class SharedPlanHandOver(private val events: ApplicationEventPublisher) {
    /** Read before leaving; [accountId] null for every joint account of the user (a deletion). */
    fun before(db: JdbcClient, accountId: UUID?): List<SharedPlanHandedOver> =
        db.sql("select plan_id, name, account_id, next_owner, no_category, members from app.shared_plans_to_hand_over()")
            .query { rs, _ ->
                val account = rs.getObject(3, UUID::class.java)
                val members = (rs.getArray(6).array as Array<*>).map { it as UUID }.toSet()
                account to SharedPlanHandedOver(rs.getObject(1, UUID::class.java), rs.getString(2), rs.getObject(4, UUID::class.java), rs.getBoolean(5), members)
            }
            .list().filter { accountId == null || it.first == accountId }.map { it.second }

    /** Every member who stays is told after commit. */
    fun after(handed: List<SharedPlanHandedOver>) = handed.forEach(events::publishEvent)
}

/** Observer of shared fixed expenses (ADR-0029): each member is told in their own transaction, language and preferences. */
@Component
class SharedPlanNotifications(private val userTransaction: UserTransaction, private val notifier: Notifier) {
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun on(event: SharedPlanHandedOver) {
        for (user in event.members) {
            userTransaction.runSeparately(user) { db ->
                val owner = if (user == event.newOwner) null
                else db.sql("select first_name || ' ' || last_name from app.related_user(?)").param(event.newOwner).query(String::class.java).list().firstOrNull()
                notifier.notify(db, user, NotificationType.SHARING, Target("planned_payment", event.planId)) {
                    NotificationTexts.sharedPlanHandedOver(it, event.name, owner, event.noCategory && user == event.newOwner)
                }
            }
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun on(event: SharedPlanChanged) {
        for (user in event.members) {
            userTransaction.runSeparately(user) { db ->
                val owner = db.sql("select first_name || ' ' || last_name from app.related_user(?)").param(event.ownerId).query(String::class.java).list().firstOrNull()
                if (owner != null) {
                    notifier.notify(db, user, NotificationType.SHARING, Target("planned_payment", event.planId)) { NotificationTexts.sharedPlanChanged(it, owner, event.name) }
                }
            }
        }
    }
}
