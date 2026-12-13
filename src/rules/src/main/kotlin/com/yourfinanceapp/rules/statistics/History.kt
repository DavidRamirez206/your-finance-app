package com.yourfinanceapp.rules.statistics

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/** A credit limit set at [effectiveAt] (DEC-164). */
data class LimitChange(val effectiveAt: Instant, val limitMinor: Long)

/** BR-STA-009, DEC-164: the limit of a credit card on each day. */
object CreditLimits {
    /**
     * The id of a limit change, the same on the device that made it and on the server: derived from the
     * account and the effective time in milliseconds.
     */
    fun changeId(accountId: String, effectiveAt: Instant): String =
        UUID.nameUUIDFromBytes("credit-limit:$accountId:${effectiveAt.toEpochMilli()}".toByteArray()).toString()

    /**
     * The limit in force at the end of [day] in [zone]: the latest change at or before that moment;
     * [currentMinor] for a day before the first change, or when there is none.
     */
    fun limitOn(day: LocalDate, zone: ZoneId, changes: Collection<LimitChange>, currentMinor: Long): Long {
        val endOfDay = day.plusDays(1).atStartOfDay(zone).toInstant()
        return changes.filter { it.effectiveAt.isBefore(endOfDay) }.maxByOrNull { it.effectiveAt }?.limitMinor ?: currentMinor
    }
}

/** A change of a debt's outstanding amount at [at]: negative for a repayment, positive for an increase or an adjustment up. */
data class DebtDelta(val at: Instant, val deltaMinor: Long)

/** BR-STA-015, DEC-165: a debt's outstanding amount as it stood at the end of a day. */
object DebtHistory {
    /**
     * Today's [outstandingMinor] without the [deltas] made after the end of [day]; 0 when the debt was
     * created ([createdAt]) after that day. Never below 0.
     */
    fun outstandingAt(day: LocalDate, zone: ZoneId, createdAt: Instant, outstandingMinor: Long, deltas: Collection<DebtDelta>): Long {
        val endOfDay = day.plusDays(1).atStartOfDay(zone).toInstant()
        if (!createdAt.isBefore(endOfDay)) return 0
        return maxOf(0L, outstandingMinor - deltas.filter { !it.at.isBefore(endOfDay) }.sumOf { it.deltaMinor })
    }
}
