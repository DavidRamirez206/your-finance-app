package com.yourfinanceapp.backend.installments

import com.yourfinanceapp.backend.commands.CommandContext
import com.yourfinanceapp.backend.commands.CommandHandler
import com.yourfinanceapp.backend.commands.CommandRejected
import com.yourfinanceapp.backend.commands.orReject
import com.yourfinanceapp.rules.interest.InstallmentPayment
import com.yourfinanceapp.backend.transactions.application.TransactionLedger
import com.yourfinanceapp.backend.transactions.application.TransactionPayload
import com.yourfinanceapp.rules.ledger.PaymentMethod
import com.yourfinanceapp.rules.ledger.TransactionOrigin
import com.yourfinanceapp.rules.ledger.TransactionType
import com.yourfinanceapp.rules.ledger.Transactions
import org.springframework.stereotype.Component
import java.util.UUID

/**
 * The occurrence to confirm, the account that pays and the ids the device gave to the two transactions.
 * When the paying account has another currency, the amounts taken from it for the principal and for the
 * interest, in its currency (BR-PLN-010).
 */
data class ConfirmOccurrencePayload(
    val occurrenceId: UUID,
    val payingAccountId: UUID,
    val transferId: UUID,
    val interestId: UUID,
    val paidPrincipalMinor: Long? = null,
    val paidInterestMinor: Long? = null,
)

/**
 * FR-PLN-005 for installments (BR-ACC-016): the principal is a transfer from the paying account to the
 * debt account and the interest an expense of the paying account in "Loans, interest". Both follow every
 * transaction rule (BR-PLN-007) and are recorded together or not at all.
 */
@Component
class ConfirmOccurrenceHandler(private val ledger: TransactionLedger) : CommandHandler {
    override val type = "ConfirmOccurrence"

    private class Pending(val state: String, val principalMinor: Long, val interestMinor: Long, val planId: UUID, val debtAccountId: UUID, val planStatus: String)

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = ledger.payload(context, ConfirmOccurrencePayload::class.java)
        val db = context.db
        val occurrence = db.sql(
            """
            select o.state, o.principal_minor, o.interest_minor, p.id, p.account_id, p.status
            from app.occurrence o
            join app.planned_payment pp on pp.id = o.planned_payment_id
            join app.installment_plan p on p.id = pp.installment_plan_id
            where o.id = ? for update of o
            """,
        ).param(payload.occurrenceId).query { rs, _ ->
            Pending(rs.getString(1), rs.getLong(2), rs.getLong(3), rs.getObject(4, UUID::class.java), rs.getObject(5, UUID::class.java), rs.getString(6))
        }.list().firstOrNull() ?: throw CommandRejected("BR-XCT-008", "not_found")
        if (occurrence.state != "pending" || occurrence.planStatus != "active") throw CommandRejected("FR-PLN-005", "not_pending")

        val recordedAt = context.request.recordedAt
        val zone = context.request.recordedZone
        val balances = linkedMapOf<UUID, Long>()

        var accounts = ledger.lockAccounts(db, listOf(payload.payingAccountId, occurrence.debtAccountId))
        val paying = accounts.getValue(payload.payingAccountId)
        // BR-PLN-010: in another currency the device sends the converted amounts, as in a transfer between currencies.
        val sameCurrency = paying.currency == accounts.getValue(occurrence.debtAccountId).currency
        val paid = InstallmentPayment.amounts(sameCurrency, occurrence.principalMinor, occurrence.interestMinor, payload.paidPrincipalMinor, payload.paidInterestMinor).orReject()

        val transfer = ledger.prepare(
            db,
            TransactionPayload(
                id = payload.transferId, type = TransactionType.TRANSFER.code, amountMinor = paid.principalMinor,
                sourceAccountId = payload.payingAccountId, destinationAccountId = occurrence.debtAccountId,
                destinationAmountMinor = occurrence.principalMinor.takeIf { !sameCurrency },
                paymentMethod = PaymentMethod.BANK_TRANSFER.code,
            ),
            accounts,
        )
        ledger.requireNotBeforeLatest(db, transfer.deltas.keys, recordedAt)
        ledger.insert(db, context.userId, transfer, recordedAt, zone, context.receivedAt, TransactionOrigin.INSTALLMENT, payload.occurrenceId)
        balances += ledger.replaceEffects(db, context.userId, payload.transferId, recordedAt, accounts, emptyMap(), transfer.deltas)

        if (occurrence.interestMinor > 0) {
            // Read again: the transfer changed the balance and the sequence of the paying account.
            accounts = ledger.lockAccounts(db, listOf(payload.payingAccountId))
            val methods = Transactions.paymentMethods(TransactionType.EXPENSE, paying.type)
            val method = methods.firstOrNull { it == PaymentMethod.BANK_TRANSFER } ?: methods.first()
            val category = db.sql("select id from app.category where default_key = ?").param(InstallmentPlans.INTEREST_CATEGORY)
                .query(UUID::class.java).list().firstOrNull() ?: throw CommandRejected("BR-XCT-008", "not_found")
            val interest = ledger.prepare(
                db,
                TransactionPayload(
                    id = payload.interestId, type = TransactionType.EXPENSE.code, amountMinor = paid.interestMinor,
                    accountId = payload.payingAccountId, categoryId = category, paymentMethod = method.code,
                ),
                accounts,
            )
            ledger.insert(db, context.userId, interest, recordedAt, zone, context.receivedAt, TransactionOrigin.INSTALLMENT, payload.occurrenceId)
            balances += ledger.replaceEffects(db, context.userId, payload.interestId, recordedAt, accounts, emptyMap(), interest.deltas)
        }

        db.sql("update app.occurrence set state = 'confirmed', transaction_id = ? where id = ?").params(payload.transferId, payload.occurrenceId).update()
        // The plan ends with its last installment.
        db.sql(
            """
            update app.installment_plan set status = 'completed' where id = ? and not exists (
              select 1 from app.occurrence o join app.planned_payment pp on pp.id = o.planned_payment_id
              where pp.installment_plan_id = ? and o.state = 'pending')
            """,
        ).params(occurrence.planId, occurrence.planId).update()
        return mapOf(
            "transferId" to payload.transferId,
            "interestId" to payload.interestId.takeIf { occurrence.interestMinor > 0 },
            "balances" to balances.map { (accountId, balance) -> mapOf("accountId" to accountId, "balanceMinor" to balance) },
        )
    }
}
