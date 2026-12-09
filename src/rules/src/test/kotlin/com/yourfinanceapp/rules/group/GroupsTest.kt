package com.yourfinanceapp.rules.group

import com.yourfinanceapp.rules.RuleResult
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals

class GroupsTest {
    private fun <T> ok(result: RuleResult<T>): T = (result as RuleResult.Ok).value

    private fun detail(result: RuleResult<*>): String = (result as RuleResult.Rejected).violation.let { "${it.ruleId} ${it.detail}" }

    @Test
    fun `AC-GRP-001-01 a group has a name and a color`() {
        assertEquals(GroupFields("Home", "#2E7D32"), ok(Groups.checkGroup(" Home ", "#2e7d32")))
        assertEquals("BR-GRP-001 color", detail(Groups.checkGroup("Home", "green")))
        assertEquals("BR-GRP-001 color", detail(Groups.checkGroup("Home", null)))
        assertEquals("BR-GRP-001", detail(Groups.checkGroup("", "#000000")).substringBefore(' '))
        assertEquals("BR-GRP-001", detail(Groups.checkGroup("x".repeat(31), "#000000")).substringBefore(' '))
    }

    @Test
    fun `BR-GRP-001 only the owner manages, only members take part`() {
        assertEquals(Unit, ok(Groups.checkOwner(GroupRole.OWNER)))
        assertEquals("BR-SHR-001 not_owner", detail(Groups.checkOwner(GroupRole.MEMBER)))
        assertEquals("BR-XCT-008 not_found", detail(Groups.checkOwner(GroupRole.NONE)))
        assertEquals(Unit, ok(Groups.checkMember(GroupRole.MEMBER)))
        assertEquals("BR-XCT-008 not_found", detail(Groups.checkMember(GroupRole.NONE)))
    }

    @Test
    fun `AC-GRP-006-01 equal split`() {
        val shares = ok(Groups.split(SplitMode.EQUAL, 15_000_000, "ana", listOf(ShareRequest("luis"), ShareRequest("ana"), ShareRequest("marta"))))
        assertEquals(listOf(Share("ana", 5_000_000), Share("luis", 5_000_000), Share("marta", 5_000_000)), shares)
    }

    @Test
    fun `AC-GRP-006-02 rounding`() {
        val shares = ok(Groups.split(SplitMode.EQUAL, 10_000_000, "ana", listOf(ShareRequest("ana"), ShareRequest("luis"), ShareRequest("marta"))))
        assertEquals(listOf(Share("ana", 3_333_334), Share("luis", 3_333_333), Share("marta", 3_333_333)), shares)
        // Without the payer, the first named takes the cent.
        assertEquals(listOf(Share("luis", 3_334), Share("marta", 3_333), Share("pia", 3_333)),
            ok(Groups.split(SplitMode.EQUAL, 10_000, "ana", listOf(ShareRequest("luis"), ShareRequest("marta"), ShareRequest("pia")))))
    }

    @Test
    fun `AC-GRP-006-03 must add up`() {
        val requests = listOf(ShareRequest("ana", 6_000_000), ShareRequest("luis", 5_000_000))
        assertEquals("BR-GRP-003 sum", detail(Groups.split(SplitMode.AMOUNTS, 10_000_000, "ana", requests)))
        assertEquals(
            listOf(Share("ana", 4_000_000), Share("luis", 6_000_000)),
            ok(Groups.split(SplitMode.AMOUNTS, 10_000_000, "ana", listOf(ShareRequest("luis", 6_000_000), ShareRequest("ana", 4_000_000)))),
        )
        assertEquals("BR-GRP-003 amount", detail(Groups.split(SplitMode.AMOUNTS, 100, "ana", listOf(ShareRequest("ana", 100), ShareRequest("luis", 0)))))
        assertEquals("BR-GRP-003 amount", detail(Groups.split(SplitMode.AMOUNTS, 100, "ana", listOf(ShareRequest("luis")))))
    }

    @Test
    fun `BR-GRP-003 percentages add up to 100 and round to the cent`() {
        fun p(user: String, value: String) = ShareRequest(user, percent = BigDecimal(value))
        assertEquals(
            listOf(Share("ana", 3_334), Share("luis", 3_333), Share("marta", 3_333)),
            ok(Groups.split(SplitMode.PERCENTAGES, 10_000, "ana", listOf(p("ana", "33.34"), p("luis", "33.33"), p("marta", "33.33")))),
        )
        // 1.01 at 50 % each: 0.505 rounds up for both, and the payer gives the cent back.
        assertEquals(listOf(Share("ana", 50), Share("luis", 51)), ok(Groups.split(SplitMode.PERCENTAGES, 101, "ana", listOf(p("ana", "50"), p("luis", "50.00")))))
        // 1.00 at 33.33 % three times and 0.01 %: the cents left go to the payer first.
        assertEquals(
            listOf(Share("ana", 34), Share("luis", 33), Share("marta", 33)),
            ok(Groups.split(SplitMode.PERCENTAGES, 100, "ana", listOf(p("ana", "33.34"), p("luis", "33.33"), p("marta", "33.33")))),
        )
        assertEquals("BR-GRP-003 sum", detail(Groups.split(SplitMode.PERCENTAGES, 100, "ana", listOf(p("ana", "50"), p("luis", "49")))))
        assertEquals("BR-GRP-003 percent", detail(Groups.split(SplitMode.PERCENTAGES, 100, "ana", listOf(p("ana", "100.5"), p("luis", "-0.5")))))
        assertEquals("BR-GRP-003 percent", detail(Groups.split(SplitMode.PERCENTAGES, 100, "ana", listOf(p("ana", "50.005"), p("luis", "49.995")))))
        assertEquals("BR-GRP-003 percent", detail(Groups.split(SplitMode.PERCENTAGES, 100, "ana", listOf(ShareRequest("ana"), p("luis", "100")))))
        assertEquals("BR-GRP-003 amount", detail(Groups.split(SplitMode.PERCENTAGES, 1, "ana", listOf(p("ana", "50"), p("luis", "50")))))
    }

    @Test
    fun `BR-GRP-003 each member once and someone besides the payer`() {
        assertEquals("BR-GRP-003 repeated", detail(Groups.split(SplitMode.EQUAL, 100, "ana", listOf(ShareRequest("luis"), ShareRequest("luis")))))
        assertEquals("BR-GRP-003 nobody", detail(Groups.split(SplitMode.EQUAL, 100, "ana", listOf(ShareRequest("ana")))))
        assertEquals("BR-GRP-003 nobody", detail(Groups.split(SplitMode.EQUAL, 100, "ana", emptyList())))
        assertEquals(SplitMode.PERCENTAGES, SplitMode.of("percentages"))
        assertEquals(null, SplitMode.of("thirds"))
    }

    @Test
    fun `DEC-138 a split is cancelled only while nobody accepted, and answered once`() {
        assertEquals(Unit, ok(Groups.checkCancel(0)))
        assertEquals("BR-GRP-003 accepted", detail(Groups.checkCancel(1)))
        assertEquals(Unit, ok(Groups.checkAnswer("pending")))
        assertEquals("BR-GRP-003 answered", detail(Groups.checkAnswer("declined")))
    }
}
