package com.yourfinanceapp.backend.accounts.application

import com.yourfinanceapp.backend.common.commands.CommandContext
import com.yourfinanceapp.backend.common.commands.CommandHandler
import com.yourfinanceapp.backend.common.commands.CommandRejected
import com.yourfinanceapp.backend.common.commands.orReject
import com.yourfinanceapp.backend.common.commands.orRejectWithReason
import com.yourfinanceapp.backend.installments.application.InstallmentPlans
import com.yourfinanceapp.backend.installments.application.StoredPlan
import com.yourfinanceapp.rules.account.Accounts
import com.yourfinanceapp.rules.account.Billed
import com.yourfinanceapp.rules.account.CardBook
import com.yourfinanceapp.rules.account.CardCharge
import com.yourfinanceapp.rules.account.CardCharging
import com.yourfinanceapp.rules.account.CardCycle
import com.yourfinanceapp.rules.account.CardInstallments
import com.yourfinanceapp.rules.account.CardMovement
import com.yourfinanceapp.rules.account.CardPart
import com.yourfinanceapp.rules.account.CardPeriod
import com.yourfinanceapp.rules.account.CardPeriods
import com.yourfinanceapp.rules.account.CardPlans
import com.yourfinanceapp.rules.account.CardStatement
import com.yourfinanceapp.rules.account.CardTerms
import com.yourfinanceapp.rules.account.CreditCards
import com.yourfinanceapp.rules.account.InstallmentsChange
import com.yourfinanceapp.rules.account.PlanStart
import com.yourfinanceapp.rules.account.TermChange
import com.yourfinanceapp.rules.card.FeeCharge
import com.yourfinanceapp.rules.interest.Installment
import com.yourfinanceapp.rules.interest.PlanMethod
import com.yourfinanceapp.rules.interest.RateType
import com.yourfinanceapp.rules.interest.Rates
import com.yourfinanceapp.rules.ledger.AccountType
import com.yourfinanceapp.rules.text.TextLimits
import java.math.BigDecimal
import java.sql.Timestamp
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlin.math.min
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component

/**
 * The credit card whose debt a command changes, locked so that what it owes does not change meanwhile, with what the user said
 * of its [statement] (BR-ACC-047) and since when it has its days, [cycleSince] (BR-ACC-034).
 */
class DebtCard(val id: UUID, val terms: CardTerms, val balanceMinor: Long, val statement: CardStatement?, val cycleSince: LocalDate?)

@Component
class CardDebts {
    /** The enabled credit card [id] of the user; a violation of [rule] when it is another account. */
    fun lock(db: JdbcClient, id: UUID, rule: String): DebtCard {
        class Locked(val owned: Boolean, val balanceMinor: Long, val statement: CardStatement?, val cycleSince: LocalDate?)
        val locked = db.sql(
            "select user_id = app.current_user_id(), balance_minor, statement_on, statement_more_minor, statement_only, statement_late_minor, cycle_since from app.account where id = ? for update",
        ).param(id).query { rs, _ ->
            Locked(
                rs.getBoolean(1), rs.getLong(2), rs.getObject(3, LocalDate::class.java)?.let { CardStatement(it, Billed(rs.getLong(4), rs.getString(5), rs.getLong(6))) },
                rs.getObject(7, LocalDate::class.java),
            )
        }.list().firstOrNull() ?: throw CommandRejected("BR-XCT-008", "not_found")
        if (!locked.owned) throw CommandRejected("BR-SHR-001", "not_owner")
        val terms = terms(db, id) ?: throw CommandRejected(rule, "credit_card_only")
        EnabledAccounts.require(db, listOf(id))
        return DebtCard(id, terms, locked.balanceMinor, locked.statement, locked.cycleSince)
    }

    /** What the installments of the credit card [id] are calculated with, as it is stored; null for another account. */
    fun terms(db: JdbcClient, id: UUID): CardTerms? = db.sql(
        "select interest_rate, cash_advance_rate, rate_type, cutoff_day, payment_day, installment_method, first_interest_free from app.account where id = ? and type = ?",
    ).params(id, AccountType.CREDIT_CARD.code).query { rs, _ ->
        val rateType = RateType.entries.first { it.code == rs.getString("rate_type") }
        fun rate(advance: Boolean) = Rates.monthly(Accounts.cardRate(rs.getBigDecimal("interest_rate"), rs.getBigDecimal("cash_advance_rate"), advance), rateType)
        val charging = CardCharging(PlanMethod.fromCode(rs.getString("installment_method")), rs.getBoolean("first_interest_free"))
        CardTerms(charging, rate(advance = false), rate(advance = true), CardCycle.of(rs.getObject("cutoff_day") as Int?, rs.getObject("payment_day") as Int?))
    }.list().firstOrNull()

    /** The credit card of the plan [id], which is not cancelled nor paid, and the purchase or cash advance it is of. */
    fun ofPlan(db: JdbcClient, id: UUID): Pair<UUID, UUID?> =
        db.sql("select account_id, origin_transaction_id from app.installment_plan where id = ? and debt_id is null and status = 'active' for update").param(id)
            .query { rs, _ -> rs.getObject(1, UUID::class.java) to rs.getObject(2, UUID::class.java) }.list().firstOrNull() ?: throw CommandRejected("BR-XCT-008", "not_found")

    /** The day on which the user did it, where they were. */
    fun today(context: CommandContext): LocalDate = context.request.recordedAt.atZone(ZoneId.of(context.request.recordedZone)).toLocalDate()

    /** What the purchase or cash advance [id] says of its installments (BR-TRX-032): only a purchase in several is free of interest, and only one in a single one has it apart. */
    fun say(db: JdbcClient, id: UUID, installments: Int, interest: Boolean) {
        db.sql("update app.transaction set installments = ?, interest_free = type = 'expense' and ?, interest_in_one = ? where id = ?")
            .params(installments, !interest && installments > 1, interest && installments == 1, id).update()
    }

    /** The plan [id] that a command is about to create is not another one's; a violation of [rule] when it is. */
    fun requireNew(db: JdbcClient, id: UUID, rule: String) {
        if (db.sql("select exists (select 1 from app.installment_plan where id = ?)").param(id).query(Boolean::class.java).single()) throw CommandRejected(rule, "already")
    }

    /** What each payment of the whole [card] keeps of it (BR-ACC-045), with the day on which it was made. */
    private fun kept(db: JdbcClient, card: DebtCard, context: CommandContext): List<Pair<LocalDate, String>> =
        db.sql("select $DAY, prepaid_plan from app.transaction where not deleted and origin = 'installment' and prepaid_plan like ?")
            .params(context.request.recordedZone, "%${card.id}|%").query { rs, _ -> rs.getObject(1, LocalDate::class.java) to rs.getString(2) }.list()

    /** BR-ACC-038: what happened to [card] in its last closed statement and, second, since its last cut. */
    fun periods(db: JdbcClient, card: DebtCard, context: CommandContext): Pair<CardPeriod, CardPeriod> {
        val since = CardPeriods.since(card.terms.cycle, today(context)) ?: return CardPeriod() to CardPeriod()
        val movements = db.sql(
            """
            select id, $DAY, case when destination_account_id = :card then coalesce(destination_amount_minor, amount_minor) else amount_minor end,
              type = 'income' or destination_account_id is not distinct from :card, case when origin in ('refund', 'cashback') then origin_ref end, prepaid_plan
            from app.transaction
            where not deleted and origin <> 'installment' and (account_id = :card or source_account_id = :card or destination_account_id = :card)
              and app.happened_at(occurred_on, recorded_at, recorded_zone) >= :since
            """.replace("?", ":zone"),
        ).param("card", card.id).param("zone", context.request.recordedZone).param("since", Timestamp.from(since.atStartOfDay(ZoneId.of(context.request.recordedZone)).toInstant()))
            .query { rs, _ -> CardMovement(rs.getString(1), rs.getObject(2, LocalDate::class.java), rs.getLong(3), rs.getBoolean(4), rs.getString(5), rs.getString(6)) }.list()
        val plans = db.sql("select start_date, principal_minor, origin_transaction_id from app.installment_plan where account_id = ? and debt_id is null and status <> 'cancelled' and start_date >= ?")
            .params(card.id, since).query { rs, _ -> PlanStart(rs.getObject(1, LocalDate::class.java), rs.getLong(2), rs.getString(3)) }.list()
        return CardPeriods.of(card.id.toString(), card.terms.cycle, today(context), movements, kept(db, card, context), plans)
    }

    /** BR-ACC-047: what its payments paid of what the user had said of the last closed statement of the [card]. */
    fun paidOfStatement(db: JdbcClient, card: DebtCard, context: CommandContext): Billed =
        CardStatement.paidIn(kept(db, card, context).map { it.second }, card.id.toString(), CardStatement.dueOn(card.terms.cycle, today(context)))

    /** What the bank charged, as a command says it (BR-ACC-046); null when it says nothing. */
    fun billed(moreInterestMinor: Long?, lateInterestMinor: Long?, interestOnly: String?): Billed? =
        if (moreInterestMinor == null && lateInterestMinor == null && interestOnly == null) null else Billed(moreInterestMinor ?: 0, interestOnly, lateInterestMinor ?: 0)

    /** BR-ACC-028: what [card] owes without installments. */
    fun withoutInstallments(db: JdbcClient, card: DebtCard): Long {
        val pending = db.sql(
            """
            select coalesce(sum(o.principal_minor), 0) from app.occurrence o join app.planned_payment pp on pp.id = o.planned_payment_id
            join app.installment_plan p on p.id = pp.installment_plan_id where p.account_id = ? and p.debt_id is null and o.state = 'pending'
            """,
        ).param(card.id).query(Long::class.java).single()
        return CreditCards.debt(card.balanceMinor, pending).toPayMinor
    }

    /** What [card], with its [plans] in course, owes today, as paying it takes it (BR-ACC-044). The id of each charge is that of its planned payment. */
    fun book(db: JdbcClient, card: DebtCard, plans: List<StoredPlan>, context: CommandContext): CardBook {
        // Of those paid only their dates count here: another installment never falls in one of their months (BR-ACC-046).
        val charges = plans.filter { it.plan.pending.isNotEmpty() }.map {
            CardCharge(InstallmentPlans.plannedPaymentId(it.id).toString(), it.plan.pending.size, it.plan.pending, it.plan.paid.map { date -> Installment(0, date, 0, 0) }, terms = it.plan.terms)
        }
        val fees = db.sql(
            "select o.id, o.due_date, pp.amount_minor from app.occurrence o join app.planned_payment pp on pp.id = o.planned_payment_id where pp.card_id = ? and o.state = 'pending'",
        ).param(card.id).query { rs, _ -> FeeCharge(rs.getString(1), rs.getObject(2, LocalDate::class.java), rs.getLong(3)) }.list()
        val (statement, afterCut) = periods(db, card, context)
        val book = CardBook(card.balanceMinor, charges, afterCut, fees, card.terms.cycle, today(context), statement, card.terms.highestRate, cycleSince = card.cycleSince)
        return if (card.statement == null) book else CardStatement.into(book, card.statement, paidOfStatement(db, card, context))
    }

    private companion object {
        /** The day on which a transaction happened, where the user is. */
        const val DAY = "(app.happened_at(occurred_on, recorded_at, recorded_zone) at time zone ?)::date"
    }
}

/**
 * Part of what the credit card [accountId] owes without installments: a purchase or cash advance recorded in one,
 * [transactionId], or any other, which [id] names. Either [paidMinor], what was paid the last time, or [installments].
 */
data class PutInInstallmentsPayload(
    val id: UUID,
    val accountId: UUID,
    val amountMinor: Long,
    val transactionId: UUID? = null,
    val name: String? = null,
    val paidMinor: Long? = null,
    val installments: Int? = null,
    val advance: Boolean = false,
    /** Of a month, in percent; without it, that of the card. */
    val ratePercent: BigDecimal? = null,
    /** The payment of this month was already made. */
    val monthPaid: Boolean = false,
)

/** FR-ACC-038, BR-ACC-041: what a credit card owes without installments gets them. No balance changes. */
@Component
class PutInInstallmentsHandler(private val support: AccountSupport, private val cards: CardDebts, private val plans: InstallmentPlans) : CommandHandler {
    override val type = "PutInInstallments"

    private class Recorded(val advance: Boolean, val on: LocalDate, val leftMinor: Long, val note: String?, val categoryId: UUID?)

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = support.payload(context, PutInInstallmentsPayload::class.java)
        val db = context.db
        val card = cards.lock(db, payload.accountId, CardInstallments.RULE)
        val recorded = payload.transactionId?.let { recorded(db, it, card.id) }
        val name = payload.name?.takeIf { recorded == null }?.let { TextLimits.checkRequired(it, TextLimits.NAME, CardInstallments.RULE).orReject() }
        val today = cards.today(context)
        val owed = cards.withoutInstallments(db, card).let { if (recorded == null) it else min(it, recorded.leftMinor) }
        val plan = CardInstallments.put(
            CardPart(payload.amountMinor, payload.paidMinor, payload.installments, recorded?.advance ?: payload.advance, payload.ratePercent, payload.monthPaid, recorded?.takeUnless { it.advance }?.on),
            owed, card.terms, today,
        ).orRejectWithReason()
        val planId = payload.transactionId?.let(InstallmentPlans::planId) ?: payload.id
        cards.requireNew(db, planId, CardInstallments.RULE)
        plans.create(
            db, context.userId, planId, card.id, payload.transactionId, name ?: plans.name(db, card.id, recorded?.note, recorded?.categoryId),
            payload.amountMinor, plan.terms, today, plan.installments, nameAuto = name == null,
        )
        payload.transactionId?.let { cards.say(db, it, plan.installments.size, interest = plan.terms.monthlyRate.signum() > 0) }
        return mapOf("planId" to planId, "installments" to plan.installments.size)
    }

    /** The purchase or cash advance [id] of [cardId], recorded in one installment and without a plan. */
    private fun recorded(db: JdbcClient, id: UUID, cardId: UUID): Recorded {
        val (recorded, planned) = db.sql(
            """
            select type = 'transfer', coalesce(occurred_on, (recorded_at at time zone recorded_zone)::date), amount_minor - refunded_minor, note, category_id, installments > 1 or interest_in_one
            from app.transaction where id = ? and not deleted and type in ('expense', 'transfer') and ? in (account_id, source_account_id) for update
            """,
        ).params(id, cardId).query { rs, _ ->
            Recorded(rs.getBoolean(1), rs.getObject(2, LocalDate::class.java), rs.getLong(3), rs.getString(4), rs.getObject(5, UUID::class.java)) to rs.getBoolean(6)
        }.list().firstOrNull() ?: throw CommandRejected("BR-XCT-008", "not_found")
        if (planned) throw CommandRejected(CardInstallments.RULE, "already")
        return recorded
    }
}

data class TakeBackInstallmentsPayload(val id: UUID)

/** FR-ACC-038 A5: what the plan [TakeBackInstallmentsPayload.id] of a credit card holds is owed without installments again, while none of them was paid. */
@Component
class TakeBackInstallmentsHandler(private val support: AccountSupport, private val cards: CardDebts, private val plans: InstallmentPlans) : CommandHandler {
    override val type = "TakeBackInstallments"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val id = support.payload(context, TakeBackInstallmentsPayload::class.java).id
        val db = context.db
        val (accountId, transactionId) = cards.ofPlan(db, id)
        cards.lock(db, accountId, CardInstallments.RULE)
        plans.takeBack(db, id, transactionId)
        return emptyMap()
    }
}

/**
 * [installments] for what is left of the plan [id] of a credit card, and whether they have [interest]: with the rate it has,
 * that of the card when it has none, or [ratePercent], of a month.
 */
data class ChangeInstallmentsPayload(val id: UUID, val installments: Int, val interest: Boolean, val ratePercent: BigDecimal? = null)

/** FR-ACC-039, BR-ACC-042: what no closed statement of a credit card has charged yet of one of its plans is paid in other installments. No balance changes. */
@Component
class ChangeInstallmentsHandler(private val support: AccountSupport, private val cards: CardDebts, private val plans: InstallmentPlans) : CommandHandler {
    override val type = "ChangeInstallments"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = support.payload(context, ChangeInstallmentsPayload::class.java)
        val db = context.db
        val card = cards.lock(db, cards.ofPlan(db, payload.id).first, CardPlans.CHANGE)
        val stored = plans.inCourse(db, card.id, payload.id).single()
        val change = CardPlans.change(stored.plan, InstallmentsChange(payload.installments, payload.interest, payload.ratePercent), card.terms, cards.today(context)).orRejectWithReason()
        if (change.none) plans.takeBack(db, stored.id, stored.transactionId)
        else {
            if (change.plan != stored.plan) plans.change(db, context.userId, stored, change.plan)
            if (change.whole && stored.transactionId != null) cards.say(db, stored.transactionId, change.plan.pending.size, interest = change.plan.terms.monthlyRate.signum() > 0)
        }
        return mapOf("installments" to if (change.none) 0 else change.plan.pending.size)
    }
}

/**
 * Everything that the credit card [accountId] owes, in [installments], at [ratePercent], of a month, or else at the average
 * of what it owes. [id] is that of the part which what had no installments becomes.
 */
data class DeferCardDebtPayload(val accountId: UUID, val id: UUID, val installments: Int, val ratePercent: BigDecimal? = null)

/** FR-ACC-040, BR-ACC-043: all the debt of a credit card in a new term. No balance changes. */
@Component
class DeferCardDebtHandler(private val support: AccountSupport, private val cards: CardDebts, private val plans: InstallmentPlans) : CommandHandler {
    override val type = "DeferCardDebt"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = support.payload(context, DeferCardDebtPayload::class.java)
        val db = context.db
        val card = cards.lock(db, payload.accountId, CardPlans.TERM)
        cards.requireNew(db, payload.id, CardPlans.TERM)
        val today = cards.today(context)
        val stored = plans.inCourse(db, card.id)
        val term = CardPlans.newTerm(
            stored.map { it.plan }, cards.withoutInstallments(db, card), cards.periods(db, card, context).second.chargedMinor, TermChange(payload.installments, payload.ratePercent), card.terms, today,
        ).orRejectWithReason()
        stored.zip(term.plans).filter { (before, now) -> now != before.plan }.forEach { (before, now) ->
            plans.change(db, context.userId, before, now)
            if (before.transactionId != null && now.paid.isEmpty()) cards.say(db, before.transactionId, now.pending.size, interest = now.terms.monthlyRate.signum() > 0)
        }
        term.rest?.let { rest ->
            plans.create(db, context.userId, payload.id, card.id, null, plans.name(db, card.id), rest.installments.sumOf { it.principalMinor }, rest.terms, today, rest.installments)
        }
        return mapOf("installments" to payload.installments, "monthlyRate" to term.terms.monthlyRate)
    }
}
