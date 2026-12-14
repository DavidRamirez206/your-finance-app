package com.yourfinanceapp.rules.goal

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

    /** BR-GOL-008: the percentage reached, a whole number rounded down, from 0 to 100. */
    fun percent(savedMinor: Long, targetMinor: Long): Int {
        require(targetMinor > 0) { "BR-GOL-001: a goal target is greater than 0" }
        if (savedMinor <= 0) return 0
        return (savedMinor.toBigInteger() * 100.toBigInteger() / targetMinor.toBigInteger()).min(100.toBigInteger()).toInt()
    }

    /** BR-GOL-008: highest percentage first; the same percentage shares the place (1, 1, 3). */
    fun standings(entries: List<ChallengeEntry>): List<ChallengeStanding> {
        val ordered = entries.sortedWith(compareByDescending<ChallengeEntry> { it.percent }.thenBy { it.userId })
        return ordered.mapIndexed { index, e -> ChallengeStanding(e.userId, e.percent, ordered.indexOfFirst { it.percent == e.percent } + 1) }
    }

    /** BR-GOL-008: the challenge closes once its end date is over: the first day after it. */
    fun closes(endsOn: LocalDate, today: LocalDate): Boolean = today.isAfter(endsOn)
}
