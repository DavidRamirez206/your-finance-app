package com.yourfinanceapp.backend.debts.application

import com.yourfinanceapp.backend.common.commands.CommandContext
import com.yourfinanceapp.backend.common.commands.CommandHandler
import com.yourfinanceapp.backend.common.commands.CommandRejected
import com.yourfinanceapp.backend.common.commands.orReject
import com.yourfinanceapp.backend.common.db.UserTransaction
import com.yourfinanceapp.backend.common.events.ChangesForOthers
import com.yourfinanceapp.backend.notifications.application.NotificationText
import com.yourfinanceapp.backend.notifications.application.NotificationTexts
import com.yourfinanceapp.backend.notifications.application.Notifier
import com.yourfinanceapp.backend.notifications.application.Reader
import com.yourfinanceapp.backend.notifications.application.Target
import com.yourfinanceapp.backend.transactions.application.TransactionLedger
import com.yourfinanceapp.rules.debt.DebtAction
import com.yourfinanceapp.rules.debt.DebtKind
import com.yourfinanceapp.rules.debt.DebtMovement
import com.yourfinanceapp.rules.debt.DebtSource
import com.yourfinanceapp.rules.debt.Debts
import com.yourfinanceapp.rules.debt.DueDates
import com.yourfinanceapp.rules.debt.LinkProposal
import com.yourfinanceapp.rules.debt.LinkedDebts
import com.yourfinanceapp.rules.notification.NotificationType
import java.time.LocalDate
import java.util.UUID
import org.springframework.context.ApplicationEventPublisher
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener

/** A linked debt as one of its two people reads it. */
data class Link(
    val id: UUID, val lenderId: UUID, val borrowerId: UUID, val lenderDebtId: UUID, val borrowerDebtId: UUID?, val currency: String,
    val amountMinor: Long, val dueDate: LocalDate, val accepted: Boolean,
)

/** What happened in a linked debt that the other person is told about (ADR-0029). */
data class LinkedDebtNews(val linkId: UUID, val to: UUID, val from: UUID, val what: String, val amountMinor: Long?, val currency: String) : ChangesForOthers {
    override val affectedUsers get() = setOf(to)
}

/** DEC-124: the friend declined; the lender's side is settled in the lender's own transaction after commit. */
data class LinkedDebtDeclined(val lenderId: UUID, val lenderDebtId: UUID, val borrowerId: UUID)

/** DEC-141, DEC-252: a repayment was rejected; the side of whoever recorded it is settled in their own transaction. */
data class RepaymentRejected(val authorId: UUID, val recordId: UUID, val rejectedBy: UUID)

data class AnswerLinkPayload(
    val linkId: UUID,
    val accept: Boolean,
    val debtId: UUID? = null,
    val transactionId: UUID? = null,
    val accountId: UUID? = null,
    val accountAmountMinor: Long? = null,
    val note: String? = null,
)

data class AnswerRepaymentPayload(val eventId: UUID, val confirm: Boolean, val recordId: UUID? = null, val transactionId: UUID? = null, val accountId: UUID? = null, val accountAmountMinor: Long? = null)

data class ProposeLinkChangePayload(val id: UUID, val linkId: UUID, val kind: String? = null, val amountMinor: Long? = null, val dueDate: LocalDate? = null, val currency: String? = null)

data class AnswerLinkChangePayload(val eventId: UUID, val accept: Boolean)

/** What the steps of linked debts share (FR-DBT-010 to FR-DBT-013). */
@Component
class LinkedDebtSupport(private val events: ApplicationEventPublisher) {
    private fun read(db: JdbcClient, where: String, param: UUID): Link? =
        db.sql("select id, lender_id, borrower_id, lender_debt_id, borrower_debt_id, currency, amount_minor, due_date, state from app.debt_link where $where for update")
            .param(param).query { rs, _ ->
                Link(
                    rs.getObject(1, UUID::class.java), rs.getObject(2, UUID::class.java), rs.getObject(3, UUID::class.java), rs.getObject(4, UUID::class.java),
                    rs.getObject(5, UUID::class.java), rs.getString(6).trim(), rs.getLong(7), rs.getObject(8, LocalDate::class.java), rs.getString(9) == "accepted",
                )
            }.list().firstOrNull()

    fun linkOf(db: JdbcClient, debtId: UUID): Link? = read(db, "? in (lender_debt_id, borrower_debt_id)", debtId)

    fun link(db: JdbcClient, linkId: UUID): Link = read(db, "id = ?", linkId) ?: throw CommandRejected("BR-XCT-008", "not_found")

    fun publish(event: Any) = events.publishEvent(event)

    /** FR-DBT-010, BR-DBT-012: the lent debt just created is offered to the friend its counterparty is linked to. */
    fun offer(context: CommandContext, payload: CreateDebtPayload, kind: DebtKind, currency: String) {
        val db = context.db
        if (kind != DebtKind.LENT) throw CommandRejected(LinkedDebts.LINK_RULE, "lent_only")
        val friend = db.sql("select linked_user_id from app.counterparty where id = ?").param(payload.counterpartyId).query(UUID::class.java).list().firstOrNull()
            ?: throw CommandRejected("BR-SHR-003", "not_friend")
        val isFriend = db.sql("select app.is_friend(?)").param(friend).query(Boolean::class.java).single()
        LinkedDebts.checkFriend(isFriend, friend == context.userId).orReject()
        db.sql("insert into app.debt_link (id, lender_id, borrower_id, lender_debt_id, currency, amount_minor, due_date) values (?, ?, ?, ?, ?, ?, ?)")
            .params(payload.id, context.userId, friend, payload.id, currency, payload.amountMinor, payload.dueDate).update()
        publish(LinkedDebtNews(payload.id, friend, context.userId, "offered", payload.amountMinor, currency))
    }

    /** BR-DBT-014: either of them records a repayment of a linked debt; its amount changes by adjustments (DEC-142). */
    fun checkRecord(link: Link, action: DebtAction) {
        if (action == DebtAction.INCREASE) throw CommandRejected(LinkedDebts.CHANGE_RULE, "adjust")
        if (link.borrowerDebtId == null) throw CommandRejected(LinkedDebts.LINK_RULE, "pending")
    }

    /** BR-DBT-014, DEC-252: a repayment counts for both at once and waits for the person who did not record it. */
    fun repaid(db: JdbcClient, link: Link, recordId: UUID, amountMinor: Long) {
        val me = db.sql("select app.current_user_id()").query(UUID::class.java).single()
        val borrower = me == link.borrowerId
        db.sql("insert into app.debt_link_event (id, link_id, kind, author_id, amount_minor, ${if (borrower) "borrower_record_id" else "lender_record_id"}) values (?, ?, 'repayment', ?, ?, ?)")
            .params(UUID.randomUUID(), link.id, me, amountMinor, recordId).update()
        db.sql("select app.link_outstanding(?, ?, ?)").params(link.id, if (borrower) link.lenderDebtId else link.borrowerDebtId, -amountMinor).query { _, _ -> 0 }.list()
        publish(LinkedDebtNews(link.id, if (borrower) link.lenderId else link.borrowerId, me, if (borrower) "repaid" else "collected", amountMinor, link.currency))
    }
}

/**
 * FR-DBT-011, BR-DBT-013, DEC-143: the friend accepts the debt lent to them, into one of their accounts (in
 * any currency, converted with the rate they confirm), or declines it.
 */
@Component
class AnswerLinkedDebtHandler(private val ledger: TransactionLedger, private val movements: DebtMovements, private val links: LinkedDebtSupport) : CommandHandler {
    override val type = "AnswerLinkedDebt"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = ledger.payload(context, AnswerLinkPayload::class.java)
        val db = context.db
        val link = links.link(db, payload.linkId)
        if (link.borrowerId != context.userId) throw CommandRejected("BR-XCT-008", "not_found")
        LinkedDebts.checkAnswer(!link.accepted).orReject()
        if (!payload.accept) {
            db.sql("delete from app.debt_link where id = ?").param(link.id).update()
            links.publish(LinkedDebtDeclined(link.lenderId, link.lenderDebtId, link.borrowerId))
            return emptyMap()
        }
        val debtId = payload.debtId ?: throw CommandRejected("BR-XCT-008", "debt_id")
        val transactionId = payload.transactionId ?: throw CommandRejected("BR-XCT-008", "transaction_id")
        val accountId = payload.accountId ?: throw CommandRejected("BR-DBT-009", "account required")
        // DEC-143: the debt's currency becomes one of the friend's.
        db.sql("insert into app.user_currency (user_id, code) values (?, ?) on conflict do nothing").params(context.userId, link.currency).update()
        val counterparty = db.sql("select app.counterparty_for(?)").param(link.lenderId).query(UUID::class.java).single()
        val account = movements.lockAccount(db, accountId)
        val accountAmount = movements.accountAmount(link.currency, account, link.amountMinor, payload.accountAmountMinor)
        val delta = Debts.accountDelta(DebtKind.BORROWED, DebtMovement.CREATE, accountAmount)
        val balances = movements.record(context, transactionId, debtId, account, delta, counterparty, payload.note, emptyList(), movements.original(link.currency, account, link.amountMinor))
        db.sql(
            """
            insert into app.debt (id, user_id, kind, source, counterparty_id, account_id, currency, principal_minor, outstanding_minor, due_date, status, origin_transaction_id)
            values (?, ?, 'borrowed', ?, ?, ?, ?, ?, ?, ?, 'active', ?)
            """,
        ).params(debtId, context.userId, DebtSource.PERSON.code, counterparty, account.id, link.currency, link.amountMinor, link.amountMinor, link.dueDate, transactionId).update()
        db.sql("update app.debt_link set state = 'accepted', borrower_debt_id = ? where id = ?").params(debtId, link.id).update()
        links.publish(LinkedDebtNews(link.id, link.lenderId, context.userId, "accepted", link.amountMinor, link.currency))
        return movements.result(db, debtId, balances)
    }
}

/**
 * FR-DBT-012, BR-DBT-014, DEC-141, DEC-252: whoever did not record a repayment confirms it with the account where it arrived, or
 * the one it left, or rejects it.
 */
@Component
class AnswerLinkedRepaymentHandler(private val ledger: TransactionLedger, private val movements: DebtMovements, private val links: LinkedDebtSupport) : CommandHandler {
    override val type = "AnswerLinkedRepayment"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = ledger.payload(context, AnswerRepaymentPayload::class.java)
        val db = context.db
        data class Event(val link: UUID, val amount: Long, val pending: Boolean, val borrowerRecord: UUID?, val lenderRecord: UUID?)
        val event = db.sql("select link_id, amount_minor, state = 'pending', borrower_record_id, lender_record_id from app.debt_link_event where id = ? and kind = 'repayment' for update")
            .param(payload.eventId).query { rs, _ -> Event(rs.getObject(1, UUID::class.java), rs.getLong(2), rs.getBoolean(3), rs.getObject(4, UUID::class.java), rs.getObject(5, UUID::class.java)) }
            .list().firstOrNull() ?: throw CommandRejected("BR-XCT-008", "not_found")
        val link = links.link(db, event.link)
        val byLender = event.lenderRecord != null
        val lender = link.lenderId == context.userId
        if (byLender == lender) throw CommandRejected(LinkedDebts.REPAY_RULE, "own_repayment")
        LinkedDebts.checkRepaymentAnswer(event.pending).orReject()
        val mine = if (lender) link.lenderDebtId else link.borrowerDebtId!!
        if (payload.confirm) {
            val accountId = payload.accountId ?: throw CommandRejected("BR-DBT-009", "account required")
            val transactionId = payload.transactionId ?: throw CommandRejected("BR-XCT-008", "transaction_id")
            val recordId = payload.recordId ?: throw CommandRejected("BR-XCT-008", "record_id")
            val account = movements.lockAccount(db, accountId)
            val accountAmount = movements.accountAmount(link.currency, account, event.amount, payload.accountAmountMinor)
            val delta = Debts.accountDelta(if (lender) DebtKind.LENT else DebtKind.BORROWED, DebtMovement.REPAY, accountAmount)
            val counterparty = db.sql("select counterparty_id from app.debt where id = ?").param(mine).query(UUID::class.java).single()
            val balances = movements.record(context, transactionId, mine, account, delta, counterparty, null, emptyList(), movements.original(link.currency, account, event.amount))
            // The pending balance already counted it when the other person recorded it.
            db.sql("insert into app.debt_record (id, user_id, debt_id, action, account_id, amount_minor, account_amount_minor, transaction_id) values (?, ?, ?, 'repay', ?, ?, ?, ?)")
                .params(recordId, context.userId, mine, account.id, event.amount, accountAmount.takeIf { link.currency != account.currency }, transactionId).update()
            db.sql("update app.debt_link_event set state = 'confirmed', decided_at = now() where id = ?").param(payload.eventId).update()
            links.publish(LinkedDebtNews(link.id, if (lender) link.borrowerId else link.lenderId, context.userId, "confirmed", event.amount, link.currency))
            return movements.result(db, mine, balances)
        }
        db.sql("update app.debt_link_event set state = 'rejected', decided_at = now() where id = ?").param(payload.eventId).update()
        db.sql("select app.link_outstanding(?, ?, ?)").params(link.id, mine, event.amount).query { _, _ -> 0 }.list()
        links.publish(RepaymentRejected(if (lender) link.borrowerId else link.lenderId, (if (lender) event.borrowerRecord else event.lenderRecord)!!, context.userId))
        return emptyMap()
    }
}

/** FR-DBT-013, DEC-142: either person proposes an adjustment of the amount or a new due date; the currency never changes. */
@Component
class ProposeLinkedChangeHandler(private val ledger: TransactionLedger, private val movements: DebtMovements, private val links: LinkedDebtSupport) : CommandHandler {
    override val type = "ProposeLinkedChange"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = ledger.payload(context, ProposeLinkChangePayload::class.java)
        val db = context.db
        val link = links.link(db, payload.linkId)
        // Only its two people, once the friend accepted it.
        val mine = when (context.userId) {
            link.lenderId -> link.lenderDebtId
            link.borrowerId -> link.borrowerDebtId
            else -> null
        }?.takeIf { link.accepted } ?: throw CommandRejected("BR-XCT-008", "not_found")
        LinkedDebts.checkCurrencyChange(link.currency, payload.currency).orReject()
        val kind = LinkProposal.of(payload.kind) ?: throw CommandRejected(LinkedDebts.CHANGE_RULE, "kind")
        val debt = movements.lockDebt(db, mine)
        if (kind == LinkProposal.ADJUSTMENT) {
            LinkedDebts.adjust(debt.outstandingMinor, payload.amountMinor ?: 0).orReject()
        } else {
            Debts.extendDueDate(DueDates(debt.dueDate), payload.dueDate ?: throw CommandRejected("BR-DBT-005", "due_date"), movements.today(context.request.recordedAt, context.request.recordedZone)).orReject()
        }
        db.sql("insert into app.debt_link_event (id, link_id, kind, author_id, amount_minor, due_date) values (?, ?, ?, ?, ?, ?)")
            .params(payload.id, link.id, kind.code, context.userId, payload.amountMinor.takeIf { kind == LinkProposal.ADJUSTMENT }, payload.dueDate.takeIf { kind == LinkProposal.DUE_DATE })
            .update()
        val other = if (context.userId == link.lenderId) link.borrowerId else link.lenderId
        links.publish(LinkedDebtNews(link.id, other, context.userId, "proposed", payload.amountMinor, link.currency))
        return emptyMap()
    }
}

/** FR-DBT-013, BR-DBT-013: the other person accepts the change, which then applies to both, or declines it. */
@Component
class AnswerLinkedChangeHandler(private val ledger: TransactionLedger, private val movements: DebtMovements, private val links: LinkedDebtSupport) : CommandHandler {
    override val type = "AnswerLinkedChange"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = ledger.payload(context, AnswerLinkChangePayload::class.java)
        val db = context.db
        data class Event(val link: UUID, val kind: String, val author: UUID, val amount: Long?, val due: LocalDate?, val pending: Boolean)
        // A proposal of someone who deleted their profile reads as the user's own: nobody can answer it.
        val event = db.sql("select link_id, kind, coalesce(author_id, app.current_user_id()), amount_minor, due_date, state = 'pending' from app.debt_link_event where id = ? and kind <> 'repayment' for update")
            .param(payload.eventId).query { rs, _ ->
                Event(rs.getObject(1, UUID::class.java), rs.getString(2), rs.getObject(3, UUID::class.java), rs.getObject(4) as Long?, rs.getObject(5, LocalDate::class.java), rs.getBoolean(6))
            }.list().firstOrNull() ?: throw CommandRejected("BR-XCT-008", "not_found")
        val link = links.link(db, event.link)
        LinkedDebts.checkProposalAnswer(event.author == context.userId, event.pending).orReject()
        if (payload.accept) {
            if (event.kind == LinkProposal.ADJUSTMENT.code) {
                // DEC-142: checked again against both pending balances, which may have moved meanwhile.
                for (debtId in listOfNotNull(link.lenderDebtId, link.borrowerDebtId)) {
                    val outstanding = db.sql("select app.link_debt_outstanding(?, ?)").params(link.id, debtId).query(Long::class.java).single()
                    LinkedDebts.adjust(outstanding, event.amount!!).orReject()
                    db.sql("select app.link_outstanding(?, ?, ?)").params(link.id, debtId, event.amount).query { _, _ -> 0 }.list()
                }
                db.sql("select app.link_adjust_shared(?, ?)").params(link.id, event.amount).query { _, _ -> 0 }.list()
            } else {
                db.sql("select app.link_due_date(?, ?)").params(link.id, event.due).query { _, _ -> 0 }.list()
            }
        }
        db.sql("update app.debt_link_event set state = ?, decided_at = now() where id = ?").params(if (payload.accept) "accepted" else "declined", payload.eventId).update()
        links.publish(LinkedDebtNews(link.id, event.author, context.userId, if (payload.accept) "change_accepted" else "change_declined", event.amount, link.currency))
        return emptyMap()
    }
}

/**
 * Observer of linked debts (ADR-0029): the other person is told; and the steps that change the other
 * person's own accounts run in that person's transaction after commit: a declined debt (DEC-124) and a
 * rejected repayment (DEC-141).
 */
@Component
class LinkedDebtObserver(
    private val userTransaction: UserTransaction,
    private val notifier: Notifier,
    private val ledger: TransactionLedger,
    private val movements: DebtMovements,
) {
    private fun nameOf(db: JdbcClient, user: UUID): String? =
        db.sql("select first_name || ' ' || last_name from app.related_user(?)").param(user).query(String::class.java).list().firstOrNull()

    private fun tell(user: UUID, from: UUID, target: Target?, currency: String = "", text: (Reader, String, String) -> NotificationText) {
        userTransaction.runSeparately(user) { db ->
            val name = nameOf(db, from)
            if (name != null) notifier.notify(db, user, NotificationType.SHARING, target) { text(it, name, notifier.symbol(db, currency)) }
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun on(event: LinkedDebtNews) {
        tell(event.to, event.from, Target("debt_link", event.linkId), event.currency) { reader, name, symbol ->
            NotificationTexts.linkedDebt(reader, name, event.what, event.amountMinor?.let { reader.money(it, symbol, event.currency) })
        }
    }

    /** DEC-124: the lender's movement goes while it is the latest of its account; otherwise the debt stays theirs, unlinked. */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun on(event: LinkedDebtDeclined) {
        val kept = userTransaction.runSeparately(event.lenderId) { db ->
            val transactionId = db.sql("select origin_transaction_id from app.debt where id = ?").param(event.lenderDebtId).query(UUID::class.java).list().firstOrNull()
                ?: return@runSeparately false
            val old = ledger.currentDeltas(db, transactionId)
            val accounts = ledger.lockAccounts(db, old.keys)
            val latest = ledger.canGo(db, transactionId, accounts, old)
            if (latest) {
                val recordedAt = db.sql("select recorded_at from app.transaction where id = ?").param(transactionId).query(java.time.OffsetDateTime::class.java).single().toInstant()
                ledger.replaceEffects(db, event.lenderId, transactionId, recordedAt, accounts, old, emptyMap())
                db.sql("update app.transaction set deleted = true, deleted_at = now() where id = ?").param(transactionId).update()
                db.sql("delete from app.debt where id = ?").param(event.lenderDebtId).update()
            } else {
                db.sql("select app.unlink_debt(?)").param(event.lenderDebtId).query { _, _ -> 0 }.list()
            }
            !latest
        }
        tell(event.lenderId, event.borrowerId, null) { reader, name, _ -> NotificationTexts.linkedDebt(reader, name, if (kept == true) "declined_kept" else "declined", null) }
    }

    /** DEC-141, DEC-252: the repayment stops counting for whoever recorded it; its movement goes, or stays as a "Rejected repayment" of theirs. */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun on(event: RepaymentRejected) {
        val kept = userTransaction.runSeparately(event.authorId) { db ->
            data class Record(val debt: UUID, val transaction: UUID, val amount: Long)
            val record = db.sql("select debt_id, transaction_id, amount_minor from app.debt_record where id = ?").param(event.recordId)
                .query { rs, _ -> Record(rs.getObject(1, UUID::class.java), rs.getObject(2, UUID::class.java), rs.getLong(3)) }.list().firstOrNull()
                ?: return@runSeparately false
            val debt = movements.lockDebt(db, record.debt)
            val old = ledger.currentDeltas(db, record.transaction)
            val accounts = ledger.lockAccounts(db, old.keys)
            val latest = ledger.canGo(db, record.transaction, accounts, old)
            db.sql("delete from app.debt_record where id = ?").param(event.recordId).update()
            movements.save(db, debt.id, Debts.revertRecord(debt.state, DebtAction.REPAY, record.amount))
            if (latest) {
                val recordedAt = db.sql("select recorded_at from app.transaction where id = ?").param(record.transaction).query(java.time.OffsetDateTime::class.java).single().toInstant()
                ledger.replaceEffects(db, event.authorId, record.transaction, recordedAt, accounts, old, emptyMap())
                db.sql("update app.transaction set deleted = true, deleted_at = now() where id = ?").param(record.transaction).update()
            } else {
                db.sql("update app.transaction set origin = 'manual', origin_ref = null, rejected_repayment = true where id = ?").param(record.transaction).update()
            }
            !latest
        }
        tell(event.authorId, event.rejectedBy, null) { reader, name, _ -> NotificationTexts.linkedDebt(reader, name, if (kept == true) "rejected_kept" else "rejected", null) }
    }
}
