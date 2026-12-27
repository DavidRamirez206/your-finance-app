package com.yourfinanceapp.rules.account

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.goal.GoalPocket
import com.yourfinanceapp.rules.goal.Goals
import com.yourfinanceapp.rules.ledger.AccountLimits
import com.yourfinanceapp.rules.ledger.AccountType
import com.yourfinanceapp.rules.ledger.BalanceChange
import com.yourfinanceapp.rules.money.Money
import com.yourfinanceapp.rules.statistics.Balances
import com.yourfinanceapp.rules.statistics.StatAccount
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

class PocketsTest {
    private fun rejected(result: RuleResult<*>) = assertIs<RuleResult.Rejected>(result).violation.let { it.ruleId to it.detail }

    /** "Nequi" with 500,000.00, of which "Trip" holds 200,000.00. */
    private val nequi = AccountLimits(AccountType.SAVINGS, pocketedMinor = 20_000_000)

    @Test
    fun `AC-ACC-028-03 what a pocket holds is not spent`() {
        assertEquals(30_000_000, nequi.availableMinor(50_000_000))
        assertEquals(30_000_000, Pockets.availableMinor(50_000_000, 20_000_000))
        assertEquals(RuleResult.ok(20_000_000L), BalanceChange.apply(nequi, 50_000_000, -30_000_000))
        assertEquals("BR-ACC-032" to "in_pockets", rejected(BalanceChange.apply(nequi, 50_000_000, -30_000_001)))
        assertEquals("BR-ACC-032" to "in_pockets", rejected(BalanceChange.apply(nequi, 50_000_000, -50_000_000)))
        // More than there is in the whole account.
        assertEquals("BR-ACC-004", rejected(BalanceChange.apply(nequi, 50_000_000, -50_000_001)).first)
        assertFailsWith<IllegalArgumentException> { AccountLimits(AccountType.CASH, pocketedMinor = -1) }
    }

    @Test
    fun `AC-ACC-027-02 which accounts have pockets, and how many`() {
        assertEquals(setOf(AccountType.CASH, AccountType.CHECKING, AccountType.SAVINGS), AccountType.entries.filter { it.acceptsPockets }.toSet())
        assertEquals(RuleResult.ok(Unit), Pockets.checkNew(AccountType.SAVINGS, joint = false, existing = 9))
        assertEquals("BR-ACC-032" to "too_many", rejected(Pockets.checkNew(AccountType.SAVINGS, joint = false, existing = 10)))
        assertEquals("BR-ACC-032" to "type", rejected(Pockets.checkNew(AccountType.INVESTMENT, joint = false, existing = 0)))
        assertEquals("BR-ACC-032" to "joint", rejected(Pockets.checkNew(AccountType.CASH, joint = true, existing = 0)))
    }

    @Test
    fun `AC-ACC-027-03 a pocket has a name of its own in the account`() {
        assertEquals(RuleResult.ok("Trip"), Pockets.checkName(" Trip ", listOf("Rent")))
        assertEquals("BR-ACC-032" to "duplicate", rejected(Pockets.checkName("trip", listOf("Rent", "Trip"))))
        assertEquals("BR-ACC-032", rejected(Pockets.checkName(" ", emptyList())).first)
    }

    @Test
    fun `AC-ACC-028-01 money is put in up to what is available, and AC-ACC-028-02 taken out up to what it holds`() {
        assertEquals(RuleResult.ok(50_000_000L), Pockets.put(30_000_000, 20_000_000, availableMinor = 30_000_000))
        assertEquals("BR-ACC-032" to "not_available", rejected(Pockets.put(30_000_001, 20_000_000, availableMinor = 30_000_000)))
        assertEquals(RuleResult.ok(0L), Pockets.take(20_000_000, 20_000_000))
        assertEquals("BR-ACC-032" to "not_in_pocket", rejected(Pockets.take(20_000_001, 20_000_000)))
        for (amount in listOf(0L, -1L, Money.MAX_AMOUNT_MINOR + 1)) {
            assertEquals("BR-TRX-001", rejected(Pockets.put(amount, 0, Long.MAX_VALUE)).first)
            assertEquals("BR-TRX-001", rejected(Pockets.take(amount, Long.MAX_VALUE)).first)
        }
    }

    @Test
    fun `AC-ACC-027-05 an account with pockets keeps what they need`() {
        fun change(type: AccountType = AccountType.SAVINGS, currency: Boolean = true, balance: Long = 20_000_000, pockets: Int = 1) = Pockets.checkAccountChange(pockets, 20_000_000, type, currency, balance)
        assertEquals(RuleResult.ok(Unit), change(AccountType.CHECKING))
        assertEquals("BR-ACC-032" to "type", rejected(change(AccountType.INVESTMENT)))
        assertEquals("BR-ACC-032" to "currency", rejected(change(currency = false)))
        assertEquals("BR-ACC-032" to "in_pockets", rejected(change(balance = 19_999_999)))
        assertEquals(RuleResult.ok(Unit), change(AccountType.INVESTMENT, currency = false, balance = 0, pockets = 0))
        assertEquals("BR-ACC-018" to "pockets", rejected(JointAccounts.checkShareable(AccountType.SAVINGS, sharedWithGroup = false, pockets = 1)))
    }

    @Test
    fun `AC-ACC-028-04 the money available leaves out the pockets, and the balance does not`() {
        val accounts = listOf(StatAccount("a", AccountType.SAVINGS, "COP", 50_000_000, pocketedMinor = 20_000_000), StatAccount("b", AccountType.INVESTMENT, "COP", 9))
        assertEquals(30_000_000, Balances.availableMinor(accounts))
        assertEquals(50_000_000, Balances.liquidMinor(accounts))
        assertEquals(50_000_009, Balances.overallMinor(accounts))
    }

    @Test
    fun `AC-GOL-001-06 a pocket saves for one goal, and never along with its whole account`() {
        fun link(goal: String? = null, accountGoal: String? = null, chosen: List<String> = emptyList()) = Goals.checkPocketLink(GoalPocket("p", "nequi", goal, accountGoal), "g", chosen)
        assertEquals(RuleResult.ok(Unit), link())
        assertEquals(RuleResult.ok(Unit), link(goal = "g", chosen = listOf("other")))
        assertEquals("BR-GOL-009" to "linked", rejected(link(goal = "h")))
        assertEquals("BR-GOL-009" to "account_linked", rejected(link(accountGoal = "h")))
        assertEquals("BR-GOL-009" to "account_linked", rejected(link(chosen = listOf("nequi"))))
        // The goal changes from the whole account to one of its pockets.
        assertEquals(RuleResult.ok(Unit), link(accountGoal = "g"))
        assertEquals(RuleResult.ok(Unit), Goals.checkAccountPockets(listOf("g"), "g"))
        assertEquals("BR-GOL-009" to "pocket_linked", rejected(Goals.checkAccountPockets(listOf("g", "h"), "g")))
    }
}
