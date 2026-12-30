package com.yourfinanceapp.backend.installments.application

import com.yourfinanceapp.backend.common.commands.CommandRejected
import com.yourfinanceapp.rules.account.CardCharging
import com.yourfinanceapp.rules.account.CardInstallments
import com.yourfinanceapp.rules.account.CardPlans
import com.yourfinanceapp.rules.account.CardTerms
import com.yourfinanceapp.rules.account.CardUse
import com.yourfinanceapp.rules.account.PaidCharge
import com.yourfinanceapp.rules.account.PlanInCourse
import com.yourfinanceapp.rules.interest.Installment
import com.yourfinanceapp.rules.interest.PlanIds
import com.yourfinanceapp.rules.interest.PlanMethod
import com.yourfinanceapp.rules.interest.PlanNames
import com.yourfinanceapp.rules.interest.PlanTerms
import com.yourfinanceapp.rules.interest.PrepaidPlan
import com.yourfinanceapp.rules.planned.OccurrenceIds
import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component

/** The [plan] of a credit card as it is stored: the purchase or cash advance it is of, when it has one, and the payments ahead and refunds that [lowered] it. */
class StoredPlan(val id: UUID, val transactionId: UUID?, val lowered: List<Pair<UUID, PrepaidPlan>>, val plan: PlanInCourse)

/**
 * Installment plans and the planned payment each one produces (FR-ACC-014, FR-ACC-015, BR-PLN-011): one
 * planned payment per plan, with one occurrence per installment that carries its principal and interest.
 * Ids are derived from the plan, so a device knows them before the server answers.
 */
@Component
class InstallmentPlans {

    fun create(
        db: JdbcClient,
        userId: UUID,
        planId: UUID,
        accountId: UUID,
        originTransactionId: UUID?,
        name: String,
        principalMinor: Long,
        terms: PlanTerms,
        start: LocalDate,
        installments: List<Installment>,
        /** DEC-172: the bank loan the plan repays; its installments repay the debt instead of a debt account. */
        debtId: UUID? = null,
        /** BR-PLN-014: false when the user gave [name]. */
        nameAuto: Boolean = true,
    ) {
        db.sql(
            """
            insert into app.installment_plan (id, user_id, account_id, origin_transaction_id, principal_minor, installments, monthly_rate, method, first_interest_free, start_date, debt_id)
            values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
        ).params(planId, userId, accountId, originTransactionId, principalMinor, installments.size, terms.monthlyRate, terms.method.code, terms.firstInterestFree, start, debtId).update()

        val currency = db.sql("select currency from app.account where id = ?").param(accountId).query(String::class.java).single().trim()
        val category = db.sql("select id from app.category where default_key = ?").param(INTEREST_CATEGORY)
            .query(UUID::class.java).list().firstOrNull() ?: throw CommandRejected("BR-XCT-008", "not_found")
        val first = installments.first()
        val paymentId = plannedPaymentId(planId)
        db.sql(
            """
            insert into app.planned_payment (id, user_id, type, name, category_id, account_id, amount_minor, currency, payment_method,
              frequency, payment_date, installment_plan_id, name_auto)
            values (?, ?, 'expense', ?, ?, ?, ?, ?, 'bank_transfer', 'one_time', ?, ?, ?)
            """,
        ).params(paymentId, userId, name, category, accountId, first.amountMinor, currency, first.dueDate, planId, nameAuto).update()

        for (installment in installments) {
            val occurrenceId = UUID.fromString(OccurrenceIds.of(paymentId.toString(), installment.dueDate))
            db.sql("insert into app.occurrence (id, user_id, planned_payment_id, due_date, principal_minor, interest_minor, insurance_minor) values (?, ?, ?, ?, ?, ?, ?)")
                .params(occurrenceId, userId, paymentId, installment.dueDate, installment.principalMinor, installment.interestMinor, installment.insuranceMinor).update()
            db.sql("insert into app.installment (user_id, plan_id, number, due_date, principal_minor, interest_minor, occurrence_id) values (?, ?, ?, ?, ?, ?, ?)")
                .params(userId, planId, installment.number, installment.dueDate, installment.principalMinor, installment.interestMinor, occurrenceId).update()
        }
    }

    /**
     * BR-PLN-014: the account name and, for a purchase or cash advance, its note or else its category, in
     * the user's language while the category keeps its default name.
     */
    fun name(db: JdbcClient, accountId: UUID, note: String? = null, categoryId: UUID? = null): String {
        val account = db.sql("select name from app.account where id = ?").param(accountId).query(String::class.java).single()
        val detail = note?.takeIf { it.isNotBlank() } ?: categoryId?.let { id ->
            db.sql(
                """
                select coalesce(c.name, case (select language from app.app_user where id = app.current_user_id()) when 'es' then dc.name_es else dc.name_en end)
                from app.category c left join app.default_category dc on dc.key = c.default_key where c.id = ?
                """,
            ).param(id).query(String::class.java).list().firstOrNull()
        }
        return PlanNames.of(account, detail)
    }

    /** The note or category of a purchase changed: its planned payment follows. */
    fun rename(db: JdbcClient, transactionId: UUID, name: String) {
        db.sql("update app.planned_payment set name = ? where installment_plan_id = ? and name_auto and name <> ?").params(name, planId(transactionId), name).update()
    }

    /**
     * BR-PLN-014: writes again every automatic name of the user, after something they are made of changed:
     * the language, or the name of a category or an account.
     */
    fun refreshNames(db: JdbcClient) {
        class Named(val paymentId: UUID, val accountId: UUID, val note: String?, val categoryId: UUID?, val current: String)
        db.sql(
            """
            select pp.id, p.account_id, t.note, t.category_id, pp.name
            from app.planned_payment pp
            join app.installment_plan p on p.id = pp.installment_plan_id
            left join app.transaction t on t.id = p.origin_transaction_id
            where pp.name_auto
            """,
        ).query { rs, _ -> Named(rs.getObject(1, UUID::class.java), rs.getObject(2, UUID::class.java), rs.getString(3), rs.getObject(4, UUID::class.java), rs.getString(5)) }
            .list().forEach { payment ->
                val name = name(db, payment.accountId, payment.note, payment.categoryId)
                if (name != payment.current) db.sql("update app.planned_payment set name = ? where id = ?").params(name, payment.paymentId).update()
            }
    }

    /** The purchase changed: its plan, planned payment and occurrences go, to be calculated again. */
    fun deleteForOrigin(db: JdbcClient, transactionId: UUID) {
        db.sql("delete from app.installment_plan where origin_transaction_id = ?").param(transactionId).update()
    }

    /** FR-ACC-014 A2, BR-PLN-011: the plan of a deleted purchase is cancelled and its planned payment disappears. */
    fun cancelForOrigin(db: JdbcClient, transactionId: UUID) {
        db.sql("delete from app.planned_payment where installment_plan_id in (select id from app.installment_plan where origin_transaction_id = ?)")
            .param(transactionId).update()
        db.sql("update app.installment_plan set status = 'cancelled' where origin_transaction_id = ? and status = 'active'").param(transactionId).update()
    }

    /**
     * BR-ACC-041: what the plan [planId] of a credit card holds is owed without installments again, and the purchase it is
     * of, [transactionId], is in one. Only while none of its installments was paid.
     */
    fun takeBack(db: JdbcClient, planId: UUID, transactionId: UUID?) {
        val paymentId = plannedPaymentId(planId)
        val paid = db.sql("select exists (select 1 from app.occurrence where planned_payment_id = ? and state <> 'pending')").param(paymentId).query(Boolean::class.java).single()
        if (paid) throw CommandRejected(CardInstallments.RULE, "paid")
        // What lowered it has no plan to return to; what a deleted movement keeps never returns.
        db.sql("select id from app.transaction where prepaid_plan like ? and not deleted").param("%$paymentId|%").query(UUID::class.java).list()
            .forEach { movement -> keepAgain(db, movement) { it.takeIf { kept -> kept.paymentId != paymentId.toString() } } }
        db.sql("delete from app.installment_plan where id = ?").param(planId).update()
        if (transactionId != null) db.sql("update app.transaction set installments = 1, interest_free = false, interest_in_one = false where id = ?").param(transactionId).update()
    }

    /** What an account owed when it was created: that of a loan or mortgage, or what a credit card has in installments of it; that of a bank loan which existed has no transaction either (BR-DBT-020) and stays. */
    fun deleteForAccount(db: JdbcClient, accountId: UUID) {
        db.sql("delete from app.installment_plan where account_id = ? and origin_transaction_id is null and debt_id is null").param(accountId).update()
    }

    /** The amount that the planned payment of the plan [planId] shows. */
    fun shown(db: JdbcClient, planId: UUID): Long = db.sql("select amount_minor from app.planned_payment where id = ?").param(plannedPaymentId(planId)).query(Long::class.java).single()

    /** The installments of a planned payment still to be paid, by date. */
    fun pending(db: JdbcClient, paymentId: UUID): List<Installment> =
        db.sql("select due_date, principal_minor, interest_minor, insurance_minor from app.occurrence where planned_payment_id = ? and state = 'pending' order by due_date for update")
            .param(paymentId).query { rs, row -> Installment(row + 1, rs.getObject(1, LocalDate::class.java), rs.getLong(2), rs.getLong(3), rs.getLong(4)) }.list()

    /**
     * BR-ACC-029: what is pending becomes [installments]: those on a date that stays change, the rest go or
     * appear. The plan ends when none is left, and is active again when they return.
     */
    fun replacePending(db: JdbcClient, userId: UUID, planId: UUID, amountMinor: Long, installments: List<Installment>) {
        val paymentId = plannedPaymentId(planId)
        val before = pending(db, paymentId).map { it.dueDate }
        val firstNumber = db.sql("select coalesce(max(number), 0) from app.installment i where plan_id = ? and not exists (select 1 from app.occurrence o where o.id = i.occurrence_id and o.state = 'pending')")
            .param(planId).query(Int::class.java).single()
        val dates = installments.map { it.dueDate }.toSet()
        db.sql("delete from app.installment i using app.occurrence o where i.plan_id = ? and o.id = i.occurrence_id and o.state = 'pending'").param(planId).update()
        for (date in before - dates) {
            db.sql("delete from app.occurrence where planned_payment_id = ? and due_date = ? and state = 'pending'").params(paymentId, date).update()
        }
        installments.forEachIndexed { i, installment ->
            val occurrenceId = UUID.fromString(OccurrenceIds.of(paymentId.toString(), installment.dueDate))
            db.sql(
                """
                insert into app.occurrence (id, user_id, planned_payment_id, due_date, principal_minor, interest_minor, insurance_minor) values (?, ?, ?, ?, ?, ?, ?)
                on conflict (id) do update set state = 'pending', transaction_id = null, effective_rate = null,
                  principal_minor = excluded.principal_minor, interest_minor = excluded.interest_minor, insurance_minor = excluded.insurance_minor
                """,
            ).params(occurrenceId, userId, paymentId, installment.dueDate, installment.principalMinor, installment.interestMinor, installment.insuranceMinor).update()
            // One skipped after a payment ahead comes back when that payment is deleted.
            db.sql("delete from app.installment where plan_id = ? and due_date = ?").params(planId, installment.dueDate).update()
            db.sql("insert into app.installment (user_id, plan_id, number, due_date, principal_minor, interest_minor, occurrence_id) values (?, ?, ?, ?, ?, ?, ?)")
                .params(userId, planId, firstNumber + i + 1, installment.dueDate, installment.principalMinor, installment.interestMinor, occurrenceId).update()
        }
        db.sql("update app.planned_payment set amount_minor = ? where id = ?").params(amountMinor, paymentId).update()
        db.sql("update app.installment_plan set status = ? where id = ?").params(if (installments.isEmpty()) "completed" else "active", planId).update()
        // BR-DBT-015: a bank loan is due with its last installment, unless the user chose another date.
        val last = installments.lastOrNull()?.dueDate
        if (last != null && before.isNotEmpty()) {
            db.sql("update app.debt set due_date = ? where id = (select debt_id from app.installment_plan where id = ?) and due_date = ?").params(last, planId, before.last()).update()
        }
    }

    /** The plans of the credit card [accountId], or only [planId], with what can still change of them (BR-ACC-037, BR-ACC-042). */
    fun inCourse(db: JdbcClient, accountId: UUID, planId: UUID? = null): List<StoredPlan> {
        class Row(val id: UUID, val paymentId: UUID, val origin: UUID?, val use: CardUse?, val usedOn: LocalDate?, val terms: PlanTerms)
        val rows = db.sql(
            """
            select p.id, pp.id, p.origin_transaction_id, t.type, coalesce(t.occurred_on, (t.recorded_at at time zone t.recorded_zone)::date), p.monthly_rate, p.method, p.first_interest_free
            from app.installment_plan p
            join app.planned_payment pp on pp.installment_plan_id = p.id
            left join app.transaction t on t.id = p.origin_transaction_id
            where p.account_id = ? and p.debt_id is null and p.status <> 'cancelled' and p.id = coalesce(?::uuid, p.id) order by p.id for update of p
            """,
        ).params(accountId, planId).query { rs, _ ->
            Row(
                rs.getObject(1, UUID::class.java), rs.getObject(2, UUID::class.java), rs.getObject(3, UUID::class.java), rs.getString(4)?.let { CardUse.of(advance = it == "transfer", abroad = false) },
                rs.getObject(5, LocalDate::class.java), PlanTerms(rs.getBigDecimal(6), PlanMethod.fromCode(rs.getString(7))!!, rs.getBoolean(8)),
            )
        }.list()
        // Of any account: a payment of the card that only paid interest is a movement of the one that paid (BR-ACC-045).
        val lowered = db.sql("select id, prepaid_plan from app.transaction where prepaid_plan is not null and not deleted order by recorded_at, id")
            .query { rs, _ -> rs.getObject(1, UUID::class.java) to PrepaidPlan.lowered(rs.getString(2)) }.list().flatMap { (id, plans) -> plans.map { id to it } }.groupBy { it.second.paymentId }
        return rows.map { row ->
            val paid = db.sql("select due_date from app.occurrence where planned_payment_id = ? and state <> 'pending' order by due_date").param(row.paymentId).query(LocalDate::class.java).list()
            val by = lowered[row.paymentId.toString()].orEmpty()
            StoredPlan(row.id, row.origin, by, PlanInCourse(row.terms, pending(db, row.paymentId), paid, row.use, by.map { it.second.installments }, row.usedOn))
        }
    }

    /** [now] is what [before] becomes: how it is charged, what is pending and what each movement that lowered it gives back. What was paid stays. */
    fun change(db: JdbcClient, userId: UUID, before: StoredPlan, now: PlanInCourse) {
        // One whose purchase came back whole has none now, and is in as many as its refund gives back.
        val installments = (now.paid.size + now.pending.size).takeIf { it > 0 } ?: now.replaced.maxOfOrNull { it.size } ?: 1
        db.sql("update app.installment_plan set monthly_rate = ?, method = ?, first_interest_free = ?, installments = ? where id = ?")
            .params(now.terms.monthlyRate, now.terms.method.code, now.terms.firstInterestFree, installments, before.id).update()
        before.lowered.zip(now.replaced).forEach { (movement, installments) ->
            val (transactionId, prepaid) = movement
            keepAgain(db, transactionId) { if (it == prepaid) it.copy(amountMinor = installments.first().amountMinor, installments = installments) else it }
        }
        if (now.pending.isNotEmpty()) replacePending(db, userId, before.id, now.pending.first().amountMinor, now.pending)
        // The other devices receive how the plan is charged with its planned payment.
        else db.sql("update app.planned_payment set updated_at = now() where id = ?").param(plannedPaymentId(before.id)).update()
    }

    /** What the movement [transactionId] gives back when it is deleted, each plan as [now] makes it; one that is null no longer returns. */
    private fun keepAgain(db: JdbcClient, transactionId: UUID, now: (PrepaidPlan) -> PrepaidPlan?) {
        db.sql("update app.transaction set prepaid_plan = ? where id = ?").params(PrepaidPlan.encode(kept(db, transactionId).mapNotNull(now)), transactionId).update()
    }

    private fun kept(db: JdbcClient, transactionId: UUID): List<PrepaidPlan> =
        PrepaidPlan.decode(db.sql("select prepaid_plan from app.transaction where id = ?").param(transactionId).query { rs, _ -> rs.getString(1).orEmpty() }.single())

    /**
     * BR-ACC-044: what the payment of a whole card, whose main movement is [transactionId], does to the plan [planId]: the
     * installments that it paid are confirmed, with what the bank charged in them (BR-ACC-046), and, when the rest are no
     * longer those that there were, they change. Returns what it gives back when the payment is deleted.
     */
    fun pay(db: JdbcClient, userId: UUID, planId: UUID, paid: PaidCharge, transactionId: UUID, interestRate: BigDecimal?): List<PrepaidPlan> {
        val paymentId = plannedPaymentId(planId)
        val shown = shown(db, planId)
        val replaced = paid.replaced?.let { replaced ->
            replacePending(db, userId, planId, paid.left.firstOrNull()?.amountMinor ?: shown, (paid.pays + paid.left).sortedBy { it.dueDate })
            PrepaidPlan(paymentId.toString(), shown, replaced)
        }
        if (paid.calculated.isNotEmpty()) write(db, planId, paid.pays)
        for (installment in paid.pays) {
            db.sql("update app.occurrence set state = 'confirmed', transaction_id = ?, effective_rate = ? where planned_payment_id = ? and due_date = ? and state = 'pending'")
                .params(transactionId, interestRate.takeIf { installment.interestMinor > 0 }, paymentId, installment.dueDate).update()
        }
        if (paid.left.isEmpty()) db.sql("update app.installment_plan set status = 'completed' where id = ?").param(planId).update()
        return listOfNotNull(replaced, paid.calculated.takeIf { it.isNotEmpty() }?.let { PrepaidPlan(paymentId.toString(), shown, it, PrepaidPlan.Kind.BILLED) })
    }

    /** The principal and the interest of the [installments] of the plan [planId] that are on their dates. */
    private fun write(db: JdbcClient, planId: UUID, installments: List<Installment>) = installments.forEach { installment ->
        val values = arrayOf(installment.principalMinor, installment.interestMinor)
        db.sql("update app.occurrence set principal_minor = ?, interest_minor = ? where planned_payment_id = ? and due_date = ?").params(*values, plannedPaymentId(planId), installment.dueDate).update()
        db.sql("update app.installment set principal_minor = ?, interest_minor = ? where plan_id = ? and due_date = ?").params(*values, planId, installment.dueDate).update()
    }

    /**
     * BR-ACC-037: the plans of a credit card with interest are charged as it does now: what is pending, and what a payment
     * ahead, a refund or cashback replaced, which returns charged in the same way. What was paid does not change. Returns
     * how many plans changed.
     */
    fun chargeAgain(db: JdbcClient, userId: UUID, accountId: UUID, charging: CardCharging): Int = inCourse(db, accountId).count { plan ->
        val now = plan.plan.charged(charging)
        val changes = now != plan.plan && (now.pending.isNotEmpty() || now.replaced.isNotEmpty())
        if (changes) change(db, userId, plan, now)
        changes
    }

    /**
     * FR-ACC-041: the credit card [accountId] charged as [before] says and does as [now] from [today] on: its plans have its new
     * days and, when it is for what is [pendingToo], its new rate.
     */
    fun follow(db: JdbcClient, userId: UUID, accountId: UUID, before: CardTerms, now: CardTerms, pendingToo: Boolean, today: LocalDate) {
        if (now == before) return
        for (stored in inCourse(db, accountId)) {
            val plan = CardPlans.follow(stored.plan, before, now, pendingToo, today)
            if (plan != stored.plan) change(db, userId, stored, plan)
        }
    }

    /**
     * BR-ACC-029, BR-ACC-045, BR-PLN-013: the movement [transactionId] is deleted: the installments that it paid are pending
     * again, with what was calculated for them, and the plans that it lowered are as they were before it.
     */
    fun giveBack(db: JdbcClient, userId: UUID, transactionId: UUID) {
        val paid = db.sql("select planned_payment_id, due_date from app.occurrence where transaction_id = ?").param(transactionId)
            .query { rs, _ -> rs.getObject(1, UUID::class.java) to rs.getObject(2, LocalDate::class.java) }.list().groupBy({ it.first }, { it.second })
        db.sql(
            """
            update app.installment_plan set status = 'active' where status = 'completed' and id in
              (select pp.installment_plan_id from app.occurrence o join app.planned_payment pp on pp.id = o.planned_payment_id where o.transaction_id = ?)
            """,
        ).param(transactionId).update()
        db.sql("update app.occurrence set state = 'pending', transaction_id = null, effective_rate = null where transaction_id = ?").param(transactionId).update()
        // What the bank charged in those it paid goes first: the rest of the plan is written with them.
        for (prepaid in kept(db, transactionId).sortedByDescending { it.billed }) {
            val paymentId = UUID.fromString(prepaid.paymentId)
            val planId = db.sql("select installment_plan_id from app.planned_payment where id = ?").param(paymentId).query(UUID::class.java).list().firstOrNull() ?: continue
            if (prepaid.billed) { write(db, planId, prepaid.installments); continue }
            val dates = prepaid.installments.map { it.dueDate }.toSet()
            val asked = pending(db, paymentId).filter { it.dueDate in paid[paymentId].orEmpty() && it.dueDate !in dates }
            replacePending(db, userId, planId, prepaid.amountMinor, (asked + prepaid.installments).sortedBy { it.dueDate })
        }
    }

    companion object {
        const val INTEREST_CATEGORY = "financial_expenses_loans_interest"
        const val INSURANCE_CATEGORY = "financial_expenses_insurance"
        fun planId(transactionId: UUID): UUID = UUID.fromString(PlanIds.forTransaction(transactionId.toString()))
        fun accountPlanId(accountId: UUID): UUID = UUID.fromString(PlanIds.forAccount(accountId.toString()))
        fun plannedPaymentId(planId: UUID): UUID = UUID.fromString(PlanIds.payment(planId.toString()))
    }
}
