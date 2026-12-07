package com.yourfinanceapp.backend.settings

import com.yourfinanceapp.backend.commands.CommandContext
import com.yourfinanceapp.backend.commands.CommandHandler
import com.yourfinanceapp.backend.commands.CommandRejected
import com.yourfinanceapp.backend.installments.InstallmentPlans
import com.yourfinanceapp.backend.transactions.application.TransactionLedger
import org.springframework.stereotype.Component

/** Preferences to change; a field left out keeps its value. Only the language is handled so far. */
data class PreferencesPayload(val language: String? = null)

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
        return mapOf("version" to db.sql("select version from app.app_user where id = ?").param(context.userId).query(Long::class.java).single())
    }

    private companion object {
        val LANGUAGES = setOf("en", "es")
    }
}
