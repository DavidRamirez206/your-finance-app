package com.yourfinanceapp.backend.joint.application

import com.yourfinanceapp.backend.accounts.application.AlertWatcher
import com.yourfinanceapp.backend.common.commands.CommandContext
import com.yourfinanceapp.backend.common.commands.CommandRejected
import com.yourfinanceapp.backend.common.commands.orReject
import com.yourfinanceapp.backend.common.db.SystemDatabase
import com.yourfinanceapp.backend.common.db.UserTransaction
import com.yourfinanceapp.backend.notifications.application.NotificationTexts
import com.yourfinanceapp.backend.notifications.application.Notifier
import com.yourfinanceapp.backend.notifications.application.Target
import com.yourfinanceapp.backend.transactions.application.JointBalanceChanged
import com.yourfinanceapp.backend.transactions.application.LedgerAccount
import com.yourfinanceapp.rules.account.JointAccounts
import com.yourfinanceapp.rules.account.JointActivity
import com.yourfinanceapp.rules.account.JointEvent
import com.yourfinanceapp.rules.ledger.TransactionType
import java.util.UUID
import org.springframework.context.ApplicationEventPublisher
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener

/** [authorId] recorded a transaction that moved money in or out of the joint account (FR-NOT-006, BR-ACC-019). */
data class JointAccountMoved(
    val accountId: UUID,
    val authorId: UUID,
    val activity: JointActivity,
    val event: JointEvent?,
    val amountMinor: Long,
    val currency: String,
    val others: Set<UUID>,
)

/**
 * What a write through a joint account's endpoint adds to the ledger's steps (ADR-0027): the account of
 * the endpoint is one the transaction touches, no income enters a joint account, and every outflow posts
 * its event in the membership chat and is told to the other members.
 */
@Component
class JointAccountWrites(private val events: ApplicationEventPublisher) {

    /** The transaction touches the joint account of the endpoint; otherwise it is not this account's change. */
    fun requireAccount(context: CommandContext, affected: Collection<UUID>) {
        val id = context.jointAccountId ?: return
        if (id !in affected) throw CommandRejected("BR-XCT-008", "not_found")
    }

    /** BR-ACC-019: no income is recorded in a joint account. */
    fun checkRecord(type: TransactionType, accountId: UUID?, accounts: Map<UUID, LedgerAccount>) {
        JointAccounts.checkRecord(type, intoJoint = accountId != null && accounts.getValue(accountId).joint).orReject()
    }

    /** BR-ACC-019, FR-CHT-003, FR-NOT-006: after recording [transactionId], for each joint account it touches. */
    fun recorded(db: JdbcClient, userId: UUID, transactionId: UUID) {
        data class Row(val type: TransactionType, val amount: Long, val destinationAmount: Long?, val account: UUID?, val source: UUID?, val destination: UUID?)
        val row = db.sql(
            "select type, amount_minor, destination_amount_minor, account_id, source_account_id, destination_account_id from app.transaction where id = ?",
        ).param(transactionId).query { rs, _ ->
            Row(
                TransactionType.fromCode(rs.getString(1)), rs.getLong(2), rs.getObject(3) as Long?,
                rs.getObject(4, UUID::class.java), rs.getObject(5, UUID::class.java), rs.getObject(6, UUID::class.java),
            )
        }.single()
        for (accountId in listOfNotNull(row.account, row.source, row.destination).distinct()) {
            val (joint, currency) = db.sql("select app.is_joint(id), currency from app.account where id = ?").param(accountId)
                .query { rs, _ -> rs.getBoolean(1) to rs.getString(2).trim() }.single()
            if (!joint) continue
            val fromJoint = accountId == row.account || accountId == row.source
            // The account is one of the transaction's: money leaves it or comes into it.
            val activity = if (fromJoint) JointActivity.OUTFLOW else JointActivity.INFLOW
            val event = JointAccounts.event(row.type, fromJoint)
            val amount = if (fromJoint) row.amount else row.destinationAmount ?: row.amount
            if (event != null) {
                db.sql("select app.post_event('account', ?, ?, ?, ?, ?)").params(accountId, userId, event.code, amount, currency)
                    .query { _, _ -> 0 }.list()
            }
            val others = db.sql("select user_id from app.membership where kind = 'account' and thing_id = ?").param(accountId)
                .query(UUID::class.java).set() - userId
            events.publishEvent(JointAccountMoved(accountId, userId, activity, event, amount, currency, others))
        }
    }
}

/**
 * Observer of joint accounts (ADR-0029): after commit, the other members are told of money moving (joint
 * account activity type, FR-NOT-006), and each member's balance alerts are checked with their own
 * settings (FR-ACC-020), every member in their own transaction, language and preferences.
 */
@Component
class JointAccountNotifications(
    private val userTransaction: UserTransaction,
    private val notifier: Notifier,
    private val alerts: AlertWatcher,
    private val system: SystemDatabase,
) {
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun on(event: JointAccountMoved) {
        for (user in event.others) {
            userTransaction.runSeparately(user) { db ->
                val account = db.sql("select name from app.account where id = ?").param(event.accountId).query(String::class.java).list().firstOrNull()
                    ?: return@runSeparately
                val author = db.sql("select first_name || ' ' || last_name from app.related_user(?)").param(event.authorId)
                    .query(String::class.java).list().firstOrNull() ?: return@runSeparately
                val symbol = notifier.symbol(db, event.currency)
                notifier.notify(db, user, com.yourfinanceapp.rules.notification.NotificationType.JOINT_ACCOUNT_ACTIVITY, Target("account", event.accountId)) {
                    when (event.event) {
                        null -> NotificationTexts.jointAccountTransaction(it, author, account)
                        else -> NotificationTexts.jointAccountOutflow(it, author, it.money(event.amountMinor, symbol), account, event.event == JointEvent.SPENT)
                    }
                }
            }
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun on(event: JointBalanceChanged) {
        val members = system.run { db ->
            db.sql("select m.user_id, a.user_id = m.user_id from app.membership m join app.account a on a.id = m.thing_id where m.kind = 'account' and m.thing_id = ?")
                .param(event.accountId).query { rs, _ -> rs.getObject(1, UUID::class.java) to rs.getBoolean(2) }.list()
        }
        for ((user, owner) in members) {
            userTransaction.runSeparately(user) { db ->
                if (owner) alerts.balanceChanged(db, user, event.accountId) else alerts.memberBalanceChanged(db, user, event.accountId)
            }
        }
    }
}
