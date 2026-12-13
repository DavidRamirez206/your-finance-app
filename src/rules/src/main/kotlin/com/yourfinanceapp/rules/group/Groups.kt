package com.yourfinanceapp.rules.group

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.money.Money
import com.yourfinanceapp.rules.text.TextLimits
import java.math.BigDecimal

/** A group's own data as it is stored (FR-GRP-001). */
data class GroupFields(val name: String, val color: String)

/** BR-GRP-003: how an expense is divided. */
enum class SplitMode(val code: String) {
    EQUAL("equal"),
    AMOUNTS("amounts"),
    PERCENTAGES("percentages"),
    ;

    companion object {
        fun of(code: String?): SplitMode? = entries.firstOrNull { it.code == code }
    }
}

/** A member chosen for a split, with the amount or the percentage the mode needs. */
data class ShareRequest(val userId: String, val amountMinor: Long? = null, val percent: BigDecimal? = null)

/** A member's share of a split, in the expense's currency. */
data class Share(val userId: String, val amountMinor: Long)

/** BR-GRP-001: who someone is in a group. */
enum class GroupRole { OWNER, MEMBER, NONE }

/** Groups (FR-GRP-001 to FR-GRP-007). */
object Groups {
    const val RULE = "BR-GRP-001"
    const val SPLIT_RULE = "BR-GRP-003"

    /** DEC-209: a split with friends outside a group asks 1 to 9 of them. */
    const val MAX_FRIENDS_IN_SPLIT = 9
    private val colorCode = Regex("^#[0-9A-Fa-f]{6}$")
    private val hundred = BigDecimal(100)

    /** FR-GRP-001: a name of 1–30 characters and a color `#RRGGBB`, stored in uppercase. */
    fun checkGroup(name: String, color: String?): RuleResult<GroupFields> {
        val checkedName = TextLimits.checkRequired(name, TextLimits.NAME, RULE)
        if (checkedName is RuleResult.Rejected) return checkedName
        if (color == null || !colorCode.matches(color)) return RuleResult.rejected(RULE, "color")
        return RuleResult.ok(GroupFields((checkedName as RuleResult.Ok).value, color.uppercase()))
    }

    /** BR-GRP-001: only the owner changes the group, removes members or deletes it. */
    fun checkOwner(role: GroupRole): RuleResult<Unit> = when (role) {
        GroupRole.OWNER -> RuleResult.ok(Unit)
        GroupRole.MEMBER -> RuleResult.rejected("BR-SHR-001", "not_owner")
        GroupRole.NONE -> RuleResult.rejected("BR-XCT-008", "not_found")
    }

    /** BR-GRP-002: only members share, attach, budget and split in a group. */
    fun checkMember(role: GroupRole): RuleResult<Unit> =
        if (role == GroupRole.NONE) RuleResult.rejected("BR-XCT-008", "not_found") else RuleResult.ok(Unit)

    /**
     * BR-GRP-003: the shares of a split of [amountMinor] paid by [payerId]. Every share is greater than 0
     * and they add up exactly to the amount; each member appears once, and someone besides the payer is in
     * it. In an equal split, and in the rounding of percentages, the cents left over go one each to the
     * payer first and then to the others in the order given (AC-GRP-006-02).
     */
    fun split(mode: SplitMode, amountMinor: Long, payerId: String, requests: List<ShareRequest>): RuleResult<List<Share>> {
        if (requests.map { it.userId }.toSet().size != requests.size) return RuleResult.rejected(SPLIT_RULE, "repeated")
        if (requests.none { it.userId != payerId }) return RuleResult.rejected(SPLIT_RULE, "nobody")
        val ordered = requests.sortedBy { if (it.userId == payerId) 0 else 1 }
        val shares = when (mode) {
            SplitMode.EQUAL -> {
                val base = amountMinor / ordered.size
                val left = (amountMinor % ordered.size).toInt()
                ordered.mapIndexed { index, it -> Share(it.userId, base + if (index < left) 1 else 0) }
            }
            SplitMode.AMOUNTS -> {
                if (ordered.any { it.amountMinor == null }) return RuleResult.rejected(SPLIT_RULE, "amount")
                ordered.map { Share(it.userId, it.amountMinor!!) }
            }
            SplitMode.PERCENTAGES -> {
                val percents = ordered.map { it.percent ?: return RuleResult.rejected(SPLIT_RULE, "percent") }
                if (percents.any { it.signum() <= 0 || it.scale() > 2 && it.stripTrailingZeros().scale() > 2 }) {
                    return RuleResult.rejected(SPLIT_RULE, "percent")
                }
                if (percents.fold(BigDecimal.ZERO, BigDecimal::add).compareTo(hundred) != 0) return RuleResult.rejected(SPLIT_RULE, "sum")
                val rounded = percents.map { Money.toMinor(Money.fromMinor(amountMinor).multiply(it).divide(hundred)) }
                var left = amountMinor - rounded.sum()
                ordered.mapIndexed { index, it ->
                    val step = when {
                        left > 0 -> 1L
                        left < 0 -> -1L
                        else -> 0L
                    }
                    left -= step
                    Share(it.userId, rounded[index] + step)
                }
            }
        }
        if (shares.any { it.amountMinor <= 0 }) return RuleResult.rejected(SPLIT_RULE, "amount")
        if (shares.sumOf { it.amountMinor } != amountMinor) return RuleResult.rejected(SPLIT_RULE, "sum")
        return RuleResult.ok(shares)
    }

    /** DEC-138: the payer cancels a split only while no other member has accepted their share. */
    fun checkCancel(acceptedByOthers: Int): RuleResult<Unit> =
        if (acceptedByOthers == 0) RuleResult.ok(Unit) else RuleResult.rejected(SPLIT_RULE, "accepted")

    /** BR-GRP-003: a share is answered once. */
    fun checkAnswer(state: String): RuleResult<Unit> =
        if (state == "pending") RuleResult.ok(Unit) else RuleResult.rejected(SPLIT_RULE, "answered")
}
