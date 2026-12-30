package com.yourfinanceapp.backend.transactions.application

import com.yourfinanceapp.backend.groups.application.SharedParts
import com.yourfinanceapp.backend.common.commands.CommandContext
import com.yourfinanceapp.backend.common.commands.CommandHandler
import com.yourfinanceapp.backend.common.commands.CommandRejected
import com.yourfinanceapp.backend.common.commands.orReject
import com.yourfinanceapp.backend.common.commands.orRejectWithReason
import com.yourfinanceapp.backend.installments.application.InstallmentPlans
import com.yourfinanceapp.backend.joint.application.JointAccountWrites
import com.yourfinanceapp.backend.pockets.application.AccountIncome
import com.yourfinanceapp.backend.pockets.application.PocketIncome
import com.yourfinanceapp.rules.group.SharedExpenses
import com.yourfinanceapp.rules.ledger.OccurredOn
import com.yourfinanceapp.rules.ledger.Refunds
import com.yourfinanceapp.rules.ledger.TransactionOrigin
import com.yourfinanceapp.rules.ledger.TransactionType
import com.yourfinanceapp.rules.ledger.Transactions
import java.time.ZoneOffset
import java.util.UUID
import org.springframework.stereotype.Component

private fun TransactionPayload.accountIds(): List<UUID> = listOfNotNull(accountId, sourceAccountId, destinationAccountId)

private fun result(db: org.springframework.jdbc.core.simple.JdbcClient, id: UUID, balances: Map<UUID, Long>): Map<String, Any?> = mapOf(
    "version" to db.sql("select version from app.transaction where id = ?").param(id).query(Long::class.java).single(),
    "balances" to balances.map { (accountId, balance) -> mapOf("accountId" to accountId, "balanceMinor" to balance) },
)

/**
 * Transactions created by other features (debts, planned payments, installments) are changed through
 * the commands of those features, which keep their own records in step.
 */
/** Manual transactions and those of confirmed planned payments, which follow the same rules (BR-TRX-015). */
private fun requireManual(transaction: StoredTransaction) {
    if (transaction.origin != TransactionOrigin.MANUAL.code && transaction.origin != TransactionOrigin.PLANNED_PAYMENT.code) {
        throw CommandRejected("BR-XCT-008", "derived")
    }
}

/** What the stored transaction put in its account as an income, whose effect was [deltas]; null when it is not one. */
private fun StoredTransaction.income(deltas: Map<UUID, Long>): AccountIncome? = deltas.entries.singleOrNull()?.let { (account, delta) -> AccountIncome.of(type, account, delta) }

/** FR-TRX-001 to FR-TRX-003, FR-TRX-028, FR-TRX-029: records an income, an expense, a transfer or a cash advance. */
@Component
class RecordTransactionHandler(private val ledger: TransactionLedger, private val joint: JointAccountWrites, private val pockets: PocketIncome) : CommandHandler {
    override val type = "RecordTransaction"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = ledger.payload(context, TransactionPayload::class.java)
        val db = context.db
        val accounts = ledger.lockAccounts(db, payload.accountIds(), context.online)
        joint.requireAccount(context, accounts.keys)
        // DEC-177: a disabled account takes no new transactions.
        com.yourfinanceapp.backend.accounts.application.EnabledAccounts.require(db, payload.accountIds())
        val prepared = ledger.prepare(db, payload, accounts)
        val draft = prepared.draft
        val recordedAt = context.request.recordedAt
        val zone = context.request.recordedZone
        ledger.requireNotBeforeLatest(db, prepared.deltas.keys, recordedAt)

        ledger.insert(db, context.userId, prepared, recordedAt, zone, context.receivedAt)
        // BR-ACC-035: before the balance is checked, so it is checked against what the pockets hold then.
        val shared = pockets.share(db, context.userId, payload.id, recordedAt, accounts, before = null, after = AccountIncome.of(draft.type, payload.accountId, draft.amountMinor))
        val balances = ledger.replaceEffects(db, context.userId, payload.id, recordedAt, shared, emptyMap(), prepared.deltas)
        ledger.replaceTags(db, context.userId, payload.id, draft.tagIds)
        ledger.replaceOperatingCosts(db, context.userId, payload.id, draft.operatingCosts)
        ledger.replacePlan(db, context.userId, prepared, OccurredOn.instant(payload.occurredOn, recordedAt, zone), zone)
        if (context.online) joint.recorded(db, context.userId, payload.id)
        return result(db, payload.id, balances)
    }
}

/** FR-TRX-025: changes any field of a transaction that is the latest of every account it affects, except its time. */
@Component
class EditTransactionHandler(
    private val ledger: TransactionLedger,
    private val joint: JointAccountWrites,
    private val parts: SharedParts,
    private val pockets: PocketIncome,
    private val plans: InstallmentPlans,
) : CommandHandler {
    override val type = "EditTransaction"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = ledger.payload(context, TransactionPayload::class.java)
        val db = context.db
        val stored = ledger.lockTransaction(db, payload.id)
        requireManual(stored)
        val old = ledger.currentDeltas(db, payload.id)
        val accounts = ledger.lockAccounts(db, old.keys + payload.accountIds(), context.online)
        // The joint account can be the one it leaves or the one it moves to.
        joint.requireAccount(context, accounts.keys)
        ledger.requireLatest(db, payload.id, old.keys)
        val prepared = ledger.prepare(db, payload, accounts)
        com.yourfinanceapp.backend.accounts.application.EnabledAccounts.require(db, prepared.deltas.keys - old.keys)
        (prepared.deltas.keys - old.keys).forEach { ledger.requireLatestIn(db, it, stored.recordedAt) }
        val draft = prepared.draft
        val transfer = draft.type == TransactionType.TRANSFER
        // BR-GRP-006: what others owe of it, or were asked for, still fits in it.
        parts.of(db, payload.id).takeIf { it > 0 }?.let { others ->
            val same = draft.type == TransactionType.EXPENSE && prepared.currency == ledger.currencyOf(db, payload.id)
            if (same) SharedExpenses.checkFits(draft.amountMinor, others).orRejectWithReason() else SharedExpenses.checkRemove(others).orRejectWithReason()
        }

        val shared = pockets.share(
            db, context.userId, payload.id, context.request.recordedAt, accounts, before = stored.income(old), after = AccountIncome.of(draft.type, payload.accountId, draft.amountMinor),
        )
        val balances = ledger.replaceEffects(db, context.userId, payload.id, stored.recordedAt, shared, old, prepared.deltas)
        // BR-TRX-007: the recorded time never changes; the day it happened may (BR-TRX-030).
        val day = OccurredOn.check(payload.occurredOn, stored.recordedAt, stored.recordedZone).orRejectWithReason()
        val happenedAt = OccurredOn.instant(day, stored.recordedAt, stored.recordedZone)
        val card = db.sql("select debit_card_id from app.transaction where id = ? and account_id = ? and debit_card_id is not null").params(payload.id, payload.accountId).query(UUID::class.java).list().firstOrNull()
        val samePlan = ledger.keepsPlan(db, prepared, day)
        db.sql(
            """
            update app.transaction set type = ?, amount_minor = ?, currency = ?, account_id = ?, source_account_id = ?,
              destination_account_id = ?, destination_amount_minor = ?, effective_rate = ?, category_id = ?, note = ?,
              counterparty_id = ?, payment_method = ?, warranty_months = ?, warranty_product = ?, gross_amount_minor = ?,
              installments = ?, original_amount_minor = ?, original_currency = ?, local_rate = ?, occurred_on = ?, interest_free = ?, interest_in_one = ?, debit_card_id = ?
            where id = ?
            """,
        ).params(
            draft.type.code, draft.amountMinor, prepared.currency, if (transfer) null else payload.accountId,
            if (transfer) payload.sourceAccountId else null, if (transfer) payload.destinationAccountId else null,
            draft.destinationAmountMinor, ledger.effectiveRate(prepared), payload.categoryId, draft.note, payload.counterpartyId,
            draft.paymentMethod!!.code, draft.warrantyMonths, prepared.warrantyProduct, draft.grossAmountMinor, draft.installments,
            draft.original?.amountMinor, draft.original?.currency, ledger.localRate(db, context.userId, prepared, happenedAt),
            day, draft.interestFree, draft.interestInOne,
            ledger.debitCard(db, payload.debitCardId, payload.accountId, draft.paymentMethod, kept = card), payload.id,
        ).update()
        ledger.replaceTags(db, context.userId, payload.id, draft.tagIds)
        ledger.replaceOperatingCosts(db, context.userId, payload.id, draft.operatingCosts)
        if (samePlan) plans.rename(db, payload.id, plans.name(db, prepared.mainAccount.id, draft.note, payload.categoryId))
        else ledger.replacePlan(db, context.userId, prepared, happenedAt, stored.recordedZone)
        return result(db, payload.id, balances)
    }
}

/** FR-TRX-026: note, category and tags of any transaction; balances never change. */
@Component
class ReclassifyTransactionHandler(
    private val ledger: TransactionLedger,
    private val plans: InstallmentPlans,
    private val joint: JointAccountWrites,
) : CommandHandler {
    override val type = "ReclassifyTransaction"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = ledger.payload(context, ReclassifyPayload::class.java)
        val db = context.db
        val stored = ledger.lockTransaction(db, payload.id)
        // BR-TRX-031: what came back is described by its expense.
        if (TransactionOrigin.fromCode(stored.origin).givesBack) throw CommandRejected(Refunds.RULE, "follows")
        ledger.requireOnlineFor(db, payload.id, context.online)
        context.jointAccountId?.let { joint.requireAccount(context, ledger.currentDeltas(db, payload.id).keys) }
        ledger.requireTags(db, payload.tagIds)
        val (note, tags) = Transactions.checkReclassification(
            stored.type, ledger.categoryType(db, payload.categoryId, stored.type), payload.note, payload.tagIds.map(UUID::toString),
            TransactionOrigin.fromCode(stored.origin),
        ).orReject()
        db.sql("update app.transaction set note = ?, category_id = ? where id = ?").params(note, payload.categoryId, payload.id).update()
        db.sql("update app.transaction set note = ?, category_id = ? where origin in ('refund', 'cashback') and origin_ref = ? and not deleted").params(note, payload.categoryId, payload.id).update()
        ledger.replaceTags(db, context.userId, payload.id, tags)
        // BR-PLN-014: the planned payment of the purchase's plan is named after its note or category.
        ledger.mainAccountId(db, payload.id)?.let { plans.rename(db, payload.id, plans.name(db, it, note, payload.categoryId)) }
        return result(db, payload.id, emptyMap())
    }
}

/** FR-TRX-027: soft-deletes a transaction that is the latest of every account it affects. */
@Component
class DeleteTransactionHandler(
    private val ledger: TransactionLedger,
    private val plans: InstallmentPlans,
    private val joint: JointAccountWrites,
    private val debts: com.yourfinanceapp.backend.debts.application.DebtMovements,
    private val pockets: PocketIncome,
) : CommandHandler {
    override val type = "DeleteTransaction"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val id = ledger.payload(context, TransactionIdPayload::class.java).id
        val db = context.db
        val stored = ledger.lockTransaction(db, id)
        if (stored.origin == TransactionOrigin.INSTALLMENT.code) {
            val prepaid = db.sql("select prepaid_plan is not null from app.transaction where id = ?").param(id).query(Boolean::class.java).single()
            return if (prepaid) deletePrepayment(context, id, stored.recordedAt) else deleteInstallment(context, id)
        }
        if (stored.origin == TransactionOrigin.CARD_CASHBACK.code) return deletePrepayment(context, id, stored.recordedAt)
        if (TransactionOrigin.fromCode(stored.origin).givesBack) return deletePrepayment(context, id, stored.recordedAt).also {
            db.sql("update app.transaction e set refunded_minor = e.refunded_minor - r.amount_minor from app.transaction r where r.id = ? and e.id = r.origin_ref").param(id).update()
        }
        requireManual(stored)
        val old = ledger.currentDeltas(db, id)
        val accounts = ledger.lockAccounts(db, old.keys, context.online)
        joint.requireAccount(context, old.keys)
        ledger.requireLatest(db, id, old.keys)
        SharedExpenses.checkRemove(db.sql("select app.shared_with_others(?)").param(id).query(Long::class.java).single()).orRejectWithReason()
        // Deleting an income or the incoming side of a transfer is checked too (BR-TRX-008).
        val shared = pockets.share(db, context.userId, id, context.request.recordedAt, accounts, before = stored.income(old), after = null)
        val balances = ledger.replaceEffects(db, context.userId, id, stored.recordedAt, shared, old, emptyMap())
        db.sql("update app.transaction set deleted = true, deleted_at = ? where id = ?")
            .params(context.receivedAt.atOffset(ZoneOffset.UTC), id).update()
        // FR-ACC-014 A2: the plan of a deleted purchase or cash advance is cancelled.
        plans.cancelForOrigin(db, id)
        // FR-PLN-005: the occurrence it confirmed is pending again.
        if (stored.origin == TransactionOrigin.PLANNED_PAYMENT.code) {
            db.sql("update app.occurrence set state = 'pending', transaction_id = null, effective_rate = null where transaction_id = ?").param(id).update()
            // DEC-126, DEC-144: a member's payment of a shared fixed expense, or their confirmed share, is undone too.
            db.sql("select app.reopen_shared_occurrence(?)").param(id).query { _, _ -> 0 }.list()
            db.sql("delete from app.share_payment where transaction_id = ?").param(id).update()
        }
        return result(db, id, balances)
    }

    /** BR-ACC-029, BR-TRX-031, BR-TRX-034: deleting a payment ahead, a refund or the cashback of a card, while it is the latest of its accounts, returns the installments it replaced. */
    private fun deletePrepayment(context: CommandContext, id: UUID, recordedAt: java.time.Instant): Map<String, Any?> {
        val db = context.db
        val old = ledger.currentDeltas(db, id)
        val accounts = ledger.lockAccounts(db, old.keys, context.online)
        joint.requireAccount(context, old.keys)
        ledger.requireLatest(db, id, old.keys)
        val balances = ledger.replaceEffects(db, context.userId, id, recordedAt, accounts, old, emptyMap())
        db.sql("update app.transaction set deleted = true, deleted_at = ? where id = ?").params(context.receivedAt.atOffset(ZoneOffset.UTC), id).update()
        plans.restorePrepaid(db, context.userId, id)
        return result(db, id, balances)
    }

    /**
     * BR-PLN-013: the principal, the interest and the insurance of a confirmed installment are deleted
     * together, the repayment of a bank loan with them, when together they are the latest of every account they affect; the occurrence is pending again.
     */
    private fun deleteInstallment(context: CommandContext, id: UUID): Map<String, Any?> {
        val db = context.db
        val occurrenceId = db.sql("select origin_ref from app.transaction where id = ?").param(id).query(UUID::class.java).single()
        db.sql("select id from app.occurrence where id = ? for update").param(occurrenceId).query(UUID::class.java).list()
        // In the order they were recorded: the principal, then the interest and the insurance.
        val pair = db.sql(
            """
            select t.id from app.transaction t
            where not t.deleted and ((t.origin = 'installment' and t.origin_ref = ?) or t.id = (select o.transaction_id from app.occurrence o where o.id = ?))
            order by t.type desc, (select min(e.sequence) from app.account_entry e where e.transaction_id = t.id) for update
            """,
        ).params(occurrenceId, occurrenceId).query(UUID::class.java).list()
        val deltas = pair.associateWith { ledger.currentDeltas(db, it) }
        val accountIds = deltas.values.flatMap { it.keys }.toSet()
        ledger.lockAccounts(db, accountIds, context.online)
        joint.requireAccount(context, accountIds)
        ledger.requireLatestTogether(db, pair.toSet(), accountIds)

        val balances = linkedMapOf<UUID, Long>()
        for (transactionId in pair.reversed()) {
            val old = deltas.getValue(transactionId)
            // Read again: the previous deletion changed the balance of the paying account.
            val accounts = ledger.lockAccounts(db, old.keys, context.online)
            val recordedAt = ledger.lockTransaction(db, transactionId).recordedAt
            balances += ledger.replaceEffects(db, context.userId, transactionId, recordedAt, accounts, old, emptyMap())
            db.sql("update app.transaction set deleted = true, deleted_at = ? where id = ?")
                .params(context.receivedAt.atOffset(ZoneOffset.UTC), transactionId).update()
            debts.revertRecordOf(db, transactionId)
        }
        db.sql("update app.occurrence set state = 'pending', transaction_id = null, effective_rate = null where id = ?").param(occurrenceId).update()
        db.sql(
            """
            update app.installment_plan set status = 'active' where status = 'completed' and id =
              (select pp.installment_plan_id from app.occurrence o join app.planned_payment pp on pp.id = o.planned_payment_id where o.id = ?)
            """,
        ).param(occurrenceId).update()
        return mapOf(
            "deleted" to pair,
            "balances" to balances.map { (accountId, balance) -> mapOf("accountId" to accountId, "balanceMinor" to balance) },
        )
    }
}
