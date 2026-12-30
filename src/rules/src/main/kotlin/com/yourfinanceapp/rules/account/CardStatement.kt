package com.yourfinanceapp.rules.account

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.interest.PrepaidPlan
import java.time.LocalDate

/**
 * What the user said that the last closed statement of a credit card asks for, before paying it (BR-ACC-047): that whose
 * payment is due [on] a day, with all that the bank [billed] in it besides what was calculated, also what was paid since.
 */
data class CardStatement(val on: LocalDate, val billed: Billed) {
    companion object {
        const val RULE = "BR-ACC-047"

        /**
         * What the user says of the last closed statement of [book], to be kept: that it has what the bank [billed] besides
         * [askedMinor], the [calculatedMinor] they saw, or, when it is null, nothing but what was calculated. [paid] is what
         * they already paid of what they had said of it.
         */
        fun say(book: CardBook, billed: Billed?, askedMinor: Long, paid: Billed = Billed()): RuleResult<CardStatement?> {
            if (billed == null) return RuleResult.ok(null)
            val on = dueOn(book.cycle, book.today) ?: return RuleResult.rejected(RULE, "days")
            if (!CardBilling.asks(book)) return RuleResult.rejected(RULE, "nothing")
            // Something changed since they saw it: the difference would be another one.
            if (askedMinor != calculatedMinor(book)) return RuleResult.rejected(RULE, "changed")
            if (billed == Billed()) return RuleResult.ok(null)
            return CardBilling.apply(book, billed).let { if (it is RuleResult.Rejected) it else RuleResult.ok(CardStatement(on, billed + paid)) }
        }

        /** What the last closed statement of [book] still asks for as it was calculated; 0 when only what the user said of it is left. */
        fun calculatedMinor(book: CardBook): Long = book.asCalculated.let { if (CardBilling.asks(it)) it.payments.first().amountMinor else 0 }

        /** [book] with what is left of [statement], of which the user [paid] a part; when it is not of its last closed one, it says nothing. */
        fun into(book: CardBook, statement: CardStatement?, paid: Billed = Billed()): CardBook =
            if (statement == null || statement.on != dueOn(book.cycle, book.today)) book else book.copy(said = statement.billed - paid)

        /** When the payment of the last closed statement of a card is due; null without its days. */
        fun dueOn(cycle: CardCycle?, today: LocalDate): LocalDate? = cycle?.run { paymentOf(lastCut(today)) }

        /** What the payments of the card [accountId] paid of what the user had said of the statement due [on] a day, by what each one [kept] ([PrepaidPlan.said]). */
        fun paidIn(kept: List<String?>, accountId: String, on: LocalDate?): Billed =
            if (on == null) Billed() else kept.map { PrepaidPlan.saidIn(it, accountId, on) }.fold(Billed()) { sum, (more, late) -> sum + Billed(more, lateInterestMinor = late) }
    }
}
