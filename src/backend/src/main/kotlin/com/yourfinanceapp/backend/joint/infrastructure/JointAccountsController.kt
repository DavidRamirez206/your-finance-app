package com.yourfinanceapp.backend.joint.infrastructure

import com.yourfinanceapp.backend.accounts.application.AlertWatcher
import com.yourfinanceapp.backend.common.commands.CommandProcessor
import com.yourfinanceapp.backend.common.commands.CommandRequest
import com.yourfinanceapp.backend.common.commands.CommandResponse
import com.yourfinanceapp.backend.common.commands.MalformedPayload
import com.yourfinanceapp.backend.common.commands.UnknownCommandType
import com.yourfinanceapp.backend.common.db.UserTransaction
import com.yourfinanceapp.backend.common.events.ChangeNotices
import com.yourfinanceapp.backend.common.security.CurrentUser
import com.yourfinanceapp.backend.common.web.Outcomes
import com.yourfinanceapp.backend.common.web.Refusal
import com.yourfinanceapp.backend.common.web.done
import com.yourfinanceapp.backend.common.web.refused
import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.notification.BalanceAlerts
import jakarta.servlet.http.HttpServletRequest
import java.util.UUID
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

/** A member's own balance alerts on a joint account (FR-ACC-020). */
data class MemberAlertsBody(
    val minAlertEnabled: Boolean = false,
    val minAlertThresholdMinor: Long? = null,
    val maxAlertEnabled: Boolean = false,
    val maxAlertThresholdMinor: Long? = null,
)

/**
 * Online writes to a joint account (ADR-0027, BR-ACC-020): the device sends the command, waits for the
 * answer and only then stores it; nothing goes through its outbox. The same command contract as
 * `/v1/commands`, idempotent by command id, with the account's lock taken after the user's. The other
 * members' devices are told to download at once.
 */
@RestController
class JointAccountsController(
    private val processor: CommandProcessor,
    private val userTransaction: UserTransaction,
    private val notices: ChangeNotices,
    private val alerts: AlertWatcher,
) {
    @PostMapping("/v1/joint-accounts/{id}/transactions")
    fun write(@PathVariable id: UUID, @RequestBody command: CommandRequest, request: HttpServletRequest): ResponseEntity<CommandResponse> {
        if (command.type !in TYPES) throw UnknownCommandType(command.type)
        val userId = CurrentUser.of(request)
        val response = processor.process(userId, command, jointAccountId = id)
        if (response.outcome == CommandResponse.ACCEPTED && response.replayed != true) notices.announce(others(userId, id))
        val status = if (response.outcome == CommandResponse.ACCEPTED) HttpStatus.OK else HttpStatus.UNPROCESSABLE_ENTITY
        return ResponseEntity.status(status).body(response)
    }

    /** FR-ACC-020, BR-ACC-006, BR-ACC-007: a member who is not the owner sets their own alerts; the owner edits the account. */
    @PutMapping("/v1/joint-accounts/{id}/alerts")
    fun alerts(@PathVariable id: UUID, @RequestBody body: MemberAlertsBody, request: HttpServletRequest): ResponseEntity<Any> {
        val userId = CurrentUser.of(request)
        val min = if (body.minAlertEnabled) BalanceAlerts.checkMinimumThreshold(body.minAlertThresholdMinor) else RuleResult.ok(body.minAlertThresholdMinor ?: 0)
        if (min is RuleResult.Rejected) return Outcomes.refusal(Refusal(min.violation.ruleId, "threshold"))
        val max = if (body.maxAlertEnabled) BalanceAlerts.checkMaximumThreshold(body.maxAlertThresholdMinor) else RuleResult.ok(body.maxAlertThresholdMinor)
        if (max is RuleResult.Rejected) return Outcomes.refusal(Refusal(max.violation.ruleId, "threshold"))
        val outcome = userTransaction.run(userId, shared = listOf(id)) { db ->
            val role = db.sql("select role from app.membership where kind = 'account' and thing_id = ? and user_id = ?")
                .params(id, userId).query(String::class.java).list().firstOrNull()
            when (role) {
                null -> refused("BR-XCT-008", "not_found", notFound = true)
                "owner" -> refused("BR-SHR-001", "owner")
                else -> {
                    db.sql(
                        """
                        insert into app.account_member_setting (account_id, user_id, min_alert_enabled, min_alert_threshold_minor, max_alert_enabled, max_alert_threshold_minor)
                        values (?, ?, ?, ?, ?, ?)
                        on conflict (account_id, user_id) do update set min_alert_enabled = excluded.min_alert_enabled,
                          min_alert_threshold_minor = excluded.min_alert_threshold_minor, max_alert_enabled = excluded.max_alert_enabled,
                          max_alert_threshold_minor = excluded.max_alert_threshold_minor
                        """,
                    ).params(
                        id, userId, body.minAlertEnabled, (min as RuleResult.Ok).value.takeIf { body.minAlertEnabled },
                        body.maxAlertEnabled, (max as RuleResult.Ok).value.takeIf { body.maxAlertEnabled },
                    ).update()
                    alerts.memberSettingsChanged(db, userId, id)
                    done(Unit)
                }
            }
        }
        return Outcomes.respond(outcome) { ResponseEntity.noContent().build() }
    }

    private fun others(userId: UUID, accountId: UUID): Set<UUID> = userTransaction.run(userId) { db ->
        db.sql("select user_id from app.membership where kind = 'account' and thing_id = ?").param(accountId).query(UUID::class.java).set() - userId
    }

    @ExceptionHandler(UnknownCommandType::class, HttpMessageNotReadableException::class, MalformedPayload::class)
    fun malformed(): ResponseEntity<Map<String, String>> = ResponseEntity.badRequest().body(mapOf("error" to "malformed_command"))

    companion object {
        /** The commands that write transactions of a joint account (FR-ACC-017, FR-ACC-018, BR-ACC-022). */
        val TYPES = setOf(
            "AcceptPlanShare",
            "RecordTransaction", "EditTransaction", "ReclassifyTransaction", "DeleteTransaction", "RefundExpense", "RecordCardCashback", "ConfirmOccurrence", "PrepayOccurrences", "PayCard",
            // FR-PLN-009 to FR-PLN-011: shared fixed expenses are written online through their joint account.
            "CreatePlannedPayment", "UpdatePlannedPayment", "DeletePlannedPayment", "ConfirmPlanShare", "PaySharedOccurrence", "SkipOccurrence",
            // DEC-220: closing it depends on what the other members did meanwhile.
            "DisableAccount", "DeleteAccount",
        )
    }
}
