package com.yourfinanceapp.backend.cards.application

import com.yourfinanceapp.backend.accounts.application.EnabledAccounts
import com.yourfinanceapp.backend.common.commands.CommandContext
import com.yourfinanceapp.backend.common.commands.CommandHandler
import com.yourfinanceapp.backend.common.commands.CommandRejected
import com.yourfinanceapp.backend.common.commands.orReject
import com.yourfinanceapp.backend.planned.application.PlannedPaymentPayload
import com.yourfinanceapp.backend.transactions.application.TransactionLedger
import com.yourfinanceapp.rules.card.CardKind
import com.yourfinanceapp.rules.card.Cards
import com.yourfinanceapp.rules.ledger.AccountType
import com.yourfinanceapp.rules.ledger.TransactionType
import java.util.UUID
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component

/** A card as the user left it; a credit card has the name of its own record, so [name] is only for debit cards. */
data class CardPayload(val id: UUID, val name: String = "", val accountId: UUID? = null)

data class CardIdPayload(val id: UUID)

/** A stored card; [chargedId] is where its fee is charged: itself for a credit card, its account for a debit card. */
class StoredCard(val id: UUID, val kind: CardKind, val accountId: UUID?) {
    val chargedId: UUID? get() = if (kind == CardKind.CREDIT) id else accountId
}

private class LinkedAccount(val type: AccountType, val currency: String)

private fun account(db: JdbcClient, id: UUID): LinkedAccount =
    db.sql("select type, currency from app.account where id = ?").param(id)
        .query { rs, _ -> LinkedAccount(AccountType.fromCode(rs.getString(1)), rs.getString(2).trim()) }.list().firstOrNull()
        ?: throw CommandRejected("BR-XCT-008", "not_found")

/** Locks and reads the user's card. */
private fun lock(db: JdbcClient, id: UUID): StoredCard =
    db.sql("select id, kind, account_id from app.card where id = ? for update").param(id)
        .query { rs, _ -> StoredCard(rs.getObject(1, UUID::class.java), CardKind.fromCode(rs.getString(2)), rs.getObject(3, UUID::class.java)) }.list().firstOrNull()
        ?: throw CommandRejected("BR-XCT-008", "not_found")

/** BR-ACC-027: the account of a card; that of a debit card is enabled, and so is a newly chosen one (DEC-195). */
private fun checkedAccount(db: JdbcClient, kind: CardKind, id: UUID?, current: UUID?): LinkedAccount? {
    val linked = id?.let { account(db, it) }
    Cards.checkAccount(kind, linked?.type).orReject()
    if (id != null && (kind == CardKind.DEBIT || id != current)) EnabledAccounts.require(db, listOf(id))
    return linked
}

private fun version(db: JdbcClient, id: UUID): Map<String, Any?> = mapOf("version" to db.sql("select version from app.card where id = ?").param(id).query(Long::class.java).single())

/** BR-ACC-030: the handling fee of a card, kept as a planned payment. */
@Component
class CardFees {
    fun checkFee(db: JdbcClient, payload: PlannedPaymentPayload, cardId: UUID, new: Boolean) {
        val card = lock(db, cardId)
        if (new && db.sql("select exists (select 1 from app.planned_payment where card_id = ?)").param(cardId).query(Boolean::class.java).single()) throw CommandRejected("BR-ACC-030", "has_fee_already")
        val type = TransactionType.entries.firstOrNull { it.code == payload.type } ?: throw CommandRejected("BR-PLN-001")
        if (payload.accountId != card.chargedId || payload.split != null) throw CommandRejected("BR-ACC-030", "account")
        Cards.checkFee(type, payload.paymentDate, payload.recurrence?.spec(), payload.currency, account(db, payload.accountId).currency).orReject()
    }
}

/** FR-ACC-022: a debit card with the account it spends from; a credit card is created with its own record. */
@Component
class CreateCardHandler(private val ledger: TransactionLedger) : CommandHandler {
    override val type = "CreateCard"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = ledger.payload(context, CardPayload::class.java)
        val db = context.db
        val name = Cards.checkName(payload.name).orReject()
        checkedAccount(db, CardKind.DEBIT, payload.accountId, null)
        db.sql("insert into app.card (id, user_id, kind, name, account_id) values (?, ?, 'debit', ?, ?)").params(payload.id, context.userId, name, payload.accountId).update()
        return version(db, payload.id)
    }
}

/** FR-ACC-022: the name of a debit card and the account a card is linked to; its fee follows it. */
@Component
class UpdateCardHandler(private val ledger: TransactionLedger) : CommandHandler {
    override val type = "UpdateCard"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = ledger.payload(context, CardPayload::class.java)
        val db = context.db
        val card = lock(db, payload.id)
        val name = if (card.kind == CardKind.DEBIT) Cards.checkName(payload.name).orReject() else null
        val linked = checkedAccount(db, card.kind, payload.accountId, card.accountId)
        if (card.kind == CardKind.DEBIT && linked != null) {
            val feeCurrency = db.sql("select currency from app.planned_payment where card_id = ? for update").param(card.id).query(String::class.java).list().firstOrNull()?.trim()
            if (feeCurrency != null && feeCurrency != linked.currency) throw CommandRejected("BR-ACC-030", "currency")
            db.sql("update app.planned_payment set account_id = ? where card_id = ? and account_id <> ?").params(payload.accountId, card.id, payload.accountId).update()
        }
        db.sql("update app.card set name = ?, account_id = ? where id = ?").params(name, payload.accountId, card.id).update()
        return version(db, card.id)
    }
}

/** FR-ACC-022: a debit card goes with its fee; what was recorded stays. A credit card goes with its own record. */
@Component
class DeleteCardHandler(private val ledger: TransactionLedger) : CommandHandler {
    override val type = "DeleteCard"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val card = lock(context.db, ledger.payload(context, CardIdPayload::class.java).id)
        if (card.kind == CardKind.CREDIT) throw CommandRejected("BR-ACC-027", "credit")
        context.db.sql("delete from app.card where id = ?").param(card.id).update()
        return mapOf("deleted" to card.id)
    }
}
