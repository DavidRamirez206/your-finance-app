package com.yourfinanceapp.backend.planned.application

import com.yourfinanceapp.backend.common.commands.CommandContext
import com.yourfinanceapp.backend.common.commands.CommandHandler
import com.yourfinanceapp.backend.common.commands.CommandRejected
import com.yourfinanceapp.backend.common.commands.orReject
import com.yourfinanceapp.backend.installments.application.InstallmentPlans
import com.yourfinanceapp.backend.joint.application.JointAccountWrites
import com.yourfinanceapp.backend.pockets.application.AccountIncome
import com.yourfinanceapp.backend.pockets.application.PocketIncome
import com.yourfinanceapp.backend.transactions.application.TransactionLedger
import com.yourfinanceapp.backend.transactions.application.TransactionPayload
import com.yourfinanceapp.rules.currency.Conversion
import com.yourfinanceapp.rules.interest.InstallmentPayment
import com.yourfinanceapp.rules.ledger.PaymentMethod
import com.yourfinanceapp.rules.ledger.TransactionOrigin
import com.yourfinanceapp.rules.ledger.TransactionType
import com.yourfinanceapp.rules.ledger.Transactions
import com.yourfinanceapp.rules.planned.PlannedConfirmation
import com.yourfinanceapp.rules.planned.SharedPlans
import java.util.UUID
import org.springframework.stereotype.Component

/**
 * The occurrence to confirm. For a planned payment: the id of the transaction and, optionally, the amount
 * in the account's currency; required when it differs from the planned currency (BR-PLN-010), with the
 * amount in that one in [originalAmountMinor] when the user adjusted it. For an installment: the account that pays, the ids of the two transactions and, when the paying account has
 * another currency, the amounts taken from it for the principal and for the interest.
 */
data class ConfirmOccurrencePayload(
    val occurrenceId: UUID,
    val transactionId: UUID? = null,
    val amountMinor: Long? = null,
    val originalAmountMinor: Long? = null,
    val payingAccountId: UUID? = null,
    val transferId: UUID? = null,
    val interestId: UUID? = null,
    /** BR-DBT-021: the expense of the insurance of a bank loan; required when its installment has it. */
    val insuranceId: UUID? = null,
    val paidPrincipalMinor: Long? = null,
    val paidInterestMinor: Long? = null,
    /** BR-PLN-018: how it is paid from the chosen [payingAccountId]; null as it was planned. */
    val paymentMethod: String? = null,
    /** BR-PLN-019: what reaches the destination of a planned transfer in another currency. */
    val destinationAmountMinor: Long? = null,
    /** BR-TRX-028: the debit card it is paid with; null as it was planned. */
    val debitCardId: UUID? = null,
)

/**
 * FR-PLN-005 for installments (BR-ACC-016): the principal is a transfer from the paying account to the
 * debt account and the interest an expense of the paying account in "Loans, interest". Both follow every
 * transaction rule (BR-PLN-007) and are recorded together or not at all.
 */
@Component
class ConfirmOccurrenceHandler(
    private val ledger: TransactionLedger,
    private val store: PlannedPaymentStore,
    private val joint: JointAccountWrites,
    private val debts: com.yourfinanceapp.backend.debts.application.DebtMovements,
    private val pockets: PocketIncome,
) : CommandHandler {
    override val type = "ConfirmOccurrence"

    private class Pending(val state: String, val principalMinor: Long, val interestMinor: Long, val insuranceMinor: Long, val planId: UUID, val debtAccountId: UUID, val planStatus: String, val debtId: UUID?)

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = ledger.payload(context, ConfirmOccurrencePayload::class.java)
        val paymentId = context.db.sql("select planned_payment_id from app.occurrence where id = ?").param(payload.occurrenceId)
            .query(UUID::class.java).list().firstOrNull() ?: throw CommandRejected("BR-XCT-008", "not_found")
        val payment = store.lockOwn(context.db, paymentId, context.userId)
        // DEC-126: the payment of a shared fixed expense has its own command, open to every member.
        if (payment.split != null) throw CommandRejected(SharedPlans.PAY_RULE, "shared")
        return if (payment.installmentPlanId == null) confirmPlanned(context, payload, payment) else confirmInstallment(context, payload)
    }

    /**
     * FR-PLN-005: records the planned income, expense or transfer now (BR-TRX-007), with every rule of a new
     * transaction (BR-PLN-007), origin "planned payment" (BR-TRX-015), and completes the horizon (ADR-0024). It is
     * charged to the planned account unless the user chose another one (BR-PLN-018).
     */
    private fun confirmPlanned(context: CommandContext, payload: ConfirmOccurrencePayload, payment: StoredPlanned): Map<String, Any?> {
        val db = context.db
        val transactionId = payload.transactionId ?: throw CommandRejected("BR-XCT-008", "transaction_id")
        val state = db.sql("select state from app.occurrence where id = ? for update").param(payload.occurrenceId).query(String::class.java).single()
        if (state != "pending") throw CommandRejected("FR-PLN-005", "not_pending")
        val recordedAt = context.request.recordedAt
        // BR-ACC-022: a planned payment charged to a joint account is confirmed online by the member who made it.
        val accountId = payload.payingAccountId ?: payment.accountId
        val transfer = payment.type == TransactionType.TRANSFER.code
        val involved = listOfNotNull(accountId, payment.destinationAccountId).distinct()
        com.yourfinanceapp.backend.accounts.application.EnabledAccounts.require(db, involved)
        val accounts = ledger.lockAccounts(db, involved, context.online)
        joint.requireAccount(context, accounts.keys)
        val account = accounts[accountId] ?: throw CommandRejected("BR-XCT-008", "not_found")
        if (accountId != payment.accountId) PlannedConfirmation.checkAccount(payment.cardId != null, transfer, account.type).orReject()
        val planned = payload.originalAmountMinor ?: payment.amountMinor
        val amount = PlannedConfirmation.amount(account.currency == payment.currency, planned, payload.amountMinor).orReject()
        val prepared = ledger.prepare(
            db,
            TransactionPayload(
                id = transactionId, type = payment.type, amountMinor = amount.paidMinor, accountId = accountId.takeUnless { transfer },
                sourceAccountId = accountId.takeIf { transfer }, destinationAccountId = payment.destinationAccountId, destinationAmountMinor = payload.destinationAmountMinor,
                categoryId = payment.categoryId, note = PlannedConfirmation.note(payment.name, payment.description),
                tagIds = payment.tagIds, counterpartyId = payment.counterpartyId, paymentMethod = payload.paymentMethod ?: payment.paymentMethod,
                debitCardId = payload.debitCardId ?: payment.debitCardId,
                // BR-PLN-010, BR-TRX-027: paid in the account's currency, it keeps the amount in the planned one.
                originalAmountMinor = planned.takeUnless { transfer }, originalCurrency = payment.currency.takeUnless { transfer },
            ),
            accounts,
        )
        ledger.requireNotBeforeLatest(db, prepared.deltas.keys, recordedAt)
        ledger.insert(db, context.userId, prepared, recordedAt, context.request.recordedZone, context.receivedAt, TransactionOrigin.PLANNED_PAYMENT, payload.occurrenceId)
        // BR-ACC-013: a planned transfer out of a credit card is a cash advance too.
        ledger.replacePlan(db, context.userId, prepared, recordedAt, context.request.recordedZone)
        ledger.replaceTags(db, context.userId, transactionId, prepared.draft.tagIds)
        val shared = pockets.share(db, context.userId, transactionId, recordedAt, accounts, before = null, after = AccountIncome.of(prepared.type, accountId, amount.paidMinor))
        val balances = ledger.replaceEffects(db, context.userId, transactionId, recordedAt, shared, emptyMap(), prepared.deltas)
        db.sql("update app.occurrence set state = 'confirmed', transaction_id = ?, effective_rate = ? where id = ?")
            .params(transactionId, amount.effectiveRate, payload.occurrenceId).update()
        store.extend(db, context.userId, payment, store.today(context))
        if (context.online) joint.recorded(db, context.userId, transactionId)
        return mapOf(
            "transactionId" to transactionId,
            "balances" to balances.map { (accountId, balance) -> mapOf("accountId" to accountId, "balanceMinor" to balance) },
        )
    }

    /**
     * DEC-172, BR-DBT-015: the principal is a repayment of the bank loan from the paying account, recorded as a
     * debt record; the interest an expense in "Loans, interest" and its insurance another one in "Insurance" (BR-DBT-021).
     * All or none.
     */
    private fun confirmLoanInstallment(context: CommandContext, payload: ConfirmOccurrencePayload, occurrence: Pending, payingAccountId: UUID, recordId: UUID, interestId: UUID): Map<String, Any?> {
        val db = context.db
        val debtId = occurrence.debtId!!
        val debt = debts.lockDebt(db, debtId)
        val next = com.yourfinanceapp.rules.debt.Debts.applyRecord(debt.state, com.yourfinanceapp.rules.debt.DebtAction.REPAY, occurrence.principalMinor).orReject()
        val paying = debts.lockAccount(db, payingAccountId)
        // A bank loan is in its account's currency: the paying account must be in it too.
        if (paying.currency != debt.currency) throw CommandRejected("BR-DBT-003", "currency")
        val counterparty = db.sql("select counterparty_id from app.debt where id = ?").param(debtId).query(UUID::class.java).list().firstOrNull()
        val balances = linkedMapOf<UUID, Long>()
        balances += debts.record(context, recordId, debtId, paying, -occurrence.principalMinor, counterparty, null, emptyList())
        db.sql("insert into app.debt_record (id, user_id, debt_id, action, account_id, amount_minor, account_amount_minor, transaction_id, created_at) values (?, ?, ?, 'repay', ?, ?, null, ?, ?)")
            .params(recordId, context.userId, debtId, paying.id, occurrence.principalMinor, recordId, java.sql.Timestamp.from(context.request.recordedAt)).update()
        debts.save(db, debtId, next)
        fun charge(id: UUID, amountMinor: Long, categoryKey: String) {
            // Read again: what was recorded before changed the balance and the sequence of the paying account.
            val accounts = ledger.lockAccounts(db, listOf(payingAccountId), context.online)
            val methods = Transactions.paymentMethods(TransactionType.EXPENSE, accounts.getValue(payingAccountId).type)
            val method = methods.firstOrNull { it == PaymentMethod.BANK_TRANSFER } ?: methods.first()
            val category = db.sql("select id from app.category where default_key = ?").param(categoryKey)
                .query(UUID::class.java).list().firstOrNull() ?: throw CommandRejected("BR-XCT-008", "not_found")
            val expense = ledger.prepare(
                db,
                TransactionPayload(id = id, type = TransactionType.EXPENSE.code, amountMinor = amountMinor, accountId = payingAccountId, categoryId = category, paymentMethod = method.code),
                accounts,
            )
            ledger.insert(db, context.userId, expense, context.request.recordedAt, context.request.recordedZone, context.receivedAt, TransactionOrigin.INSTALLMENT, payload.occurrenceId)
            balances += ledger.replaceEffects(db, context.userId, id, context.request.recordedAt, accounts, emptyMap(), expense.deltas)
        }
        if (occurrence.interestMinor > 0) charge(interestId, occurrence.interestMinor, InstallmentPlans.INTEREST_CATEGORY)
        if (occurrence.insuranceMinor > 0) charge(payload.insuranceId ?: throw CommandRejected("BR-XCT-008", "insurance_id"), occurrence.insuranceMinor, InstallmentPlans.INSURANCE_CATEGORY)
        db.sql("update app.occurrence set state = 'confirmed', transaction_id = ? where id = ?").params(recordId, payload.occurrenceId).update()
        db.sql(
            """
            update app.installment_plan set status = 'completed' where id = ? and not exists (
              select 1 from app.occurrence o join app.planned_payment pp on pp.id = o.planned_payment_id
              where pp.installment_plan_id = ? and o.state = 'pending')
            """,
        ).params(occurrence.planId, occurrence.planId).update()
        return mapOf(
            "transferId" to recordId,
            "interestId" to interestId.takeIf { occurrence.interestMinor > 0 },
            "balances" to balances.map { (accountId, balance) -> mapOf("accountId" to accountId, "balanceMinor" to balance) },
        )
    }

    private fun confirmInstallment(context: CommandContext, payload: ConfirmOccurrencePayload): Map<String, Any?> {
        val db = context.db
        val payingAccountId = payload.payingAccountId ?: throw CommandRejected("BR-ACC-016", "paying_account")
        com.yourfinanceapp.backend.accounts.application.EnabledAccounts.require(db, listOf(payingAccountId))
        val transferId = payload.transferId ?: throw CommandRejected("BR-XCT-008", "transfer_id")
        val interestId = payload.interestId ?: throw CommandRejected("BR-XCT-008", "interest_id")
        val occurrence = db.sql(
            """
            select o.state, o.principal_minor, o.interest_minor, p.id, p.account_id, p.status, p.debt_id, o.insurance_minor
            from app.occurrence o
            join app.planned_payment pp on pp.id = o.planned_payment_id
            join app.installment_plan p on p.id = pp.installment_plan_id
            where o.id = ? for update of o
            """,
        ).param(payload.occurrenceId).query { rs, _ ->
            Pending(rs.getString(1), rs.getLong(2), rs.getLong(3), rs.getLong(8), rs.getObject(4, UUID::class.java), rs.getObject(5, UUID::class.java), rs.getString(6), rs.getObject(7, UUID::class.java))
        }.list().firstOrNull() ?: throw CommandRejected("BR-XCT-008", "not_found")
        if (occurrence.state != "pending" || occurrence.planStatus != "active") throw CommandRejected("FR-PLN-005", "not_pending")

        val recordedAt = context.request.recordedAt
        val zone = context.request.recordedZone
        val balances = linkedMapOf<UUID, Long>()

        // DEC-172: an installment of a bank loan repays the loan (a debt record) and pays its interest.
        if (occurrence.debtId != null) return confirmLoanInstallment(context, payload, occurrence, payingAccountId, transferId, interestId)

        var accounts = ledger.lockAccounts(db, listOf(payingAccountId, occurrence.debtAccountId), context.online)
        joint.requireAccount(context, accounts.keys)
        val paying = accounts.getValue(payingAccountId)
        // BR-PLN-010: in another currency the device sends the converted amounts, as in a transfer between currencies.
        val debtCurrency = accounts.getValue(occurrence.debtAccountId).currency
        val sameCurrency = paying.currency == debtCurrency
        val paid = InstallmentPayment.amounts(sameCurrency, occurrence.principalMinor, occurrence.interestMinor, payload.paidPrincipalMinor, payload.paidInterestMinor).orReject()

        // BR-ACC-029: after paying everything ahead, only interest that was waiting can be left, and no debt moves.
        val repays = occurrence.principalMinor > 0
        ledger.requireNotBeforeLatest(db, if (repays) accounts.keys else listOf(payingAccountId), recordedAt)
        if (repays) {
            val transfer = ledger.prepare(
                db,
                TransactionPayload(
                    id = transferId, type = TransactionType.TRANSFER.code, amountMinor = paid.principalMinor,
                    sourceAccountId = payingAccountId, destinationAccountId = occurrence.debtAccountId,
                    destinationAmountMinor = occurrence.principalMinor.takeIf { !sameCurrency },
                    paymentMethod = PaymentMethod.BANK_TRANSFER.code,
                ),
                accounts,
            )
            ledger.insert(db, context.userId, transfer, recordedAt, zone, context.receivedAt, TransactionOrigin.INSTALLMENT, payload.occurrenceId)
            balances += ledger.replaceEffects(db, context.userId, transferId, recordedAt, accounts, emptyMap(), transfer.deltas)
        }

        if (occurrence.interestMinor > 0) {
            // Read again: the transfer changed the balance and the sequence of the paying account.
            accounts = ledger.lockAccounts(db, listOf(payingAccountId), context.online)
            val methods = Transactions.paymentMethods(TransactionType.EXPENSE, paying.type)
            val method = methods.firstOrNull { it == PaymentMethod.BANK_TRANSFER } ?: methods.first()
            val category = db.sql("select id from app.category where default_key = ?").param(InstallmentPlans.INTEREST_CATEGORY)
                .query(UUID::class.java).list().firstOrNull() ?: throw CommandRejected("BR-XCT-008", "not_found")
            val interest = ledger.prepare(
                db,
                TransactionPayload(
                    id = interestId, type = TransactionType.EXPENSE.code, amountMinor = paid.interestMinor,
                    accountId = payingAccountId, categoryId = category, paymentMethod = method.code,
                    originalAmountMinor = occurrence.interestMinor, originalCurrency = debtCurrency,
                ),
                accounts,
            )
            ledger.insert(db, context.userId, interest, recordedAt, zone, context.receivedAt, TransactionOrigin.INSTALLMENT, payload.occurrenceId)
            balances += ledger.replaceEffects(db, context.userId, interestId, recordedAt, accounts, emptyMap(), interest.deltas)
        }

        // BR-PLN-010: the rate of the interest paid in another currency; the transfer keeps its own.
        val interestRate = if (!sameCurrency && paid.interestMinor > 0) Conversion.effectiveRate(paid.interestMinor, occurrence.interestMinor) else null
        db.sql("update app.occurrence set state = 'confirmed', transaction_id = ?, effective_rate = ? where id = ?").params(if (repays) transferId else interestId, interestRate, payload.occurrenceId).update()
        // The plan ends with its last installment.
        db.sql(
            """
            update app.installment_plan set status = 'completed' where id = ? and not exists (
              select 1 from app.occurrence o join app.planned_payment pp on pp.id = o.planned_payment_id
              where pp.installment_plan_id = ? and o.state = 'pending')
            """,
        ).params(occurrence.planId, occurrence.planId).update()
        if (context.online) {
            if (repays) joint.recorded(db, context.userId, transferId)
            if (occurrence.interestMinor > 0) joint.recorded(db, context.userId, interestId)
        }
        return mapOf(
            "transferId" to transferId.takeIf { repays },
            "interestId" to interestId.takeIf { occurrence.interestMinor > 0 },
            "balances" to balances.map { (accountId, balance) -> mapOf("accountId" to accountId, "balanceMinor" to balance) },
        )
    }
}
