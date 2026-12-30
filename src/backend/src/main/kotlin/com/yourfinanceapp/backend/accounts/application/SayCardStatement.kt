package com.yourfinanceapp.backend.accounts.application

import com.yourfinanceapp.backend.common.commands.CommandContext
import com.yourfinanceapp.backend.common.commands.CommandHandler
import com.yourfinanceapp.backend.common.commands.orRejectWithReason
import com.yourfinanceapp.backend.installments.application.InstallmentPlans
import com.yourfinanceapp.rules.account.CardStatement
import java.util.UUID
import org.springframework.stereotype.Component

/**
 * What the last closed statement of the credit card [id] has besides [askedMinor], the minimum payment that was calculated:
 * another one means that something changed on another device. With none of the last three it asks for what was calculated.
 */
data class SayCardStatementPayload(
    val id: UUID,
    val askedMinor: Long,
    val moreInterestMinor: Long? = null,
    val lateInterestMinor: Long? = null,
    val interestOnly: String? = null,
)

/** FR-ACC-043, BR-ACC-047: the user says what a statement asks for before paying it. No balance and no transaction changes. */
@Component
class SayCardStatementHandler(private val support: AccountSupport, private val cards: CardDebts, private val plans: InstallmentPlans) : CommandHandler {
    override val type = "SayCardStatement"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = support.payload(context, SayCardStatementPayload::class.java)
        val db = context.db
        val card = cards.lock(db, payload.id, CardStatement.RULE)
        val statement = cards.billed(payload.moreInterestMinor, payload.lateInterestMinor, payload.interestOnly)?.let { billed ->
            CardStatement.say(cards.book(db, card, plans.inCourse(db, card.id), context), billed, payload.askedMinor, cards.paidOfStatement(db, card, context)).orRejectWithReason()
        }
        support.setStatement(db, card.id, statement)
        return support.version(db, card.id)
    }
}
