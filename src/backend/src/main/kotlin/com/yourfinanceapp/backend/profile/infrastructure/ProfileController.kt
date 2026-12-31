package com.yourfinanceapp.backend.profile.infrastructure

import com.yourfinanceapp.backend.common.db.UserTransaction
import com.yourfinanceapp.backend.common.security.CurrentUser
import com.yourfinanceapp.backend.notifications.application.ReminderTimesChanged
import com.yourfinanceapp.backend.profile.application.PublicProfileChanged
import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.text.SafeText
import com.yourfinanceapp.rules.text.TextLimits
import com.yourfinanceapp.rules.text.Usernames
import jakarta.servlet.http.HttpServletRequest
import java.util.UUID
import org.springframework.context.ApplicationEventPublisher
import org.springframework.dao.DuplicateKeyException
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

data class RegistrationRequest(
    val firstName: String? = null,
    val lastName: String? = null,
    val country: String? = null,
    val localCurrency: String? = null,
    val numberFormat: String? = null,
    /** BR-AUT-010: the language chosen on the device before signing in; English otherwise. */
    val language: String? = null,
)

data class ProfileResponse(
    val id: UUID,
    val username: String,
    val firstName: String,
    val lastName: String,
    val email: String,
    val country: String,
    val localCurrency: String,
    val profileIcon: String? = null,
    val photoVersion: Int? = null,
)

data class UsernameRequest(val username: String? = null)

/**
 * The profile of the signed-in person. `POST` completes the registration (FR-AUT-001, FR-AUT-015): the
 * identity provider already knows who they are; this creates the app user with the default data.
 */
@RestController
class ProfileController(private val userTransaction: UserTransaction, private val events: ApplicationEventPublisher) {

    @GetMapping("/v1/profile")
    fun get(request: HttpServletRequest): ProfileResponse {
        val identity = CurrentUser.identity(request)
        return userTransaction.run(CurrentUser.of(request)) { db ->
            // BR-AUT-009: the identity provider changes the email only once the new one is verified.
            val email = identity.email
            if (email != null && identity.emailVerified) {
                val taken = db.sql("select app.email_in_use(?)").param(email).query(Boolean::class.java).single()
                if (!taken) db.sql("update app.app_user set email = ? where id = app.current_user_id() and email_key <> lower(?)").params(email, email).update()
            }
            read(db)
        }
    }

    /** FR-AUT-008, BR-AUT-007: online, since the username must be unique among all users. */
    @PutMapping("/v1/profile/username")
    fun username(@RequestBody body: UsernameRequest, request: HttpServletRequest): ResponseEntity<Any> =
        userTransaction.run(CurrentUser.of(request)) { db ->
            val checked = Usernames.check(body.username.orEmpty()) { candidate ->
                db.sql("select app.user_id_for_username(?) is not null").param(candidate).query(Boolean::class.java).single()
            }
            when (checked) {
                is RuleResult.Rejected -> rejected("BR-AUT-007", "username")
                is RuleResult.Ok -> try {
                    val changed = db.sql("update app.app_user set username = ? where id = app.current_user_id() and username is distinct from ?")
                        .params(checked.value, checked.value).update()
                    if (changed > 0) events.publishEvent(PublicProfileChanged(CurrentUser.of(request)))
                    ResponseEntity.ok(read(db))
                } catch (e: DuplicateKeyException) {
                    rejected("BR-AUT-007", "username")
                }
            }
        }

    @PostMapping("/v1/profile")
    fun register(@RequestBody body: RegistrationRequest, request: HttpServletRequest): ResponseEntity<Any> {
        // Calling again after the profile exists changes nothing.
        CurrentUser.orNull(request)?.let { existing -> return ResponseEntity.ok(userTransaction.run(existing) { read(it) }) }

        val identity = CurrentUser.identity(request)
        // BR-AUT-012 for a first sign-in with Google, BR-AUT-001 for a registration with password.
        val dataRule = if (identity.signedInWithGoogle) "BR-AUT-012" else "BR-AUT-001"
        val email = identity.email ?: return rejected(dataRule, "email")
        // BR-AUT-006: a password account verifies its email first; an email from Google is verified (BR-AUT-014).
        if (!identity.emailVerified && !identity.signedInWithGoogle) return rejected("BR-AUT-006", "email_not_verified")

        // BR-XCT-018 first: a name carrying code gets its own answer.
        if (!SafeText.isSafe(body.firstName.orEmpty()) || !SafeText.isSafe(body.lastName.orEmpty())) return rejected(SafeText.RULE, "markup")
        val firstName = name(body.firstName) ?: return rejected("BR-AUT-002", "firstName")
        val lastName = name(body.lastName) ?: return rejected("BR-AUT-002", "lastName")
        val country = body.country?.trim()?.uppercase()?.takeIf { COUNTRY.matches(it) } ?: return rejected(dataRule, "country")
        val currency = body.localCurrency?.trim()?.uppercase()?.takeIf { it.isNotEmpty() } ?: return rejected(dataRule, "localCurrency")
        val numberFormat = body.numberFormat ?: DEFAULT_NUMBER_FORMAT
        if (numberFormat !in NUMBER_FORMATS) return rejected("BR-SET-003", "numberFormat")
        val language = body.language ?: "en"
        if (language !in LANGUAGES) return rejected("BR-XCT-008", "language")

        val userId = UUID.randomUUID()
        fun create(): ProfileResponse? = userTransaction.run(userId) { db ->
            val offered = db.sql("select count(*) from app.currency where code = ?").param(currency).query(Long::class.java).single()
            if (offered == 0L) return@run null
            // BR-AUT-007: derived from the names; digits are added while another user has it.
            val username = Usernames.generate(firstName, lastName) { candidate ->
                db.sql("select app.user_id_for_username(?) is not null").param(candidate).query(Boolean::class.java).single()
            }
            db.sql(
                """
                insert into app.app_user (id, firebase_uid, first_name, last_name, email, username, country, local_currency, number_format, language)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
            ).params(userId, identity.firebaseUid, firstName, lastName, email, username, country, currency, numberFormat, language).update()
            db.sql("select app.seed_user_defaults(?)").param(userId).query { _, _ -> 0 }.list()
            events.publishEvent(ReminderTimesChanged)
            read(db)
        }
        repeat(USERNAME_ATTEMPTS) {
            try {
                val profile = create() ?: return rejected(dataRule, "localCurrency")
                return ResponseEntity.status(HttpStatus.CREATED).body(profile)
            } catch (e: DuplicateKeyException) {
                // BR-AUT-013: one account per email. The identity provider links sign-in methods of one email, so
                // this only happens when two registrations of the same person race.
                if (USERNAME_KEY !in e.message.orEmpty()) return rejected("BR-AUT-013", "email")
                // Someone of the same name took the username between looking for it and saving it: the next one is given.
            }
        }
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build()
    }

    private fun name(text: String?): String? =
        (TextLimits.checkRequired(text.orEmpty(), TextLimits.PERSON_NAME, "BR-AUT-002") as? RuleResult.Ok)?.value

    private fun read(db: JdbcClient): ProfileResponse =
        db.sql("select id, username, first_name, last_name, email, country, local_currency, profile_icon, profile_photo_version from app.app_user where id = app.current_user_id()")
            .query { rs, _ ->
                ProfileResponse(
                    rs.getObject("id", UUID::class.java), rs.getString("username"), rs.getString("first_name"), rs.getString("last_name"),
                    rs.getString("email"), rs.getString("country").trim(), rs.getString("local_currency").trim(),
                    rs.getString("profile_icon"), rs.getObject("profile_photo_version") as Int?,
                )
            }.single()

    private fun rejected(ruleId: String, field: String): ResponseEntity<Any> =
        ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
            .body(mapOf("ruleId" to ruleId, "messageKey" to "error." + ruleId.lowercase().replace('-', '_') + "." + field, "field" to field))

    private companion object {
        val COUNTRY = Regex("[A-Z]{2}")
        val NUMBER_FORMATS = setOf("comma_dot", "dot_comma")
        val LANGUAGES = setOf("en", "es")
        const val USERNAME_KEY = "app_user_username_unique"
        const val USERNAME_ATTEMPTS = 20
        const val DEFAULT_NUMBER_FORMAT = "comma_dot"
    }
}
