package com.yourfinanceapp.rules.planned

import com.yourfinanceapp.rules.RuleResult
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals

class SharedPlansTest {
    private fun <T> ok(result: RuleResult<T>): T = (result as RuleResult.Ok).value

    private fun detail(result: RuleResult<*>): String = (result as RuleResult.Rejected).violation.let { "${it.ruleId} ${it.detail}" }

    private val ana = PlanMember("ana", owner = true, joinedAt = Instant.parse("2026-03-10T00:00:00Z"))
    private val luis = PlanMember("luis", owner = false, joinedAt = Instant.parse("2026-03-01T00:00:00Z"))
    private val marta = PlanMember("marta", owner = false, joinedAt = Instant.parse("2026-03-05T00:00:00Z"))

    @Test
    fun `AC-PLN-009-01 equal parts among the members`() {
        assertEquals(
            listOf(PlanShare("ana", 50_000_000), PlanShare("luis", 50_000_000), PlanShare("marta", 50_000_000)),
            SharedPlans.shares(PlanSplit.EQUAL, 150_000_000, listOf(marta, luis, ana), emptyMap()),
        )
        assertEquals(PlanSplit.EQUAL, PlanSplit.of("equal"))
        assertEquals(null, PlanSplit.of("thirds"))
    }

    @Test
    fun `AC-PLN-009-06 the cents left go by seniority, the owner first`() {
        assertEquals(
            listOf(PlanShare("ana", 3_334), PlanShare("luis", 3_333), PlanShare("marta", 3_333)),
            SharedPlans.shares(PlanSplit.EQUAL, 10_000, listOf(marta, luis, ana), emptyMap()),
        )
        assertEquals(listOf("ana", "luis", "marta"), SharedPlans.seniority(listOf(marta, ana, luis)).map { it.userId })
        // Two members who joined at the same time keep a fixed order.
        val twin = marta.copy(userId = "carla")
        assertEquals(listOf("carla", "marta"), SharedPlans.seniority(listOf(marta, twin)).map { it.userId })
        // Shares of zero are left out.
        assertEquals(listOf(PlanShare("ana", 1)), SharedPlans.shares(PlanSplit.EQUAL, 1, listOf(ana, luis), emptyMap()))
    }

    @Test
    fun `AC-PLN-009-02 amounts per person add up to the expense`() {
        val members = setOf("ana", "luis", "marta")
        assertEquals("BR-PLN-015 sum", detail(SharedPlans.checkPerPerson(150_000_000, mapOf("ana" to 70_000_000, "luis" to 50_000_000, "marta" to 20_000_000), members)))
        val amounts = mapOf("ana" to 80_000_000L, "luis" to 50_000_000L, "marta" to 20_000_000L)
        assertEquals(amounts, ok(SharedPlans.checkPerPerson(150_000_000, amounts, members)))
        assertEquals("BR-PLN-015 not_member", detail(SharedPlans.checkPerPerson(1, mapOf("pedro" to 1L), members)))
        assertEquals("BR-PLN-015 amount", detail(SharedPlans.checkPerPerson(0, mapOf("ana" to 1L, "luis" to -1L), members)))
        assertEquals(mapOf("ana" to 1L), ok(SharedPlans.checkPerPerson(1, mapOf("ana" to 1L, "luis" to 0L), members)))
        assertEquals(
            listOf(PlanShare("ana", 80_000_000), PlanShare("luis", 50_000_000), PlanShare("marta", 20_000_000)),
            SharedPlans.shares(PlanSplit.PER_PERSON, 150_000_000, listOf(ana, luis, marta), amounts),
        )
    }

    @Test
    fun `AC-PLN-009-05 a member leaves`() {
        // In equal parts the rest share it.
        assertEquals(
            listOf(PlanShare("ana", 75_000_000), PlanShare("luis", 75_000_000)),
            SharedPlans.shares(PlanSplit.EQUAL, 150_000_000, listOf(ana, luis), emptyMap()),
        )
        // By amount per person, the share passes to the owner.
        val amounts = mapOf("ana" to 80_000_000L, "luis" to 50_000_000L, "marta" to 20_000_000L)
        assertEquals(
            listOf(PlanShare("ana", 100_000_000), PlanShare("luis", 50_000_000)),
            SharedPlans.shares(PlanSplit.PER_PERSON, 150_000_000, listOf(ana, luis), amounts),
        )
    }

    @Test
    fun `AC-PLN-009-08 only the owner of a joint account creates and changes it`() {
        assertEquals(Unit, ok(SharedPlans.checkCreate(isJoint = true, ownsAccount = true)))
        assertEquals("BR-PLN-015 not_joint", detail(SharedPlans.checkCreate(isJoint = false, ownsAccount = true)))
        assertEquals("BR-PLN-017 owner_only", detail(SharedPlans.checkCreate(isJoint = true, ownsAccount = false)))
        assertEquals(Unit, ok(SharedPlans.checkOwner(true)))
        assertEquals("BR-PLN-017 owner_only", detail(SharedPlans.checkOwner(false)))
    }

    @Test
    fun `AC-PLN-009-09 the category of the payment`() {
        assertEquals("housing", ok(SharedPlans.paymentCategory(isOwner = true, planCategory = "housing", chosen = null, remembered = null)))
        assertEquals("home", ok(SharedPlans.paymentCategory(isOwner = false, planCategory = "housing", chosen = "home", remembered = null)))
        assertEquals("home", ok(SharedPlans.paymentCategory(isOwner = false, planCategory = "housing", chosen = null, remembered = "home")))
        assertEquals("BR-PLN-016 category", detail(SharedPlans.paymentCategory(isOwner = false, planCategory = "housing", chosen = null, remembered = null)))
    }

    @Test
    fun `AC-PLN-009-10 one payment closes the occurrence`() {
        assertEquals(Unit, ok(SharedPlans.checkPayment(pending = true)))
        assertEquals("BR-PLN-016 paid", detail(SharedPlans.checkPayment(pending = false)))
    }

    @Test
    fun `AC-PLN-010-01 a share is confirmed once, after it is accepted`() {
        assertEquals(Unit, ok(SharedPlans.checkShare(accepted = true, shareMinor = 1, alreadyConfirmed = false, occurrenceSkipped = false)))
        assertEquals("BR-PLN-015 not_accepted", detail(SharedPlans.checkShare(accepted = false, shareMinor = 1, alreadyConfirmed = false, occurrenceSkipped = false)))
        assertEquals("BR-PLN-015 no_share", detail(SharedPlans.checkShare(accepted = true, shareMinor = 0, alreadyConfirmed = false, occurrenceSkipped = false)))
        assertEquals("BR-PLN-015 confirmed", detail(SharedPlans.checkShare(accepted = true, shareMinor = 1, alreadyConfirmed = true, occurrenceSkipped = false)))
        assertEquals("BR-PLN-015 skipped", detail(SharedPlans.checkShare(accepted = true, shareMinor = 1, alreadyConfirmed = false, occurrenceSkipped = true)))
    }

    @Test
    fun `AC-PLN-009-13 without a category of the plan the owner chooses one too`() {
        assertEquals(RuleResult.rejected(SharedPlans.PAY_RULE, "category"), SharedPlans.paymentCategory(true, null, null, null))
        assertEquals(RuleResult.ok("c-home"), SharedPlans.paymentCategory(true, null, "c-home", null))
        assertEquals(RuleResult.ok("c-flat"), SharedPlans.paymentCategory(true, null, null, "c-flat"))
    }
}
