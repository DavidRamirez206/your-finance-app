package com.yourfinanceapp.backend.accounts.application

import com.yourfinanceapp.rules.statistics.CreditLimits
import com.fasterxml.jackson.core.JsonProcessingException
import com.fasterxml.jackson.databind.ObjectMapper
import com.yourfinanceapp.backend.common.commands.CommandContext
import com.yourfinanceapp.backend.common.commands.CommandHandler
import com.yourfinanceapp.backend.common.commands.CommandRequest
import com.yourfinanceapp.backend.common.commands.idIn
import com.yourfinanceapp.backend.common.commands.CommandRejected
import com.yourfinanceapp.backend.common.commands.MalformedPayload
import com.yourfinanceapp.backend.common.commands.orReject
import com.yourfinanceapp.backend.common.commands.orRejectWithReason
import com.yourfinanceapp.backend.installments.application.InstallmentPlans
import com.yourfinanceapp.backend.sharing.application.SharedThingDeleted
import com.yourfinanceapp.backend.sharing.application.Thing
import com.yourfinanceapp.rules.account.AccountDefinition
import com.yourfinanceapp.rules.account.Accounts
import com.yourfinanceapp.rules.account.CardCharging
import com.yourfinanceapp.rules.account.CardCycle
import com.yourfinanceapp.rules.account.CardStatement
import com.yourfinanceapp.rules.account.Pockets
import com.yourfinanceapp.rules.interest.Amortization
import com.yourfinanceapp.rules.interest.PlanTerms
import com.yourfinanceapp.rules.interest.RateType
import com.yourfinanceapp.rules.interest.Rates
import com.yourfinanceapp.rules.ledger.AccountType
import java.math.BigDecimal
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import org.springframework.context.ApplicationEventPublisher
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component

/** Payload of `CreateAccount` and `UpdateAccount`: the whole account as the user left it. */
data class AccountPayload(
    val id: UUID,
    val name: String,
    val description: String,
    val type: String,
    val currency: String,
    val color: String,
    val initialBalanceMinor: Long = 0,
    val excludedFromStatistics: Boolean = false,
    val minAlertEnabled: Boolean = false,
    val minAlertThresholdMinor: Long? = null,
    val maxAlertEnabled: Boolean = false,
    val maxAlertThresholdMinor: Long? = null,
    val creditLimitMinor: Long? = null,
    val interestRate: BigDecimal? = null,
    val rateType: String? = null,
    val termMonths: Int? = null,
    val cashAdvanceRate: BigDecimal? = null,
    /** BR-ACC-034. */
    val cutoffDay: Int? = null,
    val paymentDay: Int? = null,
    /**
     * FR-ACC-041: whether the new rate of a credit card is also for what it already has in installments. An app from before
     * them sends nothing, and its installments stay as they are on that phone.
     */
    val pendingToo: Boolean? = null,
)

data class AccountIdPayload(val id: UUID)

/** Shared steps of the account commands. */
@Component
class AccountSupport(private val mapper: ObjectMapper, private val alerts: AlertWatcher) {

    /** The account named by the payload's `id`, when it is one. */
    fun idIn(request: CommandRequest): Collection<UUID> = request.idIn("id")

    fun <T> payload(context: CommandContext, type: Class<T>): T =
        try {
            mapper.treeToValue(context.request.payload, type)
        } catch (e: JsonProcessingException) {
            throw MalformedPayload(e)
        } catch (e: IllegalArgumentException) {
            throw MalformedPayload(e)
        }

    /** Field checks of the `rules` module (BR-ACC-001 to BR-ACC-003, BR-ACC-006, BR-ACC-007, BR-ACC-010, BR-ACC-011). */
    /**
     * FR-ACC-015: a loan or mortgage account with a debt has a fixed-installment plan from its rate and
     * term (BR-ACC-014), with the first installment one month after [start].
     */
    fun replaceDebtPlan(db: JdbcClient, plans: InstallmentPlans, userId: UUID, accountId: UUID, account: AccountDefinition, start: LocalDate) {
        plans.deleteForAccount(db, accountId)
        val debt = -account.initialBalanceMinor
        if (account.type != AccountType.LOAN && account.type != AccountType.MORTGAGE || debt <= 0) return
        val monthlyRate = Rates.monthly(account.interestRate!!, account.rateType!!)
        plans.create(
            db, userId, InstallmentPlans.accountPlanId(accountId), accountId, null, plans.name(db, accountId), debt, PlanTerms(monthlyRate),
            start, Amortization.fixedInstallment(debt, account.termMonths!!, monthlyRate, start),
        )
    }

    fun validated(payload: AccountPayload): AccountDefinition {
        val type = AccountType.entries.firstOrNull { it.code == payload.type } ?: throw CommandRejected("FR-ACC-002")
        val rateType = payload.rateType?.let { code -> RateType.entries.firstOrNull { it.code == code } ?: throw CommandRejected(creditRule(type)) }
        return Accounts.check(
            AccountDefinition(
                name = payload.name,
                description = payload.description,
                type = type,
                color = payload.color,
                initialBalanceMinor = payload.initialBalanceMinor,
                creditLimitMinor = payload.creditLimitMinor,
                interestRate = payload.interestRate,
                rateType = rateType,
                termMonths = payload.termMonths,
                minAlertEnabled = payload.minAlertEnabled,
                minAlertThresholdMinor = payload.minAlertThresholdMinor,
                maxAlertEnabled = payload.maxAlertEnabled,
                maxAlertThresholdMinor = payload.maxAlertThresholdMinor,
                cashAdvanceRate = payload.cashAdvanceRate,
                cutoffDay = payload.cutoffDay,
                paymentDay = payload.paymentDay,
            ),
        ).orReject()
    }

    private fun creditRule(type: AccountType) = if (type == AccountType.CREDIT_CARD) "BR-ACC-010" else "BR-ACC-011"

    /** FR-CUR-002: an account uses one of the user's currencies. */
    fun requireUserCurrency(db: JdbcClient, currency: String) {
        val known = db.sql("select count(*) from app.user_currency where code = ?").param(currency).query(Long::class.java).single()
        if (known == 0L) throw CommandRejected("FR-CUR-002")
    }

    /** BR-ACC-001: unique among the user's accounts, ignoring letter case and accents. */
    fun requireUniqueName(db: JdbcClient, name: String, accountId: UUID) {
        val taken = db.sql("select count(*) from app.account where name_key = app.normalize_key(?) and id <> ?")
            .params(name, accountId).query(Long::class.java).single()
        if (taken > 0) throw CommandRejected("BR-ACC-001", "duplicate")
    }

    /** Enabled alerts start armed; a disabled alert has no state (BR-ACC-006). */
    fun syncAlertStates(db: JdbcClient, userId: UUID, accountId: UUID, definition: AccountDefinition) {
        for ((kind, enabled) in listOf("minimum" to definition.minAlertEnabled, "maximum" to definition.maxAlertEnabled)) {
            if (enabled) {
                db.sql("insert into app.alert_state (user_id, account_id, kind) values (?, ?, ?) on conflict do nothing")
                    .params(userId, accountId, kind).update()
            } else {
                db.sql("delete from app.alert_state where account_id = ? and kind = ?").params(accountId, kind).update()
            }
        }
        // A new threshold or balance re-evaluates the alerts without notifying (BR-ACC-006).
        alerts.settingsChanged(db, userId, accountId)
    }

    /**
     * DEC-164: a credit card's limit from the time the user set it; its id comes from the account and that time,
     * so a retried command records it once and the device that made it names it the same.
     */
    fun recordLimit(db: JdbcClient, userId: UUID, accountId: UUID, limitMinor: Long?, at: java.time.Instant) {
        if (limitMinor == null) return
        db.sql(
            """
            insert into app.credit_limit_change (id, user_id, account_id, limit_minor, effective_at)
            values (?::uuid, ?, ?, ?, ?) on conflict (id) do nothing
            """,
        ).params(CreditLimits.changeId(accountId.toString(), at), userId, accountId, limitMinor, java.sql.Timestamp.from(at)).update()
    }

    /** BR-ACC-037. */
    fun setCharging(db: JdbcClient, accountId: UUID, charging: CardCharging) {
        db.sql(
            """
            update app.account set installment_method = ?, first_interest_free = ?, advance_installments = ?, abroad_installments = ?, purchase_installments = ?, interest_in_one = ?
            where id = ?
            """,
        ).params(
            charging.method?.code, charging.firstInterestFree, charging.advanceInstallments, charging.abroadInstallments, charging.purchaseInstallments, charging.interestInOne, accountId,
        ).update()
    }

    /** BR-ACC-047. */
    fun setStatement(db: JdbcClient, accountId: UUID, statement: CardStatement?) {
        db.sql("update app.account set statement_on = ?, statement_more_minor = ?, statement_late_minor = ?, statement_only = ? where id = ?")
            .params(statement?.on, statement?.billed?.moreInterestMinor, statement?.billed?.lateInterestMinor, statement?.billed?.interestOnly, accountId).update()
    }

    fun version(db: JdbcClient, accountId: UUID): Map<String, Any?> =
        mapOf("version" to db.sql("select version from app.account where id = ?").param(accountId).query(Long::class.java).single())
}

/** FR-ACC-001: creates an account with balance = initial balance. */
@Component
class CreateAccountHandler(private val support: AccountSupport, private val plans: InstallmentPlans) : CommandHandler {
    override val type = "CreateAccount"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = support.payload(context, AccountPayload::class.java)
        val account = support.validated(payload)
        val db = context.db
        val today = context.request.recordedAt.atZone(ZoneId.of(context.request.recordedZone)).toLocalDate()
        support.requireUserCurrency(db, payload.currency)
        support.requireUniqueName(db, account.name, payload.id)
        db.sql(
            """
            insert into app.account (id, user_id, name, description, type, currency, color, initial_balance_minor, balance_minor,
              excluded_from_statistics, min_alert_enabled, min_alert_threshold_minor, max_alert_enabled, max_alert_threshold_minor,
              credit_limit_minor, interest_rate, rate_type, term_months, cash_advance_rate, cutoff_day, payment_day, cycle_since, created_at)
            values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
        ).params(
            payload.id, context.userId, account.name, account.description, account.type.code, payload.currency, account.color,
            account.initialBalanceMinor, account.initialBalanceMinor, payload.excludedFromStatistics,
            account.minAlertEnabled, account.minAlertThresholdMinor, account.maxAlertEnabled, account.maxAlertThresholdMinor,
            account.creditLimitMinor, account.interestRate, account.rateType?.code, account.termMonths, account.cashAdvanceRate, account.cutoffDay, account.paymentDay,
            CardCycle.since(null, CardCycle.of(account.cutoffDay, account.paymentDay), null, sameDebt = true, today),
            // When it was created on the phone, not when it arrived: its movements made without connection are not older than it.
            java.sql.Timestamp.from(context.request.recordedAt),
        ).update()
        support.syncAlertStates(db, context.userId, payload.id, account)
        support.recordLimit(db, context.userId, payload.id, account.creditLimitMinor, context.request.recordedAt)
        support.replaceDebtPlan(db, plans, context.userId, payload.id, account, today)
        return support.version(db, payload.id)
    }
}

/** BR-ACC-027: the types of account that have cards. */
private val CARD_TYPES = AccountType.entries.filter { it.acceptsDebitCard }.map { it.code }

/** FR-ACC-009: saves the editable data; currency, type and initial balance only while there are no transactions. */
@Component
class UpdateAccountHandler(private val support: AccountSupport, private val plans: InstallmentPlans, private val cards: CardDebts) : CommandHandler {
    override val type = "UpdateAccount"

    /** A joint account's lock (ADR-0030): its members' feeds see the change in order. */
    override fun sharedThings(request: CommandRequest) = support.idIn(request)

    private data class Current(
        val type: String, val currency: String, val initialBalanceMinor: Long, val balanceMinor: Long, val owned: Boolean, val limitMinor: Long?,
        val color: String, val disabled: Boolean, val cycleSince: LocalDate?,
    )

    private fun holds(db: JdbcClient, function: String, account: UUID) = db.sql("select app.$function(?)").param(account).query(Boolean::class.java).single()

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = support.payload(context, AccountPayload::class.java)
        val db = context.db
        val current = db.sql("select type, currency, initial_balance_minor, balance_minor, user_id = app.current_user_id(), credit_limit_minor, color, disabled, cycle_since from app.account where id = ? for update")
            .param(payload.id)
            .query { rs, _ ->
                Current(
                    rs.getString(1), rs.getString(2).trim(), rs.getLong(3), rs.getLong(4), rs.getBoolean(5), rs.getObject(6) as Long?, rs.getString(7), rs.getBoolean(8),
                    rs.getObject(9, LocalDate::class.java),
                )
            }
            .list().firstOrNull() ?: throw CommandRejected("BR-XCT-008", "not_found")
        // AC-ACC-021-01: only the owner edits a joint account; each member sets their own alerts apart.
        if (!current.owned) throw CommandRejected("BR-SHR-001", "not_owner")
        // DEC-195: while disabled only the name and the description change.
        if (current.disabled && (payload.type != current.type || payload.currency != current.currency || payload.initialBalanceMinor != current.initialBalanceMinor ||
                !payload.color.equals(current.color, ignoreCase = true) || payload.creditLimitMinor != current.limitMinor)) throw CommandRejected("BR-ACC-026", "disabled")
        // BR-ACC-008: any transaction, even a deleted one, locks currency, type and initial balance.
        val hasTransactions = db.sql("select exists (select 1 from app.account_entry where account_id = ?)")
            .param(payload.id).query(Boolean::class.java).single()
        val lockedFieldChanged = payload.type != current.type || payload.currency != current.currency ||
            payload.initialBalanceMinor != current.initialBalanceMinor
        if (hasTransactions && lockedFieldChanged) throw CommandRejected("BR-ACC-008")
        // DEC-177: a linked goal locks the type and the initial balance too.
        val goalLinked = db.sql("select exists (select 1 from app.goal_account where account_id = ?)").param(payload.id).query(Boolean::class.java).single()
        // BR-ACC-027, BR-ACC-030: a card needs an account that has cards, and its fee the currency it was set in.
        if (payload.type != current.type && payload.type !in CARD_TYPES && holds(db, "account_has_cards", payload.id)) throw CommandRejected("BR-ACC-027", "linked")
        // BR-ACC-032: the pockets keep needing the type, the currency and the money of the account.
        val (pockets, pocketed) = db.sql("select count(*), coalesce(sum(amount_minor), 0) from app.pocket where account_id = ?").param(payload.id)
            .query { rs, _ -> rs.getInt(1) to rs.getLong(2) }.single()
        AccountType.entries.firstOrNull { it.code == payload.type }?.let { type ->
            Pockets.checkAccountChange(pockets, pocketed, type, payload.currency == current.currency, if (hasTransactions) current.balanceMinor else payload.initialBalanceMinor).orRejectWithReason()
        }
        if (payload.currency != current.currency && holds(db, "account_has_card_fee", payload.id)) throw CommandRejected("BR-ACC-030", "currency")
        if (goalLinked && (payload.type != current.type || payload.initialBalanceMinor != current.initialBalanceMinor)) throw CommandRejected("BR-ACC-008", "goal_linked")
        // A locked initial balance is history: it is not checked again against a new credit limit (BR-ACC-003);
        // the current balance is (BR-ACC-004).
        val account = if (hasTransactions) {
            support.validated(payload.copy(initialBalanceMinor = 0)).copy(initialBalanceMinor = current.initialBalanceMinor)
        } else {
            support.validated(payload)
        }
        val balance = if (hasTransactions) current.balanceMinor else account.initialBalanceMinor
        account.creditLimitMinor?.let { Accounts.checkCreditLimitChange(it, balance).orReject() }

        support.requireUserCurrency(db, payload.currency)
        support.requireUniqueName(db, account.name, payload.id)
        // BR-ACC-037, BR-ACC-047: how it charges and what its statement asks for are only of a credit card.
        if (account.type != AccountType.CREDIT_CARD) {
            support.setCharging(db, payload.id, CardCharging())
            support.setStatement(db, payload.id, null)
        }
        val before = cards.terms(db, payload.id)
        val today = cards.today(context)
        db.sql(
            """
            update app.account set name = ?, description = ?, type = ?, currency = ?, color = ?, initial_balance_minor = ?,
              balance_minor = ?, excluded_from_statistics = ?, min_alert_enabled = ?, min_alert_threshold_minor = ?,
              max_alert_enabled = ?, max_alert_threshold_minor = ?, credit_limit_minor = ?, interest_rate = ?, rate_type = ?,
              term_months = ?, cash_advance_rate = ?, cutoff_day = ?, payment_day = ?, cycle_since = ?
            where id = ?
            """,
        ).params(
            account.name, account.description, account.type.code, payload.currency, account.color, account.initialBalanceMinor,
            balance, payload.excludedFromStatistics, account.minAlertEnabled, account.minAlertThresholdMinor,
            account.maxAlertEnabled, account.maxAlertThresholdMinor, account.creditLimitMinor, account.interestRate,
            account.rateType?.code, account.termMonths, account.cashAdvanceRate, account.cutoffDay, account.paymentDay,
            CardCycle.since(before?.cycle, CardCycle.of(account.cutoffDay, account.paymentDay), current.cycleSince, account.initialBalanceMinor == current.initialBalanceMinor, today), payload.id,
        ).update()
        support.syncAlertStates(db, context.userId, payload.id, account)
        if (account.creditLimitMinor != current.limitMinor) support.recordLimit(db, context.userId, payload.id, account.creditLimitMinor, context.request.recordedAt)
        // Until the account has transactions its debt, rate and term can still change, and the plan with them. What a credit
        // card has in installments stays while its debt is the same (BR-ACC-041).
        if (!hasTransactions && (account.type != AccountType.CREDIT_CARD || lockedFieldChanged)) {
            val start = db.sql("select start_date from app.installment_plan where account_id = ? and origin_transaction_id is null").param(payload.id)
                .query(LocalDate::class.java).list().firstOrNull() ?: today
            support.replaceDebtPlan(db, plans, context.userId, payload.id, account, start)
        }
        // FR-ACC-041: what a credit card has in installments follows its new days and, when the user says so, its new rate.
        val now = cards.terms(db, payload.id)
        if (before != null && now != null && payload.pendingToo != null) plans.follow(db, context.userId, payload.id, before, now, payload.pendingToo, today)
        return support.version(db, payload.id)
    }
}

/** FR-ACC-010: deletes an account that nothing references (BR-ACC-009), naming what does otherwise. */
@Component
class DeleteAccountHandler(
    private val support: AccountSupport,
    private val plans: InstallmentPlans,
    private val events: ApplicationEventPublisher,
) : CommandHandler {
    override val type = "DeleteAccount"

    override fun sharedThings(request: CommandRequest) = support.idIn(request)

    override fun handle(context: CommandContext): Map<String, Any?> {
        val id = support.payload(context, AccountIdPayload::class.java).id
        val db = context.db
        val owned = db.sql("select user_id = app.current_user_id() from app.account where id = ? for update").param(id).query(Boolean::class.java).list().firstOrNull()
            ?: throw CommandRejected("BR-XCT-008", "not_found")
        if (!owned) throw CommandRejected("BR-SHR-001", "not_owner")

        fun count(sql: String, vararg params: Any) = db.sql(sql).params(*params).query(Long::class.java).single()
        fun names(sql: String) = db.sql(sql).params(List(sql.count { it == '?' }) { id }).query(String::class.java).list()

        val references = linkedMapOf<String, Any?>()
        // Soft-deleted transactions count too, so the stored history never breaks.
        count("select count(*) from app.transaction where ? in (account_id, source_account_id, destination_account_id)", id)
            .takeIf { it > 0 }?.let { references["transactions"] = it }
        // The planned payment of the account's own installment plan goes with the account.
        names("select name from app.planned_payment where ? in (account_id, destination_account_id) and installment_plan_id is null order by name")
            .takeIf { it.isNotEmpty() }?.let { references["plannedPayments"] = it }
        names("select b.name from app.budget_account ba join app.budget b on b.id = ba.budget_id where ba.account_id = ? order by b.name")
            .takeIf { it.isNotEmpty() }?.let { references["budgets"] = it }
        names("select g.name from app.goal g where exists (select 1 from app.goal_account ga where ga.goal_id = g.id and ga.account_id = ?) or exists (select 1 from app.goal_pocket gp join app.pocket p on p.id = gp.pocket_id where gp.goal_id = g.id and p.account_id = ?) order by g.name")
            .takeIf { it.isNotEmpty() }?.let { references["goals"] = it }
        count("select count(*) from app.debt where ? in (account_id, debt_account_id)", id)
            .takeIf { it > 0 }?.let { references["debts"] = it }
        // BR-ACC-009, DEC-123: the other members' planned payments on a joint account count, without their names.
        count("select app.member_planned_payments(?)", id).takeIf { it > 0 }?.let { references["memberPlannedPayments"] = it }
        if (references.isNotEmpty()) throw CommandRejected("BR-ACC-009", details = references)

        plans.deleteForAccount(db, id)
        // FR-ACC-021: every member of a joint account is told it was deleted.
        val name = db.sql("select name from app.account where id = ?").param(id).query(String::class.java).single()
        val members = db.sql("select user_id from app.membership where kind = 'account' and thing_id = ? and role = 'member'")
            .param(id).query(UUID::class.java).set()
        db.sql("delete from app.account where id = ?").param(id).update()
        if (members.isNotEmpty()) events.publishEvent(SharedThingDeleted(Thing("account", id), name, context.userId, members))
        return emptyMap()
    }
}

/**
 * DEC-177, DEC-194: disables an account whose balance is exactly 0. Its planned payments that never became a
 * transaction are deleted; the others lose their pending occurrences and produce no more. History stays.
 */
@Component
class DisableAccountHandler(private val support: AccountSupport) : CommandHandler {
    override val type = "DisableAccount"

    override fun sharedThings(request: CommandRequest) = support.idIn(request)

    override fun handle(context: CommandContext): Map<String, Any?> {
        val id = support.payload(context, AccountIdPayload::class.java).id
        val db = context.db
        val row = db.sql("select user_id = app.current_user_id(), balance_minor from app.account where id = ? for update").param(id)
            .query { rs, _ -> rs.getBoolean(1) to rs.getLong(2) }.list().firstOrNull() ?: throw CommandRejected("BR-XCT-008", "not_found")
        if (!row.first) throw CommandRejected("BR-SHR-001", "not_owner")
        if (row.second != 0L) throw CommandRejected("BR-ACC-026", "balance_not_zero")
        val deleted = db.sql(
            """
            delete from app.planned_payment p where ? in (p.account_id, p.destination_account_id) and p.installment_plan_id is null
              and not exists (select 1 from app.occurrence o where o.planned_payment_id = p.id and o.state = 'confirmed')
              and not exists (select 1 from app.share_payment s join app.occurrence o on o.id = s.occurrence_id where o.planned_payment_id = p.id)
            """,
        ).param(id).update()
        db.sql(
            """
            delete from app.occurrence o using app.planned_payment p where o.planned_payment_id = p.id and ? in (p.account_id, p.destination_account_id) and o.state = 'pending'
              and not exists (select 1 from app.share_payment s where s.occurrence_id = o.id)
            """,
        ).param(id).update()
        db.sql("update app.account set disabled = true where id = ?").param(id).update()
        return mapOf("deletedPlannedPayments" to deleted)
    }
}

/** DEC-177: a disabled account is offered again. */
@Component
class EnableAccountHandler(private val support: AccountSupport) : CommandHandler {
    override val type = "EnableAccount"

    override fun sharedThings(request: CommandRequest) = support.idIn(request)

    override fun handle(context: CommandContext): Map<String, Any?> {
        val id = support.payload(context, AccountIdPayload::class.java).id
        val owned = context.db.sql("select user_id = app.current_user_id() from app.account where id = ? for update").param(id)
            .query(Boolean::class.java).list().firstOrNull() ?: throw CommandRejected("BR-XCT-008", "not_found")
        if (!owned) throw CommandRejected("BR-SHR-001", "not_owner")
        context.db.sql("update app.account set disabled = false where id = ?").param(id).update()
        return emptyMap()
    }
}

