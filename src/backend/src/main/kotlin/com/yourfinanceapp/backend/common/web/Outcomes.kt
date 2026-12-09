package com.yourfinanceapp.backend.common.web

import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity

/**
 * A step that did not happen: the rule and the reason the app translates; [notFound] when nothing exists;
 * [details] the values the message names (a count, for instance).
 */
data class Refusal(val ruleId: String, val reason: String, val notFound: Boolean = false, val details: Map<String, Any> = emptyMap())

/** The outcome of a step that needs the server (social and sharing calls, BR-XCT-009). */
sealed interface Outcome<out T> {
    data class Done<T>(val value: T) : Outcome<T>

    data class Refused(val refusal: Refusal) : Outcome<Nothing>
}

fun <T> done(value: T): Outcome<T> = Outcome.Done(value)

fun refused(ruleId: String, reason: String, notFound: Boolean = false, details: Map<String, Any> = emptyMap()): Outcome<Nothing> =
    Outcome.Refused(Refusal(ruleId, reason, notFound, details))

/**
 * BR-XCT-017: a refusal travels as data, never as text: the rule id and the message key
 * `error.<rule id>.<reason>`. 404 when nothing exists for the user, 429 for a limit of time, 422 otherwise.
 */
object Outcomes {
    fun <T> respond(outcome: Outcome<T>, ok: (T) -> ResponseEntity<Any>): ResponseEntity<Any> = when (outcome) {
        is Outcome.Done -> ok(outcome.value)
        is Outcome.Refused -> refusal(outcome.refusal)
    }

    fun refusal(refusal: Refusal): ResponseEntity<Any> {
        val status = when {
            refusal.notFound -> HttpStatus.NOT_FOUND
            refusal.reason.startsWith("too_many") -> HttpStatus.TOO_MANY_REQUESTS
            else -> HttpStatus.UNPROCESSABLE_ENTITY
        }
        val body = mapOf("ruleId" to refusal.ruleId, "messageKey" to "error." + refusal.ruleId.lowercase().replace('-', '_') + "." + refusal.reason)
        return ResponseEntity.status(status).body(if (refusal.details.isEmpty()) body else body + ("details" to refusal.details))
    }
}
