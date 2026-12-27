package com.yourfinanceapp.backend.currencies.application

import com.yourfinanceapp.backend.common.commands.CommandContext
import com.yourfinanceapp.backend.common.commands.CommandHandler
import com.yourfinanceapp.backend.common.commands.CommandRejected
import com.yourfinanceapp.backend.currencies.infrastructure.CurrencyCodePayload
import com.yourfinanceapp.backend.transactions.application.TransactionLedger
import java.time.ZoneId
import org.springframework.stereotype.Component

/**
 * FR-CUR-002, FR-CUR-003: adds a currency the provider offers; adding it again changes nothing. Its rates,
 * today's and those of the last months, are obtained at once; without any the currency is not added.
 */
@Component
class AddCurrencyHandler(private val ledger: TransactionLedger, private val rates: RatesJob) : CommandHandler {
    override val type = "AddCurrency"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val code = ledger.payload(context, CurrencyCodePayload::class.java).code.trim().uppercase()
        val db = context.db
        val offered = db.sql("select has_rates from app.currency where code = ?").param(code).query(Boolean::class.java).list().firstOrNull()
        if (offered != true) throw CommandRejected("FR-CUR-002", "not_offered")
        val today = context.request.recordedAt.atZone(ZoneId.of(context.request.recordedZone)).toLocalDate()
        if (!rates.ensureHistory(code, today)) throw CommandRejected("FR-CUR-003", "provider_unavailable")
        val added = db.sql("insert into app.user_currency (user_id, code) values (?, ?) on conflict do nothing").params(context.userId, code).update()
        return mapOf("code" to code, "added" to (added == 1))
    }
}

/** FR-CUR-002, BR-CUR-004: removes a currency nothing uses; otherwise names what uses it. */
@Component
class RemoveCurrencyHandler(private val ledger: TransactionLedger) : CommandHandler {
    override val type = "RemoveCurrency"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val code = ledger.payload(context, CurrencyCodePayload::class.java).code.trim().uppercase()
        val db = context.db
        val local = db.sql("select local_currency from app.app_user where id = ?").param(context.userId).query(String::class.java).single().trim()
        if (local == code) throw CommandRejected("BR-CUR-004", "local_currency")
        for ((table, what) in USERS) {
            val name = db.sql("select name from app.$table where currency = ? order by name limit 1").param(code).query(String::class.java).list().firstOrNull()
            if (name != null) throw CommandRejected("BR-CUR-004", what, mapOf("name" to name))
        }
        val debts = db.sql("select count(*) from app.debt where currency = ?").param(code).query(Long::class.java).single()
        if (debts > 0) throw CommandRejected("BR-CUR-004", "debt")
        val removed = db.sql("delete from app.user_currency where code = ?").param(code).update()
        return mapOf("code" to code, "removed" to (removed == 1))
    }

    private companion object {
        /** Tables whose rows keep a currency of the user, and the word that names them in the message. */
        val USERS = listOf("account" to "account", "planned_payment" to "planned_payment", "budget" to "budget", "goal" to "goal")
    }
}
