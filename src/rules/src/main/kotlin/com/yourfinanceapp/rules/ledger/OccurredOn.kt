package com.yourfinanceapp.rules.ledger

import com.yourfinanceapp.rules.RuleResult
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * BR-TRX-030 (DEC-258): the day a transaction really happened, when it was recorded later. It places the transaction in
 * the history, the statistics and the budgets. The order of recording, which says which one is the latest of an account
 * (BR-TRX-009), never depends on it.
 */
object OccurredOn {
    const val RULE = "BR-TRX-030"

    /** How many days before it is recorded a transaction may have happened. */
    const val MAX_DAYS = 30L

    /** The day to keep: null when it is the day of [recordedAt] itself, which needs none. */
    fun check(day: LocalDate?, recordedAt: Instant, zone: String): RuleResult<LocalDate?> {
        val recorded = recordedAt.atZone(ZoneId.of(zone)).toLocalDate()
        return when {
            day == null || day == recorded -> RuleResult.ok(null)
            day.isAfter(recorded) -> RuleResult.rejected(RULE, "the date is in the future")
            day.isBefore(recorded.minusDays(MAX_DAYS)) -> RuleResult.rejected(RULE, "the date is more than 30 days ago")
            else -> RuleResult.ok(day)
        }
    }

    /** When it happened: [day] at the time of the day it was recorded, so those of one day keep their order; `app.happened_at` in the database. */
    fun instant(day: LocalDate?, recordedAt: Instant, zone: String): Instant =
        if (day == null) recordedAt else recordedAt.atZone(ZoneId.of(zone)).let { it.toLocalTime().let(day::atTime).atZone(it.zone).toInstant() }
}
