package com.yourfinanceapp.rules.ledger

/** Transaction types (FR-TRX-001 to FR-TRX-003), with the codes stored in the database. */
enum class TransactionType(val code: String) {
    INCOME("income"),
    EXPENSE("expense"),
    TRANSFER("transfer");

    companion object {
        fun fromCode(code: String): TransactionType = entries.first { it.code == code }
    }
}

/**
 * What created a transaction. Debt transactions neither create nor destroy wealth (BR-DBT-002), so
 * budgets and statistics leave them out of income and expenses.
 */
enum class TransactionOrigin(val code: String) {
    MANUAL("manual"),
    PLANNED_PAYMENT("planned_payment"),
    INSTALLMENT("installment"),
    DEBT("debt"),
    /** Money of an expense that came back (BR-TRX-031). */
    REFUND("refund"),
    /** What a card gives back for a purchase (BR-TRX-031). */
    CASHBACK("cashback"),
    /** What a card gives back for all its purchases together, an income of the card (BR-TRX-034). */
    CARD_CASHBACK("card_cashback");

    /** BR-TRX-031: it lowers an expense, so it is no income. */
    val givesBack: Boolean get() = this == REFUND || this == CASHBACK

    companion object {
        fun fromCode(code: String): TransactionOrigin = entries.first { it.code == code }
    }
}
