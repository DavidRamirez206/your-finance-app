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
    DEBT("debt");

    companion object {
        fun fromCode(code: String): TransactionOrigin = entries.first { it.code == code }
    }
}
