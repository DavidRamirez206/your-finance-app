package com.yourfinanceapp.backend.settings.application

import com.yourfinanceapp.backend.common.commands.CommandContext
import com.yourfinanceapp.backend.common.commands.CommandHandler
import com.yourfinanceapp.backend.common.commands.CommandRejected
import com.yourfinanceapp.backend.currencies.application.LocalCurrencyChanged
import com.yourfinanceapp.backend.currencies.application.StoredRates
import com.yourfinanceapp.backend.installments.application.InstallmentPlans
import com.yourfinanceapp.backend.transactions.application.TransactionLedger
import com.yourfinanceapp.backend.common.commands.orReject
import com.yourfinanceapp.rules.money.NumberFormat
import com.yourfinanceapp.rules.settings.AppearanceMode
import com.yourfinanceapp.rules.settings.DarkIconColors
import com.yourfinanceapp.rules.settings.MonthStart
import com.yourfinanceapp.rules.settings.Theme
import com.yourfinanceapp.rules.statistics.SmallExpenses
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Component

/** Preferences to change; a field left out keeps its value (BR-AUT-010). */
data class PreferencesPayload(
    val language: String? = null,
    val localCurrency: String? = null,
    val appearanceMode: String? = null,
    val theme: String? = null,
    val hideAmounts: Boolean? = null,
    val numberFormat: String? = null,
    val monthStartDay: Int? = null,
    val emailOptOut: Boolean? = null,
    /** DEC-160: white text on the feminine theme's colors. */
    val whiteText: Boolean? = null,
    /** ADR-0034: the app's sounds. */
    val soundsEnabled: Boolean? = null,
    /** DEC-161: the colors of the feminine icons in dark mode. */
    val darkIconColors: String? = null,
    /** BR-STA-017: up to how much an expense is small, in [smallExpenseCurrency]; 0 goes back to the suggested limit. */
    val smallExpenseMinor: Long? = null,
    val smallExpenseCurrency: String? = null,
)

/**
 * `UpdatePreferences`: the user's language, which names written by the system follow (BR-CAT-007,
 * BR-PLN-014), local currency (FR-CUR-007), appearance mode, theme, hide amounts, number format, month
 * start day, email opt-out (FR-SET-001 to FR-SET-005, FR-SET-008) and limit of the small expenses (FR-STA-026). Stored in the profile, so every
 * device of the user gets them through the change feed (BR-AUT-010).
 */
@Component
class UpdatePreferencesHandler(
    private val ledger: TransactionLedger,
    private val plans: InstallmentPlans,
    private val rates: StoredRates,
    private val events: ApplicationEventPublisher,
) : CommandHandler {
    override val type = "UpdatePreferences"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = ledger.payload(context, PreferencesPayload::class.java)
        val db = context.db
        payload.language?.let { language ->
            if (language !in LANGUAGES) throw CommandRejected("BR-XCT-008", "language")
            db.sql("update app.app_user set language = ? where id = ?").params(language, context.userId).update()
            plans.refreshNames(db)
        }
        // FR-CUR-007: the local currency is one of the user's currencies. No record changes, only what each transaction
        // is worth in the local currency (BR-CUR-002).
        payload.localCurrency?.let { code ->
            val owned = db.sql("select count(*) from app.user_currency where code = ?").param(code).query(Long::class.java).single()
            if (owned == 0L) throw CommandRejected("FR-CUR-002", "not_a_user_currency")
            if (rates.local(db, context.userId) != code) {
                db.sql("update app.app_user set local_currency = ? where id = ?").params(code, context.userId).update()
                rates.refill(db, context.userId, code)
                events.publishEvent(LocalCurrencyChanged(context.userId))
            }
        }
        fun set(column: String, value: Any, cast: String = "") =
            db.sql("update app.app_user set $column = ?$cast where id = ?").params(value, context.userId).update()
        payload.appearanceMode?.let { mode ->
            if (AppearanceMode.entries.none { it.code == mode }) throw CommandRejected("BR-SET-009", "appearance_mode")
            set("appearance_mode", mode, "::app.appearance_mode")
        }
        payload.theme?.let { theme ->
            if (Theme.entries.none { it.code == theme }) throw CommandRejected("BR-SET-010", "theme")
            set("theme", theme, "::app.theme")
        }
        payload.hideAmounts?.let { set("hide_amounts", it) }
        payload.numberFormat?.let { format ->
            if (NumberFormat.entries.none { it.code == format }) throw CommandRejected("BR-SET-003", "number_format")
            set("number_format", format, "::app.number_format")
        }
        payload.monthStartDay?.let { set("month_start_day", MonthStart.check(it).orReject()) }
        payload.emailOptOut?.let { set("email_opt_out", it) }
        payload.whiteText?.let { set("white_text", it) }
        payload.soundsEnabled?.let { set("sounds_enabled", it) }
        payload.darkIconColors?.let { code ->
            if (DarkIconColors.entries.none { it.code == code }) throw CommandRejected("DEC-161", "dark_icon_colors")
            set("dark_icon_colors", code, "::app.dark_icon_colors")
        }
        payload.smallExpenseMinor?.let { minor ->
            if (minor == 0L) {
                db.sql("update app.app_user set small_expense_minor = null, small_expense_currency = null where id = ?").param(context.userId).update()
            } else {
                val limit = SmallExpenses.checkLimit(minor).orReject()
                val known = db.sql("select count(*) from app.currency where code = ?").param(payload.smallExpenseCurrency).query(Long::class.java).single()
                if (known == 0L) throw CommandRejected("BR-STA-017", "currency")
                db.sql("update app.app_user set small_expense_minor = ?, small_expense_currency = ? where id = ?").params(limit, payload.smallExpenseCurrency, context.userId).update()
            }
        }
        return mapOf("version" to db.sql("select version from app.app_user where id = ?").param(context.userId).query(Long::class.java).single())
    }

    private companion object {
        val LANGUAGES = setOf("en", "es")
    }
}
