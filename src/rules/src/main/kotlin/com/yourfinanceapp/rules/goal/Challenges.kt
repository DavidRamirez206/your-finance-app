package com.yourfinanceapp.rules.goal

import java.math.BigDecimal
import java.math.RoundingMode
import com.yourfinanceapp.rules.RuleResult
import java.time.LocalDate

/** A person in a challenge and the percentage reached of their goal (BR-GOL-008). */
data class ChallengeEntry(val userId: String, val percent: Int)

/** A person's place in the standings; people with the same percentage share it (BR-GOL-008). */
data class ChallengeStanding(val userId: String, val percent: Int, val place: Int)

/** Savings challenges between friends (DEC-210, FR-GOL-009 to FR-GOL-011). */
object Challenges {
    const val RULE = "BR-GOL-007"
    const val NAME_MAX = 30
    const val MIN_DAYS = 7L
    const val MAX_MONTHS = 12L

    /** 2 to 10 people counting the creator. */
    const val MAX_FRIENDS = 9

    private const val SHARE_DECIMALS = 12
    private val HUNDRED = BigDecimal(100)

    /** BR-GOL-007: the trimmed name, 1 to 30 characters. */
    fun checkName(name: String): RuleResult<String> {
        val trimmed = name.trim()
        return if (trimmed.isEmpty() || trimmed.length > NAME_MAX) RuleResult.rejected(RULE, "name") else RuleResult.ok(trimmed)
    }

    /** BR-GOL-007: the end date is from 7 days to 12 months after [today], both included. */
    fun checkEndDate(endsOn: LocalDate, today: LocalDate): RuleResult<LocalDate> =
        if (endsOn < today.plusDays(MIN_DAYS) || endsOn > today.plusMonths(MAX_MONTHS)) RuleResult.rejected(RULE, "end_date") else RuleResult.ok(endsOn)

    /** BR-GOL-007: the creator invites 1 to 9 friends. */
    fun checkInvitees(count: Int): RuleResult<Unit> = when {
        count < 1 -> RuleResult.rejected(RULE, "nobody")
        count > MAX_FRIENDS -> RuleResult.rejected(RULE, "too_many")
        else -> RuleResult.ok(Unit)
    }

    /** BR-GOL-007: a person takes part with a goal not reached that is in no other open challenge. */
    fun checkGoal(reached: Boolean, inOpenChallenge: Boolean): RuleResult<Unit> = when {
        reached -> RuleResult.rejected(RULE, "goal_reached")
        inOpenChallenge -> RuleResult.rejected(RULE, "goal_taken")
        else -> RuleResult.ok(Unit)
    }

    /** BR-GOL-007: only the creator renames or cancels a challenge, and only while it is open. */
    fun checkCreator(isCreator: Boolean, closed: Boolean): RuleResult<Unit> = when {
        !isCreator -> RuleResult.rejected(RULE, "not_creator")
        closed -> RuleResult.rejected(RULE, "closed")
        else -> RuleResult.ok(Unit)
    }

    /** BR-GOL-007: the creator cancels instead of leaving. */
    fun checkLeave(isCreator: Boolean): RuleResult<Unit> =
        if (isCreator) RuleResult.rejected(RULE, "creator_cancels") else RuleResult.ok(Unit)

    /** BR-GOL-003: the percentage a goal has reached, a whole number rounded down, from 0 to 100. */
    fun percent(savedMinor: Long, targetMinor: Long): Int = progress(savedMinor, targetMinor, BigDecimal.ZERO)

    /** BR-GOL-008: the part of the target already saved, from 0 to 1, kept when a person joins a challenge. */
    fun share(savedMinor: Long, targetMinor: Long): BigDecimal {
        require(targetMinor > 0) { "BR-GOL-001: a goal target is greater than 0" }
        return savedMinor.coerceIn(0, targetMinor).toBigDecimal().divide(targetMinor.toBigDecimal(), SHARE_DECIMALS, RoundingMode.HALF_UP)
    }

    /**
     * BR-GOL-008: of what was missing when the person joined, with [startShare] saved, the percentage saved since
     * then: a whole number rounded down, from 0 to 100. So whoever joins with a goal almost reached starts at 0 too.
     */
    fun progress(savedMinor: Long, targetMinor: Long, startShare: BigDecimal): Int {
        if (savedMinor >= targetMinor) return 100
        val missing = BigDecimal.ONE - startShare
        if (missing.signum() <= 0) return 0
        // Only a reached goal is 100: a cent less is 99.
        val advanced = (share(savedMinor, targetMinor) - startShare).max(BigDecimal.ZERO)
        // The shares are rounded: six decimals give back an exact half or third before rounding down.
        return (advanced * HUNDRED).divide(missing, 6, RoundingMode.HALF_UP).setScale(0, RoundingMode.DOWN).toInt().coerceAtMost(99)
    }

    /** BR-GOL-008: highest percentage first; the same percentage shares the place (1, 1, 3). */
    fun standings(entries: List<ChallengeEntry>): List<ChallengeStanding> {
        val ordered = entries.sortedWith(compareByDescending<ChallengeEntry> { it.percent }.thenBy { it.userId })
        return ordered.mapIndexed { index, e -> ChallengeStanding(e.userId, e.percent, ordered.indexOfFirst { it.percent == e.percent } + 1) }
    }

    /** BR-GOL-008: the challenge closes once its end date is over: the first day after it. */
    fun closes(endsOn: LocalDate, today: LocalDate): Boolean = today.isAfter(endsOn)
}
