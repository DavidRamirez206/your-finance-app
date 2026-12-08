package com.yourfinanceapp.rules.interest

import java.util.UUID

/**
 * Ids of an installment plan and its planned payment, derived from what originates the
 * plan. The device and the server calculate the same ids, so a plan created offline matches the server's.
 * Occurrences take theirs from their planned payment and due date (OccurrenceIds, ADR-0024).
 */
object PlanIds {
    fun forTransaction(transactionId: String): String = derive("installment-plan:$transactionId")
    fun forAccount(accountId: String): String = derive("installment-plan:account:$accountId")
    fun payment(planId: String): String = derive("installment-payment:$planId")

    private fun derive(name: String): String = UUID.nameUUIDFromBytes(name.toByteArray(Charsets.UTF_8)).toString()
}
