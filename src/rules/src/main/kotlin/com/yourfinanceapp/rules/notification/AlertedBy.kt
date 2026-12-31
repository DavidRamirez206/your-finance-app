package com.yourfinanceapp.rules.notification

/**
 * BR-NOT-006: after which changes of the user, by the name of their command, each kind of alert is looked at. The server
 * and the phone look after the same ones, so both tell the same facts (BR-NOT-010). After any other change an alert only
 * records where it stands: turning one on while its condition already holds tells nothing.
 */
object AlertedBy {
    /** BR-ACC-006, BR-ACC-007: what moves the money of an account, or sets part of it aside. */
    val BALANCE = setOf(
        "RecordTransaction", "EditTransaction", "DeleteTransaction", "RefundExpense", "RecordCardCashback", "ConfirmOccurrence", "PrepayOccurrences",
        "PayCard", "CreateDebt", "AddDebtRecord", "DeleteDebtMovement", "MovePocketMoney",
    )

    /** FR-BUD-006, FR-BUD-007: what changes how much was spent of a budget. */
    val BUDGETS = setOf(
        "RecordTransaction", "EditTransaction", "ReclassifyTransaction", "DeleteTransaction", "RefundExpense", "RecordCardCashback", "ConfirmOccurrence",
        "PayCard", "UpdateAccount", "AnswerSplitShare", "ShareWithPerson", "GiveUpPart", "ClassifyPart",
    )

    /** FR-GOL-006: what changes how much of a goal is saved. */
    val GOALS = BALANCE + setOf("CreateGoal", "UpdateGoal", "UpdateAccount")

    /** BR-GOL-010: what can make a goal get to half of its target; one created there did not get there. */
    val GOAL_HALFWAY = GOALS - "CreateGoal"
}
