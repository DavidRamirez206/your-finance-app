package com.yourfinanceapp.backend.profile.application

import com.yourfinanceapp.backend.common.commands.CommandContext
import com.yourfinanceapp.backend.common.commands.CommandHandler
import com.yourfinanceapp.backend.common.commands.CommandRejected
import com.yourfinanceapp.backend.common.commands.orReject
import com.yourfinanceapp.backend.transactions.application.TransactionLedger
import com.yourfinanceapp.rules.auth.Credentials
import com.yourfinanceapp.rules.auth.ProfileIcons
import org.springframework.stereotype.Component

/** Profile fields to change; a field left out keeps its value. */
data class ProfilePayload(val firstName: String? = null, val lastName: String? = null, val country: String? = null, val profileIcon: String? = null)

/**
 * `UpdateProfile`: names (FR-AUT-008, BR-AUT-002), country (FR-AUT-012; it only drives defaults, so no
 * preference changes) and profile icon (FR-AUT-010). Works offline: nothing here needs other users.
 */
@Component
class UpdateProfileHandler(private val ledger: TransactionLedger) : CommandHandler {
    override val type = "UpdateProfile"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = ledger.payload(context, ProfilePayload::class.java)
        val db = context.db
        val (first, last) = db.sql("select first_name, last_name from app.app_user where id = ? for update").param(context.userId)
            .query { rs, _ -> rs.getString(1) to rs.getString(2) }.single()
        if (payload.firstName != null || payload.lastName != null) {
            val (newFirst, newLast) = Credentials.checkNames(payload.firstName ?: first, payload.lastName ?: last).orReject()
            db.sql("update app.app_user set first_name = ?, last_name = ? where id = ?").params(newFirst, newLast, context.userId).update()
        }
        payload.country?.let { country ->
            val code = country.trim().uppercase().takeIf { it.matches(Regex("[A-Z]{2}")) } ?: throw CommandRejected("BR-AUT-001", "country")
            db.sql("update app.app_user set country = ? where id = ?").params(code, context.userId).update()
        }
        payload.profileIcon?.let { icon ->
            if (!ProfileIcons.isProfileIcon(icon)) throw CommandRejected("FR-AUT-010", "profile_icon")
            db.sql("update app.app_user set profile_icon = ? where id = ?").params(icon, context.userId).update()
        }
        return mapOf("version" to db.sql("select version from app.app_user where id = ?").param(context.userId).query(Long::class.java).single())
    }
}
