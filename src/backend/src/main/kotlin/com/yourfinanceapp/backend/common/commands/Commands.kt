package com.yourfinanceapp.backend.common.commands

import com.fasterxml.jackson.databind.JsonNode
import com.yourfinanceapp.rules.RuleResult
import java.time.Instant
import java.util.UUID
import org.springframework.jdbc.core.simple.JdbcClient

/** One change uploaded by a device (ADR-0002). */
data class CommandRequest(
    val commandId: UUID,
    val type: String,
    val recordedAt: Instant,
    val recordedZone: String,
    val deviceId: UUID? = null,
    val payload: JsonNode,
)

/** `accepted` with what the server assigned, or `rejected` with the broken rule. */
data class CommandResponse(
    val outcome: String,
    val replayed: Boolean? = null,
    val result: Map<String, Any?>? = null,
    val ruleId: String? = null,
    val messageKey: String? = null,
    val details: Map<String, Any?>? = null,
) {
    companion object {
        const val ACCEPTED = "accepted"
        const val REJECTED = "rejected"
    }
}

/**
 * What a handler needs: the user's transaction, who and when. [jointAccountId] is set when the command
 * came online through the endpoint of that joint account (ADR-0027), the only way to write one.
 */
class CommandContext(
    val db: JdbcClient,
    val userId: UUID,
    val request: CommandRequest,
    val receivedAt: Instant,
    val jointAccountId: UUID? = null,
) {
    val online: Boolean get() = jointAccountId != null
}

/**
 * Looks at the user's data after a command of one of its [types] was applied, inside the same database
 * transaction: alerts that depend on several commands (budgets, goals) are evaluated in one place.
 */
interface CommandObserver {
    val types: Set<String>

    fun after(context: CommandContext)
}

/** Handles one command type inside the user's database transaction. */
interface CommandHandler {
    val type: String

    /** Applies the change and returns what the server assigned; throws [CommandRejected] on a broken rule. */
    fun handle(context: CommandContext): Map<String, Any?>

    /**
     * Shared things (ADR-0030) whose rows the command writes, read from the payload before the transaction
     * starts: the transaction also takes their locks, after the user's, so the change feed of every member
     * stays in order (ADR-0002). A payload without them is refused later, when the handler reads it.
     */
    fun sharedThings(request: CommandRequest): Collection<UUID> = emptyList()
}

/**
 * A business rejection: the rule id travels to the device, which shows a translated message
 * (`error.<rule id>` plus an optional [reason]). [details] carry data to show, never free text.
 */
class CommandRejected(val ruleId: String, val reason: String? = null, val details: Map<String, Any?> = emptyMap()) :
    RuntimeException(ruleId) {
    val messageKey: String
        get() = "error." + ruleId.lowercase().replace('-', '_') + (reason?.let { ".$it" } ?: "")
}

/** The value of a rule check, or the rejection of the command. */
fun <T> RuleResult<T>.orReject(): T = when (this) {
    is RuleResult.Ok -> value
    is RuleResult.Rejected -> throw CommandRejected(violation.ruleId)
}

/** Like [orReject], when the rule can stop for several reasons and each has its own text: its detail is the message key. */
fun <T> RuleResult<T>.orRejectWithReason(): T = when (this) {
    is RuleResult.Ok -> value
    // Some checks, such as that of an amount, explain themselves in a sentence, which is no key.
    is RuleResult.Rejected -> throw CommandRejected(violation.ruleId, violation.detail?.takeIf(KEY::matches))
}

private val KEY = Regex("[a-z0-9_]+")
