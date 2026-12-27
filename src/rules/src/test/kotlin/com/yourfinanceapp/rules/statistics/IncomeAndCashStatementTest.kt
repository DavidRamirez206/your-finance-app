package com.yourfinanceapp.rules.statistics

import com.yourfinanceapp.rules.debt.DebtKind
import com.yourfinanceapp.rules.ledger.AccountType
import com.yourfinanceapp.rules.ledger.TransactionOrigin
import com.yourfinanceapp.rules.ledger.TransactionType
import com.yourfinanceapp.rules.time.Period
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Where the income comes from (FR-STA-024) and the detailed cash flow (FR-STA-025), on the data set S1: March 2026, COP. */
class IncomeAndCashStatementTest {
    private fun d(text: String) = LocalDate.parse(text)
    private val march = Period(d("2026-03-01"), d("2026-03-31"))

    private fun income(
        id: String, amountMinor: Long, category: String?, payer: String? = null, tags: Set<String> = emptySet(),
        type: TransactionType = TransactionType.INCOME, origin: TransactionOrigin = TransactionOrigin.MANUAL, date: String = "2026-03-05", rate: String = "1",
    ) = StatTransaction(id, type, origin, false, false, d(date), amountMinor, BigDecimal(rate), categoryId = category, tagIds = tags, counterpartyId = payer)

    private val s1 = listOf(
        income("Salary", 500_000_000, "Salary, invoices", payer = "Acme", tags = setOf("Fixed")),
        income("Sale", 100_000_000, "Sale"),
    )

    @Test
    fun `AC-STA-024-01 the income of the month by category, largest first`() {
        assertEquals(listOf(KeyAmount("Salary, invoices", 500_000_000), KeyAmount("Sale", 100_000_000)), Flows.incomeBySource(s1, march, IncomeView.CATEGORY))
    }

    @Test
    fun `AC-STA-024-02 a source in the user's own words has its own share`() {
        val mine = s1 + income("Logo", 20_000_000, "Logo design") + income("Logo in dollars", 10_000, "Logo design", rate = "4000") + income("No category", 1_000_000, null)
        assertEquals(
            listOf(KeyAmount("Salary, invoices", 500_000_000), KeyAmount("Sale", 100_000_000), KeyAmount("Logo design", 60_000_000), KeyAmount(null, 1_000_000)),
            Flows.incomeBySource(mine, march, IncomeView.CATEGORY),
        )
    }

    @Test
    fun `AC-STA-024-03 the same income by who paid it and by tag`() {
        assertEquals(listOf(KeyAmount("Acme", 500_000_000), KeyAmount(null, 100_000_000)), Flows.incomeBySource(s1, march, IncomeView.PAYER))
        val two = s1 + income("Class", 5_000_000, "Sale", tags = setOf("Fixed", "Nights"))
        assertEquals(listOf(KeyAmount("Fixed", 505_000_000), KeyAmount(null, 100_000_000), KeyAmount("Nights", 5_000_000)), Flows.incomeBySource(two, march, IncomeView.TAG))
    }

    @Test
    fun `AC-STA-024-04 transfers, loans and other months are not a source of income`() {
        val others = listOf(
            income("To savings", 100_000_000, null, type = TransactionType.TRANSFER),
            income("Loan from Ana", 80_000_000, null, origin = TransactionOrigin.DEBT),
            income("February", 70_000_000, "Sale", date = "2026-02-28"),
            income("Groceries", 60_000_000, "Groceries", type = TransactionType.EXPENSE),
        )
        assertEquals(Flows.incomeBySource(s1, march, IncomeView.CATEGORY), Flows.incomeBySource(s1 + others, march, IncomeView.CATEGORY))
        assertEquals(emptyList(), Flows.incomeBySource(others, march, IncomeView.CATEGORY))
    }

    private fun move(delta: Long, type: TransactionType, category: String? = null, date: String = "2026-03-05", rate: String = "1", other: AccountType? = null) =
        CashMove(d(date), delta, type, BigDecimal(rate), categoryId = category, other = other)

    /** S1, with the restaurant paid with the Visa: everything else moved the checking account, the savings and the wallet. */
    private val moves = listOf(
        move(500_000_000, TransactionType.INCOME, "Salary, invoices"),
        move(100_000_000, TransactionType.INCOME, "Sale"),
        move(-80_000_000, TransactionType.EXPENSE, "Food & drinks"),
        move(-150_000_000, TransactionType.EXPENSE, "Housing"),
        move(-10_000_000, TransactionType.EXPENSE, "Communication, PC"),
        move(-2_400_000, TransactionType.EXPENSE, "Financial expenses").copy(origin = TransactionOrigin.INSTALLMENT),
        move(-100_000_000, TransactionType.TRANSFER),
        move(100_000_000, TransactionType.TRANSFER),
        move(-40_000_000, TransactionType.TRANSFER, other = AccountType.CREDIT_CARD).copy(origin = TransactionOrigin.INSTALLMENT),
        move(-30_000_000, TransactionType.EXPENSE).copy(origin = TransactionOrigin.DEBT, debt = DebtKind.LENT),
        move(-99, TransactionType.EXPENSE, "Food & drinks", date = "2026-02-28"),
    )
    private val restaurant = income("Restaurant", 40_000_000, "Food & drinks", type = TransactionType.EXPENSE).copy(onCredit = true)

    @Test
    fun `AC-STA-025-01 March as a company would report it`() {
        val statement = CashStatements.of(march, openingMinor = 827_400_000, addedMinor = 0, closingMinor = 1_120_000_000, moves, onCreditMinor = Flows.expensesOnCredit(listOf(restaurant), march))
        assertEquals(
            listOf(
                CashLineAmount(CashLine.INCOME, "Salary, invoices", 500_000_000),
                CashLineAmount(CashLine.INCOME, "Sale", 100_000_000),
                CashLineAmount(CashLine.EXPENSE, "Housing", -150_000_000),
                CashLineAmount(CashLine.EXPENSE, "Food & drinks", -80_000_000),
                CashLineAmount(CashLine.EXPENSE, "Communication, PC", -10_000_000),
                CashLineAmount(CashLine.EXPENSE, "Financial expenses", -2_400_000),
                CashLineAmount(CashLine.LENT, null, -30_000_000),
                CashLineAmount(CashLine.CREDIT_PAID, null, -40_000_000),
            ),
            statement.lines,
        )
        assertEquals(listOf(357_600_000L, -30_000_000L, -40_000_000L), CashActivity.entries.map(statement::net))
        // 500.00 USD went from 3,900.00 to 4,000.00 each: 50,000.00 that no transaction explains.
        assertEquals(5_000_000L, statement.exchangeMinor)
        assertEquals(292_600_000L, statement.changeMinor)
    }

    @Test
    fun `AC-STA-025-02 a purchase with a credit card counts when the card is paid`() {
        val statement = CashStatements.of(march, 0, 0, 0, moves, Flows.expensesOnCredit(listOf(restaurant, restaurant.copy(onCredit = false), restaurant.copy(date = d("2026-02-01"))), march))
        assertEquals(40_000_000L, statement.onCreditMinor)
        // What was spent in everyday money plus what was bought with credit is what the simple cash flow calls expenses.
        assertEquals(282_400_000L, statement.onCreditMinor - statement.lines.filter { it.line == CashLine.EXPENSE }.sumOf { it.amountMinor })
    }

    @Test
    fun `AC-STA-025-03 accounts added in the period and what others recorded have their own line, and all of it adds up`() {
        val joint = move(-3_000_000, TransactionType.EXPENSE, "Groceries").copy(byOthers = true)
        val dollars = move(10_000, TransactionType.INCOME, "Sale", rate = "4000")
        val statement = CashStatements.of(march, openingMinor = 10_000_000, addedMinor = 5_000_000, closingMinor = 53_000_000, listOf(joint, dollars), onCreditMinor = 0)
        assertEquals(listOf(CashLineAmount(CashLine.INCOME, "Sale", 40_000_000)), statement.lines)
        assertEquals(-3_000_000L, statement.othersMinor)
        assertEquals(1_000_000L, statement.exchangeMinor)
        assertEquals(
            statement.closingMinor,
            statement.openingMinor + statement.addedMinor + statement.othersMinor + statement.exchangeMinor + CashActivity.entries.sumOf(statement::net),
        )
    }

    @Test
    fun `BR-STA-016 each movement has the line of what it was`() {
        fun debt(delta: Long, kind: DebtKind?) = CashStatements.lineOf(move(delta, if (delta > 0) TransactionType.INCOME else TransactionType.EXPENSE).copy(origin = TransactionOrigin.DEBT, debt = kind))
        assertEquals(CashLine.LENT to CashLine.LENT_RETURNED, debt(-1, DebtKind.LENT) to debt(1, DebtKind.LENT))
        assertEquals(CashLine.BORROWED to CashLine.BORROWED_PAID, debt(1, DebtKind.BORROWED) to debt(-1, DebtKind.BORROWED))
        assertEquals(CashLine.BORROWED_PAID, debt(-1, null))

        fun transfer(delta: Long, other: AccountType?) = CashStatements.lineOf(move(delta, TransactionType.TRANSFER, other = other))
        assertNull(transfer(-1, null))
        assertEquals(CashLine.CREDIT_TAKEN to CashLine.CREDIT_PAID, transfer(1, AccountType.CREDIT_CARD) to transfer(-1, AccountType.LOAN))
        assertEquals(CashLine.TAKEN_BACK to CashLine.PUT_ASIDE, transfer(1, AccountType.INVESTMENT) to transfer(-1, AccountType.INSURANCE))

        assertNull(CashStatements.lineOf(move(-1, TransactionType.EXPENSE).copy(byOthers = true)))
        assertEquals(CashLine.INCOME to CashLine.EXPENSE, CashStatements.lineOf(move(1, TransactionType.INCOME)) to CashStatements.lineOf(move(-1, TransactionType.EXPENSE)))
    }

    @Test
    fun `BR-STA-016 everyday money is every account save insurance, investments and debts`() {
        assertEquals(
            listOf(AccountType.GENERAL, AccountType.CASH, AccountType.CHECKING, AccountType.SAVINGS, AccountType.BONUS),
            AccountType.entries.filter(CashStatements::isEveryday),
        )
    }
}
