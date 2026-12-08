package com.yourfinanceapp.rules

/**
 * A broken business rule. [ruleId] is the catalog id (for example `BR-ACC-004`) that the app shows
 * through a translated message and the backend returns when it rejects a command.
 */
data class RuleViolation(val ruleId: String, val detail: String)

/** Outcome of applying a rule: a value, or the rule that prevents it. */
sealed interface RuleResult<out T> {
    data class Ok<T>(val value: T) : RuleResult<T>
    data class Rejected(val violation: RuleViolation) : RuleResult<Nothing>

    companion object {
        fun <T> ok(value: T): RuleResult<T> = Ok(value)
        fun rejected(ruleId: String, detail: String): RuleResult<Nothing> = Rejected(RuleViolation(ruleId, detail))
    }
}

/** The value, or an exception naming the broken rule. Convenient in tests and in server code. */
fun <T> RuleResult<T>.getOrThrow(): T = when (this) {
    is RuleResult.Ok -> value
    is RuleResult.Rejected -> throw RuleViolationException(violation)
}

class RuleViolationException(val violation: RuleViolation) :
    IllegalArgumentException("${violation.ruleId}: ${violation.detail}")
