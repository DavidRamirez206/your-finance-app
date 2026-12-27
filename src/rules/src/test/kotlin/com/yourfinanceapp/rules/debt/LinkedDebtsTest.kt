package com.yourfinanceapp.rules.debt

import com.yourfinanceapp.rules.RuleResult
import kotlin.test.Test
import kotlin.test.assertEquals

class LinkedDebtsTest {
    private fun detail(result: RuleResult<*>): String = (result as RuleResult.Rejected).violation.let { "${it.ruleId} ${it.detail}" }

    @Test
    fun `AC-DBT-010-02 a linked debt is lent to a friend`() {
        assertEquals(RuleResult.ok(Unit), LinkedDebts.checkFriend(isFriend = true, toSelf = false))
        assertEquals("BR-SHR-003 not_friend", detail(LinkedDebts.checkFriend(isFriend = false, toSelf = false)))
        assertEquals("BR-DBT-012 self", detail(LinkedDebts.checkFriend(isFriend = true, toSelf = true)))
    }

    @Test
    fun `AC-DBT-013-03 an adjustment never leaves the pending balance below zero`() {
        assertEquals(RuleResult.ok(120_000_00L), LinkedDebts.adjust(150_000_00, -30_000_00))
        assertEquals(RuleResult.ok(0L), LinkedDebts.adjust(150_000_00, -150_000_00))
        assertEquals(RuleResult.ok(160_000_00L), LinkedDebts.adjust(150_000_00, 10_000_00))
        assertEquals("BR-DBT-013 below_zero", detail(LinkedDebts.adjust(150_000_00, -200_000_00)))
        assertEquals("BR-DBT-013 zero", detail(LinkedDebts.adjust(150_000_00, 0)))
    }

    @Test
    fun `AC-DBT-013-04 the currency of an accepted linked debt does not change`() {
        assertEquals(RuleResult.ok(Unit), LinkedDebts.checkCurrencyChange("COP", null))
        assertEquals(RuleResult.ok(Unit), LinkedDebts.checkCurrencyChange("COP", " cop "))
        assertEquals("BR-DBT-013 currency", detail(LinkedDebts.checkCurrencyChange("COP", "USD")))
    }

    @Test
    fun `BR-DBT-013 a proposal or a debt is answered by the other side, once`() {
        assertEquals(RuleResult.ok(Unit), LinkedDebts.checkProposalAnswer(proposerIsMe = false, pending = true))
        assertEquals("BR-DBT-013 own_proposal", detail(LinkedDebts.checkProposalAnswer(proposerIsMe = true, pending = true)))
        assertEquals("BR-DBT-013 answered", detail(LinkedDebts.checkProposalAnswer(proposerIsMe = false, pending = false)))
        assertEquals(RuleResult.ok(Unit), LinkedDebts.checkAnswer(true))
        assertEquals("BR-DBT-013 answered", detail(LinkedDebts.checkAnswer(false)))
        assertEquals(RuleResult.ok(Unit), LinkedDebts.checkRepaymentAnswer(true))
        assertEquals("BR-DBT-014 answered", detail(LinkedDebts.checkRepaymentAnswer(false)))
        // DEC-252: never by the person who recorded it.
        assertEquals("BR-DBT-014 own_repayment", detail(LinkedDebts.checkRepaymentAnswer(true, recordedByMe = true)))
        assertEquals(LinkProposal.DUE_DATE, LinkProposal.of("due_date"))
        assertEquals(null, LinkProposal.of("currency"))
    }
}
