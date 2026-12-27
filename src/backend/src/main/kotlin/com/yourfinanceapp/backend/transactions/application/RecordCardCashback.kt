package com.yourfinanceapp.backend.transactions.application

import com.yourfinanceapp.backend.accounts.application.EnabledAccounts
import com.yourfinanceapp.backend.common.commands.CommandContext
import com.yourfinanceapp.backend.common.commands.CommandHandler
import com.yourfinanceapp.backend.common.commands.CommandRejected
import com.yourfinanceapp.backend.common.commands.orRejectWithReason
import com.yourfinanceapp.backend.joint.application.JointAccountWrites
import com.yourfinanceapp.rules.ledger.CardCashback
import com.yourfinanceapp.rules.ledger.Refunds
import com.yourfinanceapp.rules.ledger.TransactionDraft
import com.yourfinanceapp.rules.ledger.TransactionOrigin
import com.yourfinanceapp.rules.ledger.TransactionType
import java.util.UUID
import org.springframework.stereotype.Component

data class RecordCardCashbackPayload(val id: UUID, val accountId: UUID, val amountMinor: Long)

/** FR-TRX-034, BR-TRX-034: what the bank credits to a card for its purchases, as the newest transaction of the card. */
@Component
class RecordCardCashbackHandler(private val ledger: TransactionLedger, private val joint: JointAccountWrites) : CommandHandler {
    override val type = "RecordCardCashback"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = ledger.payload(context, RecordCardCashbackPayload::class.java)
        val db = context.db
        val accounts = ledger.lockAccounts(db, listOf(payload.accountId), context.online)
        joint.requireAccount(context, accounts.keys)
        EnabledAccounts.require(db, listOf(payload.accountId))
        val card = accounts.getValue(payload.accountId)
        CardCashback.check(card.type, payload.amountMinor).orRejectWithReason()
        val category = db.sql("select id from app.category where default_key = ?").param(CardCashback.CATEGORY)
            .query(UUID::class.java).list().firstOrNull() ?: throw CommandRejected("BR-XCT-008", "not_found")
        val method = Refunds.method(card.type)
        val income = PreparedTransaction(
            TransactionPayload(payload.id, TransactionType.INCOME.code, payload.amountMinor, payload.accountId, categoryId = category, paymentMethod = method.code),
            TransactionDraft(TransactionType.INCOME, payload.amountMinor, card.type, paymentMethod = method, currency = card.currency),
            accounts, mapOf(payload.accountId to payload.amountMinor), null,
        )
        val recordedAt = context.request.recordedAt
        ledger.requireNotBeforeLatest(db, income.deltas.keys, recordedAt)
        ledger.insert(db, context.userId, income, recordedAt, context.request.recordedZone, context.receivedAt, TransactionOrigin.CARD_CASHBACK, null)
        val balances = ledger.replaceEffects(db, context.userId, payload.id, recordedAt, accounts, emptyMap(), income.deltas)
        if (context.online) joint.recorded(db, context.userId, payload.id)
        return mapOf(
            "version" to db.sql("select version from app.transaction where id = ?").param(payload.id).query(Long::class.java).single(),
            "balances" to balances.map { (id, balance) -> mapOf("accountId" to id, "balanceMinor" to balance) },
        )
    }
}
