package com.yourfinanceapp.backend.accounts.application

import com.yourfinanceapp.backend.common.commands.CommandContext
import com.yourfinanceapp.backend.common.commands.CommandHandler
import com.yourfinanceapp.backend.common.commands.CommandRejected
import com.yourfinanceapp.backend.common.commands.orReject
import com.yourfinanceapp.backend.common.commands.orRejectWithReason
import com.yourfinanceapp.backend.installments.application.InstallmentPlans
import com.yourfinanceapp.backend.joint.application.JointAccountWrites
import com.yourfinanceapp.backend.transactions.application.TransactionLedger
import com.yourfinanceapp.backend.transactions.application.TransactionPayload
import com.yourfinanceapp.rules.account.CardPay
import com.yourfinanceapp.rules.account.CardPaymentIds
import com.yourfinanceapp.rules.account.CardPayments
import com.yourfinanceapp.rules.currency.Conversion
import com.yourfinanceapp.rules.interest.InstallmentPayment
import com.yourfinanceapp.rules.interest.PrepaidPlan
import com.yourfinanceapp.rules.interest.PrepayMode
import com.yourfinanceapp.rules.ledger.AccountType
import com.yourfinanceapp.rules.ledger.PaymentMethod
import com.yourfinanceapp.rules.ledger.TransactionOrigin
import com.yourfinanceapp.rules.ledger.TransactionType
import com.yourfinanceapp.rules.ledger.Transactions
import java.util.UUID
import org.springframework.stereotype.Component

/**
 * A payment [id] of the credit card [accountId] from [payingAccountId]. [askedMinor] is the minimum payment that the user
 * saw: another one means that something changed on another device. [mode] and [first] say how what is beyond it lowers the
 * debt; [moreInterestMinor], [lateInterestMinor] and [interestOnly], what the bank charged instead of what was calculated
 * (BR-ACC-046); and the last two, what leaves an account in another currency for the card and for all the interest
 * (BR-PLN-010).
 */
data class PayCardPayload(
    val id: UUID,
    val accountId: UUID,
    val payingAccountId: UUID,
    val amountMinor: Long,
    val askedMinor: Long,
    val mode: String? = null,
    val first: String? = null,
    val moreInterestMinor: Long? = null,
    val lateInterestMinor: Long? = null,
    val interestOnly: String? = null,
    val paidTransferMinor: Long? = null,
    val paidInterestMinor: Long? = null,
)

/**
 * FR-ACC-042: a credit card is paid whole, and what is beyond what it asks for lowers its debt (BR-ACC-044). It is recorded
 * as one transfer to the card and one expense for the interest, and another one for late interest, all or nothing, and
 * deleted together (BR-ACC-045).
 */
@Component
class PayCardHandler(
    private val support: AccountSupport,
    private val ledger: TransactionLedger,
    private val joint: JointAccountWrites,
    private val cards: CardDebts,
    private val plans: InstallmentPlans,
) : CommandHandler {
    override val type = "PayCard"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = support.payload(context, PayCardPayload::class.java)
        val db = context.db
        val mode = if (payload.mode == null) PrepayMode.FEWER else PrepayMode.fromCode(payload.mode) ?: throw CommandRejected(CardPayments.RULE, "mode")
        val involved = listOf(payload.payingAccountId, payload.accountId)
        EnabledAccounts.require(db, involved)
        val accounts = ledger.lockAccounts(db, involved, context.online)
        joint.requireAccount(context, accounts.keys)
        val paying = accounts.getValue(payload.payingAccountId)
        if (paying.type.isDebt) throw CommandRejected(CardPayments.RECORDING, "paying_account")
        val card = cards.lock(db, payload.accountId, CardPayments.RULE)
        val stored = plans.inCourse(db, card.id)
        val book = cards.book(db, card, stored, context)
        if (book.payments.firstOrNull()?.amountMinor != payload.askedMinor) throw CommandRejected(CardPayments.RULE, "changed")
        val billed = cards.billed(payload.moreInterestMinor, payload.lateInterestMinor, payload.interestOnly)
        val paid = CardPayments.pay(book, CardPay(payload.amountMinor, mode, payload.first, billed)).orRejectWithReason()

        val currency = accounts.getValue(card.id).currency
        val sameCurrency = paying.currency == currency
        val owedInterest = paid.interestMinor + paid.lateInterestMinor
        val out = InstallmentPayment.amounts(sameCurrency, paid.transferMinor, owedInterest, payload.paidTransferMinor, payload.paidInterestMinor).orReject()
        val lateOut = paid.lateOf(out.interestMinor)
        // What of the late interest has no amount of its own in the other currency is part of the interest.
        val late = if (lateOut > 0) paid.lateInterestMinor else 0
        val recordedAt = context.request.recordedAt
        ledger.requireNotBeforeLatest(db, if (paid.transferMinor + paid.cardInterestMinor > 0) involved else listOf(paying.id), recordedAt)

        val recorded = mutableListOf<UUID>()
        val balances = linkedMapOf<UUID, Long>()
        fun record(movement: TransactionPayload) {
            // Read again: the one before it changed the balance and the sequence of its accounts.
            val now = ledger.lockAccounts(db, listOfNotNull(movement.accountId, movement.sourceAccountId, movement.destinationAccountId), context.online)
            val prepared = ledger.prepare(db, movement, now)
            ledger.insert(db, context.userId, prepared, recordedAt, context.request.recordedZone, context.receivedAt, TransactionOrigin.INSTALLMENT, payload.id)
            balances += ledger.replaceEffects(db, context.userId, movement.id, recordedAt, now, emptyMap(), prepared.deltas)
            recorded += movement.id
        }
        fun id(derived: (String) -> String) = UUID.fromString(derived(payload.id.toString()))
        fun interest(id: UUID, accountId: UUID, type: AccountType, amountMinor: Long, owedMinor: Long) {
            val methods = Transactions.paymentMethods(TransactionType.EXPENSE, type)
            val category = db.sql("select id from app.category where default_key = ?").param(InstallmentPlans.INTEREST_CATEGORY)
                .query(UUID::class.java).list().firstOrNull() ?: throw CommandRejected("BR-XCT-008", "not_found")
            record(
                TransactionPayload(
                    id = id, type = TransactionType.EXPENSE.code, amountMinor = amountMinor, accountId = accountId, categoryId = category,
                    paymentMethod = (methods.firstOrNull { it == PaymentMethod.BANK_TRANSFER } ?: methods.first()).code, originalAmountMinor = owedMinor, originalCurrency = currency,
                ),
            )
        }
        if (paid.transferMinor > 0) record(
            TransactionPayload(
                id = id(CardPaymentIds::transfer), type = TransactionType.TRANSFER.code, amountMinor = out.principalMinor, sourceAccountId = paying.id, destinationAccountId = card.id,
                destinationAmountMinor = paid.transferMinor.takeIf { !sameCurrency }, paymentMethod = PaymentMethod.BANK_TRANSFER.code,
            ),
        )
        if (out.interestMinor > lateOut) interest(id(CardPaymentIds::interest), paying.id, paying.type, out.interestMinor - lateOut, owedInterest - late)
        if (lateOut > 0) interest(id(CardPaymentIds::lateInterest), paying.id, paying.type, lateOut, late)
        if (paid.cardInterestMinor > 0) interest(id(CardPaymentIds::cardInterest), card.id, AccountType.CREDIT_CARD, paid.cardInterestMinor, paid.cardInterestMinor)

        // BR-PLN-010: the rate of the interest paid in another currency; the transfer keeps its own.
        val interestRate = if (!sameCurrency && out.interestMinor > 0) Conversion.effectiveRate(out.interestMinor, owedInterest) else null
        val byPayment = stored.associateBy { InstallmentPlans.plannedPaymentId(it.id).toString() }
        val changed = paid.charges.flatMap { plans.pay(db, context.userId, byPayment.getValue(it.id).id, it, recorded.first(), interestRate) }
        val kept = changed + listOfNotNull(
            PrepaidPlan.aside(card.id.toString(), paid.asideMinor),
            paid.unpaid?.let { PrepaidPlan.unpaid(card.id.toString(), it.on, it.amountMinor) },
            PrepaidPlan.said(card.id.toString(), card.statement?.on, paid.said.moreInterestMinor, paid.said.lateInterestMinor),
        )
        db.sql("update app.transaction set prepaid_plan = ? where id = ?").params(PrepaidPlan.encode(kept), recorded.first()).update()
        if (context.online) recorded.forEach { joint.recorded(db, context.userId, it) }
        return mapOf(
            "transactionIds" to recorded,
            "balances" to balances.map { (accountId, balance) -> mapOf("accountId" to accountId, "balanceMinor" to balance) },
        )
    }
}
