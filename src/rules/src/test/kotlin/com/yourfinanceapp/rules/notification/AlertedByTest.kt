package com.yourfinanceapp.rules.notification

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** BR-NOT-006: an alert is told by what makes it true, never by turning it on. */
class AlertedByTest {
    @Test
    fun `BR-NOT-006 saving the alert itself tells nothing`() {
        assertFalse("UpdateAccount" in AlertedBy.BALANCE)
        assertFalse("CreateAccount" in AlertedBy.BALANCE)
        assertFalse("CreateBudget" in AlertedBy.BUDGETS)
        assertFalse("UpdateBudget" in AlertedBy.BUDGETS)
    }

    @Test
    fun `BR-NOT-006 whatever moves money is looked at for the balances and the goals`() {
        assertTrue(AlertedBy.GOALS.containsAll(AlertedBy.BALANCE))
        // A goal can be reached by saving it with less to save (FR-GOL-006).
        assertTrue("UpdateGoal" in AlertedBy.GOALS)
        // BR-GOL-010: a goal created with half of its target did not get there.
        assertTrue("CreateGoal" in AlertedBy.GOALS)
        assertFalse("CreateGoal" in AlertedBy.GOAL_HALFWAY)
        assertTrue(AlertedBy.GOAL_HALFWAY.containsAll(AlertedBy.BALANCE + "UpdateGoal"))
        // BR-ACC-006: what goes to a pocket can no longer be used.
        assertTrue("MovePocketMoney" in AlertedBy.BALANCE)
        // Another category or tag changes what a budget counts, not a balance.
        assertTrue("ReclassifyTransaction" in AlertedBy.BUDGETS)
        assertFalse("ReclassifyTransaction" in AlertedBy.BALANCE)
    }
}
