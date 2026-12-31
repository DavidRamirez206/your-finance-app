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
        assertEquals(setOf(AccountType.GENERAL, AccountType.CASH, AccountType.CHECKING, AccountType.SAVINGS), AccountType.entries.filter { it.acceptsPockets }.toSet())
        assertEquals(RuleResult.ok(Unit), Pockets.checkNew(AccountType.GENERAL, joint = false, existing = 0))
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
    fun `AC-HOM-002-04 AC-STA-021-05 a general account is money to use now, and a bonus or an investment is not`() {
        val accounts = listOf(
            StatAccount("bank", AccountType.SAVINGS, "COP", 10_000_000, pocketedMinor = 4_000_000), StatAccount("wallet", AccountType.GENERAL, "COP", 20_000_000),
            StatAccount("voucher", AccountType.BONUS, "COP", 5_000_000), StatAccount("fund", AccountType.INVESTMENT, "COP", 65_000_000),
        )
        assertEquals(26_000_000, Balances.availableMinor(accounts))
        assertEquals(30_000_000, Balances.liquidMinor(accounts))
        assertEquals(0, Balances.liquidity(accounts, lentOutstandingMinor = 0)!!.compareTo(java.math.BigDecimal(30)))
        assertEquals(0, Balances.availableMinor(accounts.map { it.copy(excludedFromStatistics = true) }))
    }

    @Test
    fun `AC-ACC-002-01 a new account is general, cash, checking, savings or a credit card`() {
        assertEquals(setOf(AccountType.GENERAL, AccountType.CASH, AccountType.CHECKING, AccountType.SAVINGS, AccountType.CREDIT_CARD), AccountType.entries.filter { it.offered }.toSet())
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

    private fun percent(value: String) = java.math.BigDecimal(value)
    private fun part(id: String, percent: String, held: Long = 0, given: Long = 0, moves: Int = 0) = Pockets.IncomePart(id, percent(percent), held, given, moves)

    @Test
    fun `BR-ACC-035 the part of each income goes from 0_01 to 100 percent, and all the pockets take 100 at most`() {
        assertEquals(RuleResult.ok(null), Pockets.checkIncomePercent(null, emptyList()))
        assertEquals(RuleResult.ok(null), Pockets.checkIncomePercent(percent("0"), listOf(percent("100"))))
        assertEquals(RuleResult.ok(percent("10.00")), Pockets.checkIncomePercent(percent("10"), emptyList()))
        for (fine in listOf("0.01", "12.5", "100", "20.500")) assertIs<RuleResult.Ok<*>>(Pockets.checkIncomePercent(percent(fine), emptyList()))
        for (wrong in listOf("-1", "0.001", "100.01")) assertEquals("BR-ACC-035" to "percent", rejected(Pockets.checkIncomePercent(percent(wrong), emptyList())))
        assertIs<RuleResult.Ok<*>>(Pockets.checkIncomePercent(percent("30"), listOf(percent("50"), percent("20"))))
        assertEquals("BR-ACC-035" to "total", rejected(Pockets.checkIncomePercent(percent("30.01"), listOf(percent("50"), percent("20")))))
    }

    @Test
    fun `AC-ACC-031-01 each pocket takes its part of the income, rounded down`() {
        // 1,000,000.00: 10 % to "Trip" and 33.33 % to "Rent".
        val moves = Pockets.shareIncome("t-1", 100_000_000, listOf(part("trip", "10", held = 500), part("rent", "33.33")))
        assertEquals(listOf(Triple("trip", 10_000_000L, 10_000_500L), Triple("rent", 33_330_000L, 33_330_000L)), moves.map { Triple(it.pocketId, it.deltaMinor, it.afterMinor) })
        // Three parts of 33.33 % of 1.00 leave 0.01 available; of 0.01 there is nothing to share.
        assertEquals(33, Pockets.incomePartMinor(100, percent("33.33")))
        assertEquals(emptyList(), Pockets.shareIncome("t-1", 1, listOf(part("trip", "50"))))
        assertEquals(99_999_999_999, Pockets.incomePartMinor(99_999_999_999, percent("100")))
    }

    @Test
    fun `AC-ACC-031-03 a corrected or deleted income corrects what it left, up to what the pocket still holds`() {
        fun delta(income: Long?, held: Long) = Pockets.shareIncome("t-1", income, listOf(part("trip", "10", held, given = 10_000, moves = 1))).singleOrNull()?.deltaMinor
        assertEquals(10_000, delta(200_000, held = 10_000))
        assertEquals(-5_000, delta(50_000, held = 10_000))
        assertEquals(null, delta(100_000, held = 10_000))
        assertEquals(-10_000, delta(null, held = 12_000))
        // The user took part of it out: only what is left goes back.
        assertEquals(-3_000, delta(null, held = 3_000))
        assertEquals(null, delta(null, held = 0))
    }

    @Test
    fun `BR-ACC-035 each move of an income has an id of its own, the same everywhere`() {
        val ids = listOf(Pockets.moveId("t-1", "p-1", 0), Pockets.moveId("t-1", "p-1", 1), Pockets.moveId("t-1", "p-2", 0), Pockets.moveId("t-2", "p-1", 0))
        assertEquals(4, ids.toSet().size)
        assertEquals(ids.first(), Pockets.shareIncome("t-1", 100, listOf(part("p-1", "10"))).single().id)
    }

    @Test
    fun `AC-ACC-027-06 only an empty pocket is deleted`() {
        assertEquals(RuleResult.ok(Unit), Pockets.checkDelete(0))
        assertEquals("BR-ACC-032" to "not_empty", rejected(Pockets.checkDelete(1)))
    }
}
