package com.yourfinanceapp.rules.account

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.ledger.AccountType
import com.yourfinanceapp.rules.text.SafeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/** DEC-235: the debit card of a savings or checking account. */
class DebitCardTest {
    private fun account(type: AccountType, card: String?) = Accounts.check(AccountDefinition(name = "Bank", description = "", type = type, color = "#2E7D32", debitCard = card))
    private fun kept(type: AccountType, card: String?) = assertIs<RuleResult.Ok<AccountDefinition>>(account(type, card)).value.debitCard
    private fun refused(card: String) = assertIs<RuleResult.Rejected>(account(AccountType.SAVINGS, card)).violation

    @Test
    fun `AC-ACC-022-02 BR-ACC-027 only a savings or checking account keeps a debit card`() {
        for (type in AccountType.entries.filterNot { it.isDebt }) {
            assertEquals("Visa debit".takeIf { type == AccountType.SAVINGS || type == AccountType.CHECKING }, kept(type, "Visa debit"), type.code)
        }
        assertNull(kept(AccountType.SAVINGS, null))
    }

    @Test
    fun `AC-ACC-022-03 BR-ACC-027 the card has a name of 1 to 30 characters`() {
        assertEquals("Visa debit", kept(AccountType.CHECKING, "  Visa debit "))
        assertEquals("x".repeat(30), kept(AccountType.SAVINGS, "x".repeat(30)))
        assertEquals("BR-ACC-027" to "required", refused("   ").let { it.ruleId to it.detail })
        assertEquals("BR-ACC-027" to "at most 30 characters", refused("x".repeat(31)).let { it.ruleId to it.detail })
        assertEquals(SafeText.RULE, refused("<b>Visa</b>").ruleId)
    }
}
