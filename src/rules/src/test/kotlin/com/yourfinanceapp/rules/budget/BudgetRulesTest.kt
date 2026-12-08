package com.yourfinanceapp.rules.budget

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.ledger.TransactionOrigin
import com.yourfinanceapp.rules.ledger.TransactionType
import com.yourfinanceapp.rules.time.Period
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class BudgetRulesTest {
    private fun d(text: String) = LocalDate.parse(text)
    private val march = Period(d("2026-03-01"), d("2026-03-31"))
    private val april = Period(d("2026-04-01"), d("2026-04-30"))
    private val unscoped = BudgetScope()

    private fun expense(
        amountMinor: Long,
        date: String = "2026-03-05",
        category: String = "groceries",
        parentCategory: String? = "food-drinks",
        account: String = "wallet",
        tags: Set<String> = emptySet(),
        type: TransactionType = TransactionType.EXPENSE,
        origin: TransactionOrigin = TransactionOrigin.MANUAL,
        deleted: Boolean = false,
        excludedAccount: Boolean = false,
        rate: String = "1",
    ) = BudgetTransaction(
        type = type,
        origin = origin,
        deleted = deleted,
        accountExcludedFromStatistics = excludedAccount,
        date = d(date),
        amountMinor = amountMinor,
        rateToBudgetCurrency = BigDecimal(rate),
        categoryId = category,
        parentCategoryId = parentCategory,
        accountId = account,
        tagIds = tags,
    )

    private fun rejectedRule(result: RuleResult<*>): String = assertIs<RuleResult.Rejected>(result).violation.ruleId

    // ---- FR-BUD-001 ----

    @Test
    fun `AC-BUD-001-01 create monthly budget counts expenses already in the period`() {
        // "Groceries" is a subcategory of the scoped "Food & drinks".
        val scope = BudgetScope(categoryIds = setOf("food-drinks"))
        val progress = Budgets.progress(80_000_000, Budgets.spentMinor(scope, march, listOf(expense(15_000_000))))
        assertEquals(15_000_000L, progress.spentMinor)
        assertEquals(65_000_000L, progress.leftMinor)
    }

    @Test
    fun `AC-BUD-001-02 no none period`() {
        assertEquals(listOf("weekly", "monthly", "yearly", "one_time"), BudgetPeriod.entries.map { it.code })
    }

    @Test
    fun `AC-BUD-001-03 one-time dates`() {
        val result = Budgets.checkDefinition("Trip", 100_000, BudgetPeriod.ONE_TIME, d("2026-06-10"), d("2026-06-01"))
        assertEquals("BR-BUD-002", rejectedRule(result))
        assertIs<RuleResult.Ok<*>>(Budgets.checkDefinition("Trip", 100_000, BudgetPeriod.ONE_TIME, d("2026-06-10"), d("2026-06-10")))
        assertEquals("BR-BUD-002", rejectedRule(Budgets.checkDefinition("Trip", 100_000, BudgetPeriod.ONE_TIME, null, null)))
    }

    @Test
    fun `AC-BUD-001-04 scope combination`() {
        val scope = BudgetScope(categoryIds = setOf("food-drinks"), accountIds = setOf("wallet"))
        val spent = Budgets.spentMinor(
            scope,
            march,
            listOf(expense(3_000_000, account = "checking"), expense(2_000_000, account = "wallet")),
        )
        assertEquals(2_000_000L, spent)
    }

    @Test
    fun `AC-BUD-001-05 amount required`() {
        assertEquals("BR-BUD-001", rejectedRule(Budgets.checkDefinition("Food", 0, BudgetPeriod.MONTHLY)))
        assertEquals("BR-BUD-001", rejectedRule(Budgets.checkDefinition("Food", 100_000_000_000, BudgetPeriod.MONTHLY)))
        assertIs<RuleResult.Ok<*>>(Budgets.checkDefinition("Food", 1, BudgetPeriod.MONTHLY))
        assertIs<RuleResult.Ok<*>>(Budgets.checkDefinition("Food", 99_999_999_999, BudgetPeriod.MONTHLY))
    }

    @Test
    fun `BR-BUD-001 name and description limits`() {
        assertEquals("BR-BUD-001", rejectedRule(Budgets.checkDefinition("  ", 1, BudgetPeriod.MONTHLY)))
        assertEquals("BR-BUD-001", rejectedRule(Budgets.checkDefinition("x".repeat(31), 1, BudgetPeriod.MONTHLY)))
        assertEquals(
            "BR-BUD-001",
            rejectedRule(Budgets.checkDefinition("Food", 1, BudgetPeriod.MONTHLY, description = "x".repeat(501))),
        )
        assertIs<RuleResult.Ok<*>>(Budgets.checkDefinition("x".repeat(30), 1, BudgetPeriod.MONTHLY, description = "x".repeat(500)))
    }

    @Test
    fun `BR-BUD-002 current period of each kind`() {
        val today = d("2026-03-18") // a Wednesday
        assertEquals(Period(d("2026-03-16"), d("2026-03-22")), Budgets.currentPeriod(BudgetPeriod.WEEKLY, today))
        // Edge case of FR-BUD-001: with start day 15, the March budget runs 2026-03-15 to 2026-04-14.
        assertEquals(Period(d("2026-03-15"), d("2026-04-14")), Budgets.currentPeriod(BudgetPeriod.MONTHLY, today, monthStartDay = 15))
        assertEquals(Period(d("2026-01-01"), d("2026-12-31")), Budgets.currentPeriod(BudgetPeriod.YEARLY, today, monthStartDay = 15))
        assertEquals(
            Period(d("2026-06-01"), d("2026-06-10")),
            Budgets.currentPeriod(BudgetPeriod.ONE_TIME, today, startDate = d("2026-06-01"), endDate = d("2026-06-10")),
        )
    }

    @Test
    fun `BR-BUD-003 tags restrict and an empty dimension does not`() {
        val scope = BudgetScope(tagIds = setOf("trip"))
        val spent = Budgets.spentMinor(
            scope,
            march,
            listOf(expense(100, tags = setOf("trip", "work")), expense(200, tags = setOf("work")), expense(400)),
        )
        assertEquals(100L, spent)
        // A scoped subcategory does not include its parent or its siblings.
        val sub = BudgetScope(categoryIds = setOf("groceries"))
        assertEquals(
            100L,
            Budgets.spentMinor(sub, march, listOf(expense(100), expense(200, category = "bar"), expense(400, category = "food-drinks", parentCategory = null))),
        )
    }

    // ---- FR-BUD-002 ----

    @Test
    fun `AC-BUD-002-02 exceeded first`() {
        val food = BudgetListItem("1", "Food", amountMinor = 1_000, spentMinor = 500, finished = false)
        val old = BudgetListItem("2", "Old trip", amountMinor = 1_000, spentMinor = 2_000, finished = true)
        val `fun` = BudgetListItem("3", "Fun", amountMinor = 1_000, spentMinor = 1_200, finished = false)
        // Finished one-time budgets come after the active ones.
        assertEquals(listOf("Fun", "Food", "Old trip"), Budgets.listOrder(listOf(food, old, `fun`)).map { it.name })
        // Inside a group the order is by name, ignoring letter case and accents.
        val group = listOf("útiles", "Zoo", "arriendo", "Ánimo").mapIndexed { i, name -> BudgetListItem("$i", name, 1_000, 0, false) }
        assertEquals(listOf("Ánimo", "arriendo", "útiles", "Zoo"), Budgets.listOrder(group).map { it.name })
    }

    // ---- FR-BUD-003 ----

    @Test
    fun `AC-BUD-003-01 transfers and debts excluded`() {
        val spent = Budgets.spentMinor(
            unscoped,
            march,
            listOf(
                expense(10_000_000),
                expense(50_000_000, type = TransactionType.TRANSFER),
                expense(20_000_000, origin = TransactionOrigin.DEBT),
            ),
        )
        assertEquals(10_000_000L, spent)
    }

    @Test
    fun `AC-BUD-003-02 interest counts`() {
        // A confirmed installment: the principal is a transfer to the card, the interest an expense.
        val spent = Budgets.spentMinor(
            unscoped,
            march,
            listOf(
                expense(10_000_000, type = TransactionType.TRANSFER, origin = TransactionOrigin.INSTALLMENT),
                expense(2_400_000, origin = TransactionOrigin.INSTALLMENT),
            ),
        )
        assertEquals(2_400_000L, spent)
    }

    @Test
    fun `AC-BUD-003-03 currency conversion`() {
        // 20.00 USD on 2026-03-05 when 1 USD = 4,000.00 COP
        assertEquals(8_000_000L, Budgets.spentMinor(unscoped, march, listOf(expense(2_000, rate = "4000"))))
    }

    @Test
    fun `AC-BUD-003-04 excluded account`() {
        assertEquals(0L, Budgets.spentMinor(unscoped, march, listOf(expense(5_000, excludedAccount = true))))
    }

    @Test
    fun `BR-BUD-004 deleted expenses, income and other periods do not count`() {
        val spent = Budgets.spentMinor(
            unscoped,
            march,
            listOf(
                expense(1, deleted = true),
                expense(2, type = TransactionType.INCOME),
                expense(8, date = "2026-02-28"),
                expense(16, date = "2026-04-01"),
                expense(32, date = "2026-03-01"),
                expense(64, date = "2026-03-31"),
            ),
        )
        assertEquals(96L, spent)
    }

    @Test
    fun `BR-XCT-003 converted expenses are rounded once, on the total`() {
        // 0.01 × 0.5 three times is 0.015 → 0.02, not three times 0.01.
        val spent = Budgets.spentMinor(unscoped, march, List(3) { expense(1, rate = "0.5") })
        assertEquals(2L, spent)
    }

    // ---- FR-BUD-004 ----

    @Test
    fun `AC-BUD-004-01 raise the amount`() {
        assertTrue(Budgets.progress(80_000_000, 90_000_000).exceeded)
        val raised = Budgets.progress(100_000_000, 90_000_000)
        assertFalse(raised.exceeded)
        assertEquals(10_000_000L, raised.leftMinor)
        assertEquals(0, BigDecimal("90").compareTo(raised.percentUsed))
        // The percentage is exact; it is rounded only when shown.
        assertEquals(BigDecimal("33.33"), Budgets.progress(300, 100).percentUsed.setScale(2, java.math.RoundingMode.HALF_UP))
        assertTrue(Budgets.progress(300, 100).percentUsed > BigDecimal("33.33"))
    }

    // ---- FR-BUD-006 ----

    @Test
    fun `AC-BUD-006-01 projection fires`() {
        val projection = Budgets.projection(100_000_000, 40_000_000, april, today = d("2026-04-10"))
        assertEquals(120_000_000L, projection.projectedMinor)
        assertTrue(projection.atRisk)
        val outcome = Budgets.evaluateAlerts(
            100_000_000, 40_000_000, april, d("2026-04-10"), tendencyAlert = true, exceededAlert = true, BudgetAlertState(),
        )
        assertTrue(outcome.notifyTendency)
        assertFalse(outcome.notifyExceeded)
        assertEquals(BudgetAlertState(tendencyFired = true, exceededFired = false), outcome.state)
    }

    @Test
    fun `AC-BUD-006-02 too early`() {
        val day5 = Budgets.projection(100_000_000, 30_000_000, april, today = d("2026-04-05"))
        assertFalse(day5.atRisk)
        val day6 = Budgets.projection(100_000_000, 30_000_000, april, today = d("2026-04-06"))
        assertEquals(150_000_000L, day6.projectedMinor)
        assertTrue(day6.atRisk)
    }

    @Test
    fun `AC-BUD-006-03 once per period`() {
        val fired = BudgetAlertState(tendencyFired = true)
        val outcome = Budgets.evaluateAlerts(
            100_000_000, 60_000_000, april, d("2026-04-12"), tendencyAlert = true, exceededAlert = false, fired,
        )
        assertFalse(outcome.notifyTendency)
        assertEquals(fired, outcome.state)
    }

    @Test
    fun `BR-BUD-006 projection equal to the amount is not at risk`() {
        // 500,000.00 by the end of April 15 projects exactly 1,000,000.00.
        val projection = Budgets.projection(100_000_000, 50_000_000, april, today = d("2026-04-15"))
        assertEquals(100_000_000L, projection.projectedMinor)
        assertFalse(projection.atRisk)
    }

    @Test
    fun `BR-BUD-006 elapsed days include today and stay inside the period`() {
        assertEquals(1, Budgets.projection(1_000, 0, april, d("2026-04-01")).elapsedDays)
        assertEquals(30, Budgets.projection(1_000, 0, april, d("2026-04-30")).elapsedDays)
        assertEquals(30, Budgets.projection(1_000, 0, april, d("2026-05-20")).elapsedDays)
        val before = Budgets.projection(1_000, 0, april, d("2026-03-31"))
        assertEquals(0, before.elapsedDays)
        assertFalse(before.atRisk)
    }

    @Test
    fun `BR-BUD-008 tendency can fire again after the projection falls back`() {
        // The alert fired; a deleted expense brings the projection under the amount, then it rises again.
        val back = Budgets.evaluateAlerts(
            100_000_000, 20_000_000, april, d("2026-04-10"), tendencyAlert = true, exceededAlert = false, BudgetAlertState(tendencyFired = true),
        )
        assertFalse(back.notifyTendency)
        assertFalse(back.state.tendencyFired)
        val again = Budgets.evaluateAlerts(100_000_000, 40_000_000, april, d("2026-04-10"), true, false, back.state)
        assertTrue(again.notifyTendency)
    }

    @Test
    fun `BR-BUD-008 an alert turned on while its condition holds stays fired without notifying`() {
        val whileOff = Budgets.evaluateAlerts(80_000_000, 90_000_000, april, d("2026-04-10"), false, false, BudgetAlertState())
        val turnedOn = Budgets.evaluateAlerts(80_000_000, 90_000_000, april, d("2026-04-10"), false, true, whileOff.state)
        assertFalse(turnedOn.notifyExceeded)
        assertTrue(turnedOn.state.exceededFired)
        val later = Budgets.evaluateAlerts(80_000_000, 95_000_000, april, d("2026-04-11"), false, true, turnedOn.state)
        assertFalse(later.notifyExceeded)
        // Back under the amount and over it again: the next crossing notifies.
        val under = Budgets.evaluateAlerts(80_000_000, 70_000_000, april, d("2026-04-12"), false, true, later.state)
        assertTrue(Budgets.evaluateAlerts(80_000_000, 85_000_000, april, d("2026-04-13"), false, true, under.state).notifyExceeded)
    }

    @Test
    fun `BR-BUD-008 an alert that is off never notifies`() {
        val outcome = Budgets.evaluateAlerts(
            80_000_000, 90_000_000, april, d("2026-04-10"), tendencyAlert = false, exceededAlert = false, BudgetAlertState(),
        )
        assertFalse(outcome.notifyTendency)
        assertFalse(outcome.notifyExceeded)
        assertEquals(BudgetAlertState(tendencyFired = true, exceededFired = true), outcome.state)
    }

    // ---- FR-BUD-007 ----

    @Test
    fun `AC-BUD-007-01 equal is not exceeded`() {
        val outcome = Budgets.evaluateAlerts(
            80_000_000, 79_000_000 + 1_000_000, april, d("2026-04-29"), tendencyAlert = false, exceededAlert = true, BudgetAlertState(),
        )
        assertFalse(Budgets.progress(80_000_000, 80_000_000).exceeded)
        assertFalse(outcome.notifyExceeded)
    }

    @Test
    fun `AC-BUD-007-02 exceeded`() {
        val first = Budgets.evaluateAlerts(
            80_000_000, 80_000_001, april, d("2026-04-29"), tendencyAlert = false, exceededAlert = true, BudgetAlertState(),
        )
        assertTrue(first.notifyExceeded)
        // Once: a further expense in the same period does not notify again.
        val second = Budgets.evaluateAlerts(80_000_000, 80_500_000, april, d("2026-04-29"), false, true, first.state)
        assertFalse(second.notifyExceeded)
    }

    @Test
    fun `AC-BUD-007-03 fires again after dropping back`() {
        val fired = BudgetAlertState(exceededFired = true)
        val dropped = Budgets.evaluateAlerts(80_000_000, 70_000_000, april, d("2026-04-29"), false, true, fired)
        assertFalse(dropped.notifyExceeded)
        val again = Budgets.evaluateAlerts(80_000_000, 82_000_000, april, d("2026-04-29"), false, true, dropped.state)
        assertTrue(again.notifyExceeded)
        assertTrue(again.state.exceededFired)
    }
}
