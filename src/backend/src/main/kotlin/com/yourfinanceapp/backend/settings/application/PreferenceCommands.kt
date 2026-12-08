package com.yourfinanceapp.backend.settings.application

import com.yourfinanceapp.backend.common.commands.CommandContext
import com.yourfinanceapp.backend.common.commands.CommandHandler
import com.yourfinanceapp.backend.common.commands.CommandRejected
import com.yourfinanceapp.backend.installments.application.InstallmentPlans
import com.yourfinanceapp.backend.transactions.application.TransactionLedger
import org.springframework.stereotype.Component

/** Preferences to change; a field left out keeps its value. Language and local currency so far. */
data class PreferencesPayload(val language: String? = null, val localCurrency: String? = null)

/** `UpdatePreferences`: the user's language, which names written by the system follow (BR-CAT-007, BR-PLN-014). */
@Component
class UpdatePreferencesHandler(private val ledger: TransactionLedger, private val plans: InstallmentPlans) : CommandHandler {
    override val type = "UpdatePreferences"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = ledger.payload(context, PreferencesPayload::class.java)
        val db = context.db
        payload.language?.let { language ->
            if (language !in LANGUAGES) throw CommandRejected("BR-XCT-008", "language")
            db.sql("update app.app_user set language = ? where id = ?").params(language, context.userId).update()
            plans.refreshNames(db)
        }
        // FR-CUR-007: the local currency is one of the user's currencies; no record changes.
        payload.localCurrency?.let { code ->
            val owned = db.sql("select count(*) from app.user_currency where code = ?").param(code).query(Long::class.java).single()
            if (owned == 0L) throw CommandRejected("FR-CUR-002", "not_a_user_currency")
            db.sql("update app.app_user set local_currency = ? where id = ?").params(code, context.userId).update()
        }
        return mapOf("version" to db.sql("select version from app.app_user where id = ?").param(context.userId).query(Long::class.java).single())
    }

    private companion object {
        val LANGUAGES = setOf("en", "es")
    }
}
