package com.yourfinanceapp.backend.profile.application

import com.yourfinanceapp.backend.common.commands.CommandContext
import com.yourfinanceapp.backend.common.commands.CommandHandler
import com.yourfinanceapp.backend.common.commands.CommandRejected
import com.yourfinanceapp.backend.common.commands.orReject
import com.yourfinanceapp.backend.transactions.application.TransactionLedger
import com.yourfinanceapp.rules.auth.Credentials
import com.yourfinanceapp.rules.auth.ProfileIcons
import java.util.UUID
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Component

/** The name, username, icon or photo of a user changed: other users who see them download them (BR-SOC-002). */
data class PublicProfileChanged(val userId: UUID)

/** Profile fields to change; a field left out keeps its value. */
data class ProfilePayload(val firstName: String? = null, val lastName: String? = null, val country: String? = null, val profileIcon: String? = null)

/**
 * `UpdateProfile`: names (FR-AUT-008, BR-AUT-002), country (FR-AUT-012; it only drives defaults, so no
 * preference changes) and profile icon (FR-AUT-010). Works offline: nothing here needs other users.
 */
@Component
class UpdateProfileHandler(private val ledger: TransactionLedger, private val events: ApplicationEventPublisher) : CommandHandler {
    override val type = "UpdateProfile"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = ledger.payload(context, ProfilePayload::class.java)
        val db = context.db
        val before = publicFields(db, context.userId, lock = true)
        val (first, last) = before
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
        // The country is private: only names and icon reach other users.
        if (publicFields(db, context.userId, lock = false) != before) events.publishEvent(PublicProfileChanged(context.userId))
        return mapOf("version" to db.sql("select version from app.app_user where id = ?").param(context.userId).query(Long::class.java).single())
    }

    private fun publicFields(db: org.springframework.jdbc.core.simple.JdbcClient, userId: UUID, lock: Boolean): Triple<String, String, String> =
        db.sql("select first_name, last_name, profile_icon from app.app_user where id = ?" + if (lock) " for update" else "").param(userId)
            .query { rs, _ -> Triple(rs.getString(1), rs.getString(2), rs.getString(3)) }.single()
}
