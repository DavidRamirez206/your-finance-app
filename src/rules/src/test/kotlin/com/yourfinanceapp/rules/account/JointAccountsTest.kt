package com.yourfinanceapp.rules.account

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.ledger.AccountType
import com.yourfinanceapp.rules.ledger.TransactionType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class JointAccountsTest {
    private fun rejected(result: RuleResult<*>) = assertIs<RuleResult.Rejected>(result).violation.let { it.ruleId to it.detail }

    @Test
    fun `AC-ACC-016-02 debt accounts are not shareable`() {
        assertEquals("BR-ACC-018" to "debt_account", rejected(JointAccounts.checkShareable(AccountType.CREDIT_CARD, false)))
    }

    @Test
    fun `AC-ACC-016-04 every other type can be joint, a mortgage cannot`() {
        AccountType.entries.filterNot { it.isDebt }.forEach { assertIs<RuleResult.Ok<*>>(JointAccounts.checkShareable(it, false)) }
        assertEquals("BR-ACC-018" to "debt_account", rejected(JointAccounts.checkShareable(AccountType.MORTGAGE, false)))
        assertEquals("BR-ACC-018" to "debt_account", rejected(JointAccounts.checkShareable(AccountType.LOAN, false)))
    }

    @Test
    fun `AC-ACC-016-03 never with a group`() {
        assertEquals("BR-ACC-018" to "shared_with_group", rejected(JointAccounts.checkShareable(AccountType.SAVINGS, true)))
        assertEquals("BR-ACC-018" to "joint_account", rejected(JointAccounts.checkShareWithGroup(true)))
        assertIs<RuleResult.Ok<*>>(JointAccounts.checkShareWithGroup(false))
    }

    @Test
    fun `AC-ACC-017-07 no incomes in a joint account`() {
        assertEquals("BR-ACC-019" to "income", rejected(JointAccounts.checkRecord(TransactionType.INCOME, intoJoint = true)))
        assertIs<RuleResult.Ok<*>>(JointAccounts.checkRecord(TransactionType.INCOME, intoJoint = false))
        assertIs<RuleResult.Ok<*>>(JointAccounts.checkRecord(TransactionType.TRANSFER, intoJoint = true))
        assertIs<RuleResult.Ok<*>>(JointAccounts.checkRecord(TransactionType.EXPENSE, intoJoint = false))
    }

    @Test
    fun `AC-ACC-018-01 only the author`() {
        assertEquals("BR-ACC-021" to "not_author", rejected(JointAccounts.checkAuthor("luis", "ana")))
        assertEquals("BR-ACC-021" to "not_author", rejected(JointAccounts.checkAuthor(null, "ana")))
        assertIs<RuleResult.Ok<*>>(JointAccounts.checkAuthor("ana", "ana"))
    }

    @Test
    fun `BR-ACC-026 leaving with active planned payments is refused`() {
        assertEquals("BR-ACC-026" to "planned_payments", rejected(JointAccounts.checkLeave(2)))
        assertIs<RuleResult.Ok<*>>(JointAccounts.checkLeave(0))
    }

    @Test
    fun `AC-ACC-017-06 an outflow posts its event, money in posts nothing`() {
        assertEquals(JointEvent.SPENT, JointAccounts.event(TransactionType.EXPENSE, fromJoint = true))
        assertEquals(JointEvent.WITHDREW, JointAccounts.event(TransactionType.TRANSFER, fromJoint = true))
        assertNull(JointAccounts.event(TransactionType.TRANSFER, fromJoint = false))
        assertNull(JointAccounts.event(TransactionType.INCOME, fromJoint = true))
        assertEquals("spent", JointEvent.SPENT.code)
    }

    @Test
    fun `BR-SHR-010 a transfer in is told, not in the activity`() {
        assertEquals(JointActivity.INFLOW, JointAccounts.activity(fromJoint = false, intoJoint = true))
        assertEquals(JointActivity.OUTFLOW, JointAccounts.activity(fromJoint = true, intoJoint = true))
        assertNull(JointAccounts.activity(fromJoint = false, intoJoint = false))
    }
}
