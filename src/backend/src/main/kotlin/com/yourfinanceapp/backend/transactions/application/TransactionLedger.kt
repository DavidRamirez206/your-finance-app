package com.yourfinanceapp.backend.transactions.application

import com.fasterxml.jackson.core.JsonProcessingException
import com.fasterxml.jackson.databind.ObjectMapper
import com.yourfinanceapp.backend.accounts.application.AlertWatcher
import com.yourfinanceapp.backend.common.commands.CommandContext
import com.yourfinanceapp.backend.common.commands.CommandRejected
import com.yourfinanceapp.backend.common.commands.MalformedPayload
import com.yourfinanceapp.backend.common.commands.orReject
import com.yourfinanceapp.backend.common.commands.orRejectWithReason
import com.yourfinanceapp.backend.currencies.application.StoredRates
import com.yourfinanceapp.backend.installments.application.InstallmentPlans
import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.account.CardCharging
import com.yourfinanceapp.rules.account.JointAccounts
import com.yourfinanceapp.rules.account.Pockets
import com.yourfinanceapp.rules.category.Categories
import com.yourfinanceapp.rules.currency.Conversion
import com.yourfinanceapp.rules.interest.Amortization
import com.yourfinanceapp.rules.interest.PlanMethod
import com.yourfinanceapp.rules.interest.PlanTerms
import com.yourfinanceapp.rules.interest.RateType
import com.yourfinanceapp.rules.interest.Rates
import com.yourfinanceapp.rules.ledger.AccountLimits
import com.yourfinanceapp.rules.ledger.AccountRole
import com.yourfinanceapp.rules.ledger.AccountType
import com.yourfinanceapp.rules.ledger.LatestTransaction
import com.yourfinanceapp.rules.ledger.LedgerEntry
import com.yourfinanceapp.rules.ledger.OccurredOn
import com.yourfinanceapp.rules.ledger.OriginalAmount
import com.yourfinanceapp.rules.ledger.PaymentMethod
import com.yourfinanceapp.rules.ledger.TransactionDraft
import com.yourfinanceapp.rules.ledger.TransactionOrigin
import com.yourfinanceapp.rules.ledger.TransactionType
import com.yourfinanceapp.rules.ledger.Transactions
import com.yourfinanceapp.rules.text.TextLimits
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import org.springframework.context.ApplicationEventPublisher
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component

/** Payload of `RecordTransaction` and `EditTransaction`: the whole transaction as the user left it. */
data class TransactionPayload(
    val id: UUID,
    val type: String,
    val amountMinor: Long,
    val accountId: UUID? = null,
    val sourceAccountId: UUID? = null,
    val destinationAccountId: UUID? = null,
    val destinationAmountMinor: Long? = null,
    val categoryId: UUID? = null,
    val note: String? = null,
    val tagIds: List<UUID> = emptyList(),
    val counterpartyId: UUID? = null,
    val paymentMethod: String? = null,
    val warrantyMonths: Int? = null,
    val warrantyProduct: String? = null,
    val grossAmountMinor: Long? = null,
    val installments: Int = 1,
    /** DEC-190: the operating costs of an income with a gross amount. */
    val operatingCosts: List<OperatingCostPayload> = emptyList(),
    /** BR-TRX-027: what the user typed, when it was in another currency than the account's; both or none. */
    val originalAmountMinor: Long? = null,
    val originalCurrency: String? = null,
    /** BR-TRX-030: the day it happened, when it is not the day it is recorded. */
    val occurredOn: LocalDate? = null,
    /** BR-TRX-032: installments without interest. */
    val interestFree: Boolean = false,
    /** BR-TRX-032: paid in one installment, with a month of interest. */
    val interestInOne: Boolean = false,
    /** BR-TRX-028: the debit card it is paid with. */
    val debitCardId: UUID? = null,
)

data class OperatingCostPayload(val concept: String, val amountMinor: Long)

data class ReclassifyPayload(val id: UUID, val note: String? = null, val categoryId: UUID? = null, val tagIds: List<UUID> = emptyList())

data class TransactionIdPayload(val id: UUID)

/** An account as the ledger needs it, read under a row lock. */
data class LedgerAccount(
    val id: UUID,
    val type: AccountType,
    val currency: String,
    val balanceMinor: Long,
    val creditLimitMinor: Long?,
    val lastSequence: Long,
    val interestRate: BigDecimal?,
    val rateType: RateType?,
    /** DEC-173: a credit card's cash advance rate. */
    val cashAdvanceRate: BigDecimal? = null,
    /** BR-ACC-034: the billing cycle of a credit card, when the user gave its days. */
    val cycle: com.yourfinanceapp.rules.account.CardCycle? = null,
    /** BR-ACC-037: how a credit card charges what is paid in installments. */
    val charging: CardCharging = CardCharging(),
    /** The account's owner, whose ledger entries these are (ADR-0027). */
    val ownerId: UUID,
    /** Someone besides the owner is a member (BR-ACC-025). */
    val joint: Boolean = false,
    /** What its pockets hold (BR-ACC-032). */
    val pocketedMinor: Long = 0,
) {
    val limits: AccountLimits get() = AccountLimits(type, creditLimitMinor, pocketedMinor)
}

/** The balance of a joint account changed; its members' alerts are checked after commit (FR-ACC-020). */
data class JointBalanceChanged(val accountId: UUID)

/** A stored transaction, read under a row lock. */
data class StoredTransaction(val id: UUID, val type: TransactionType, val origin: String, val recordedAt: Instant, val recordedZone: String)

/** A checked transaction with the accounts it affects. */
class PreparedTransaction(
    val payload: TransactionPayload,
    val draft: TransactionDraft,
    val accounts: Map<UUID, LedgerAccount>,
    /** Balance change per affected account. */
    val deltas: Map<UUID, Long>,
    val warrantyProduct: String?,
) {
    val type: TransactionType get() = draft.type
    val mainAccount: LedgerAccount get() = accounts.getValue((payload.accountId ?: payload.sourceAccountId)!!)
    val currency: String get() = mainAccount.currency
}

/** Shared steps of the transaction commands: locks, checks and the effect on account balances. */
@Component
class TransactionLedger(
    private val mapper: ObjectMapper,
    private val plans: InstallmentPlans,
    private val alerts: AlertWatcher,
    private val events: ApplicationEventPublisher,
    private val rates: StoredRates,
) {

    fun <T> payload(context: CommandContext, type: Class<T>): T =
        try {
            mapper.treeToValue(context.request.payload, type)
        } catch (e: JsonProcessingException) {
            throw MalformedPayload(e)
        } catch (e: IllegalArgumentException) {
            throw MalformedPayload(e)
        }

    /**
     * Locks the accounts in a fixed order (by id), so two commands never wait for each other. Each account's
     * advisory lock comes first: the lock of a shared thing (ADR-0030), which a joint account is, so a write
     * and an acceptance that makes the account joint never interleave. A joint account is written only
     * online, through its own endpoint ([online], BR-ACC-020).
     */
    fun lockAccounts(db: JdbcClient, ids: Collection<UUID>, online: Boolean = false): Map<UUID, LedgerAccount> {
        val sorted = ids.distinct().sorted()
        sorted.forEach { db.sql("select pg_advisory_xact_lock(hashtextextended(?, 0))").param(it.toString()).query { _, _ -> 0 }.list() }
        return sorted.associateWith { id ->
            val account = db.sql(
                """
                select type, currency, balance_minor, credit_limit_minor, last_sequence, interest_rate, rate_type, cash_advance_rate, cutoff_day, payment_day, installment_method, first_interest_free, user_id, app.is_joint(id) as joint,
                       (select coalesce(sum(p.amount_minor), 0) from app.pocket p where p.account_id = account.id) as pocketed
                from app.account where id = ? for update
                """,
            ).param(id).query { rs, _ ->
                LedgerAccount(
                    id = id,
                    type = AccountType.fromCode(rs.getString("type")),
                    currency = rs.getString("currency").trim(),
                    balanceMinor = rs.getLong("balance_minor"),
                    creditLimitMinor = rs.getObject("credit_limit_minor") as Long?,
                    lastSequence = rs.getLong("last_sequence"),
                    interestRate = rs.getBigDecimal("interest_rate"),
                    rateType = rs.getString("rate_type")?.let { code -> RateType.entries.first { it.code == code } },
                    cashAdvanceRate = rs.getBigDecimal("cash_advance_rate"),
                    cycle = com.yourfinanceapp.rules.account.CardCycle.of(rs.getObject("cutoff_day", Integer::class.java)?.toInt(), rs.getObject("payment_day", Integer::class.java)?.toInt()),
                    charging = CardCharging(PlanMethod.fromCode(rs.getString("installment_method")), rs.getBoolean("first_interest_free")),
                    ownerId = rs.getObject("user_id", UUID::class.java),
                    joint = rs.getBoolean("joint"),
                    pocketedMinor = rs.getLong("pocketed"),
                )
            }.list().firstOrNull() ?: throw CommandRejected("BR-XCT-008", "not_found")
            if (account.joint && !online) throw CommandRejected(JointAccounts.ONLINE_RULE, "online_only", mapOf("accountId" to id))
            account
        }
    }

    /** BR-ACC-020: a change that touches a joint account without changing balances is online too. */
    fun requireOnlineFor(db: JdbcClient, transactionId: UUID, online: Boolean) {
        if (online) return
        val joint = db.sql(
            """
            select exists (select 1 from app.transaction t where t.id = ?
              and (app.is_joint(t.account_id) or app.is_joint(t.source_account_id) or app.is_joint(t.destination_account_id)))
            """,
        ).param(transactionId).query(Boolean::class.java).single()
        if (joint) throw CommandRejected(JointAccounts.ONLINE_RULE, "online_only")
    }

    /**
     * The user's transaction under a row lock. Another member's transaction of a joint account is visible
     * but never changed by the user (BR-ACC-021).
     */
    fun currencyOf(db: JdbcClient, transactionId: UUID): String =
        db.sql("select currency from app.transaction where id = ?").param(transactionId).query(String::class.java).single().trim()

    fun lockTransaction(db: JdbcClient, id: UUID): StoredTransaction {
        // Read without a row lock: another member's row is visible to the user but never updatable by them.
        val author = db.sql("select coalesce(author_id::text, '') from app.transaction where id = ? and not deleted").param(id)
            .query(String::class.java).list().firstOrNull() ?: throw CommandRejected("BR-XCT-008", "not_found")
        JointAccounts.checkAuthor(author.ifEmpty { null }, db.sql("select app.current_user_id()::text").query(String::class.java).single()).orReject()
        return db.sql("select type, origin, recorded_at, recorded_zone from app.transaction where id = ? and not deleted for update")
            .param(id)
            .query { rs, _ ->
                StoredTransaction(
                    id, TransactionType.fromCode(rs.getString("type")), rs.getString("origin"),
                    rs.getObject("recorded_at", java.time.OffsetDateTime::class.java).toInstant(), rs.getString("recorded_zone"),
                )
            }.list().firstOrNull() ?: throw CommandRejected("BR-XCT-008", "not_found")
    }

    /** The type the category has in a record of [type]: that one when it serves for both (BR-CAT-011). */
    fun categoryType(db: JdbcClient, categoryId: UUID?, type: TransactionType): TransactionType? =
        categoryId?.let { id ->
            db.sql("select type, both_types from app.category where id = ?").param(id)
                .query { rs, _ -> Categories.typeIn(type.code, rs.getString(1), rs.getBoolean(2)) }.list().firstOrNull()
                ?.let(TransactionType::fromCode) ?: throw CommandRejected("BR-XCT-008", "not_found")
        }

    fun requireTags(db: JdbcClient, tagIds: List<UUID>) {
        val ids = tagIds.distinct()
        if (ids.isEmpty()) return
        val found = db.sql("select count(*) from app.tag where id in (${ids.joinToString { "?" }})").params(ids).query(Long::class.java).single()
        if (found != ids.size.toLong()) throw CommandRejected("BR-XCT-008", "not_found")
    }

    /** Runs the field checks of the `rules` module against the server's data (BR-XCT-008). */
    fun prepare(db: JdbcClient, payload: TransactionPayload, accounts: Map<UUID, LedgerAccount>): PreparedTransaction {
        val type = TransactionType.entries.firstOrNull { it.code == payload.type } ?: throw CommandRejected("BR-TRX-002")
        val method = payload.paymentMethod?.let { PaymentMethod.fromCode(it) ?: throw CommandRejected("BR-TRX-005") }
        val transfer = type == TransactionType.TRANSFER
        val account = if (transfer) null else payload.accountId?.let(accounts::get)
        val source = if (transfer) payload.sourceAccountId?.let(accounts::get) else null
        val destination = if (transfer) payload.destinationAccountId?.let(accounts::get) else null
        if (payload.counterpartyId != null) {
            val known = db.sql("select count(*) from app.counterparty where id = ?").param(payload.counterpartyId).query(Long::class.java).single()
            if (known == 0L) throw CommandRejected("BR-XCT-008", "not_found")
        }
        requireTags(db, payload.tagIds)
        val original = OriginalAmount.of(payload.originalAmountMinor, payload.originalCurrency)
        if (original == null && (payload.originalAmountMinor != null || payload.originalCurrency != null)) throw CommandRejected("BR-TRX-027", "incomplete")
        if (original != null && !db.sql("select exists (select 1 from app.currency where code = ?)").param(original.currency).query(Boolean::class.java).single()) {
            throw CommandRejected("FR-CUR-002", "not_offered")
        }

        val draft = Transactions.check(
            TransactionDraft(
                type = type,
                amountMinor = payload.amountMinor,
                accountType = account?.type,
                categoryType = categoryType(db, payload.categoryId, type),
                sourceType = source?.type,
                destinationType = destination?.type,
                sameAccount = source != null && source.id == destination?.id,
                crossCurrency = source != null && destination != null && source.currency != destination.currency,
                destinationAmountMinor = payload.destinationAmountMinor,
                paymentMethod = method,
                note = payload.note,
                tagIds = payload.tagIds.map(UUID::toString),
                hasCounterparty = payload.counterpartyId != null,
                warrantyMonths = payload.warrantyMonths,
                grossAmountMinor = payload.grossAmountMinor,
                installments = payload.installments,
                operatingCosts = payload.operatingCosts.map { com.yourfinanceapp.rules.ledger.OperatingCost(it.concept, it.amountMinor) },
                currency = (account ?: source)?.currency,
                original = original,
                interestFree = payload.interestFree,
                interestInOne = payload.interestInOne,
            ),
        ).orReject()
        // FR-WAR-005: the product is named only on an expense with a warranty.
        val product = TextLimits.checkOptional(payload.warrantyProduct, TextLimits.NAME, "FR-WAR-005", com.yourfinanceapp.rules.text.TextKind.NAME).orReject()
        if (product != null && draft.warrantyMonths == null) throw CommandRejected("FR-WAR-005")

        val deltas = Transactions.effects(draft).associate { effect ->
            when (effect.role) {
                AccountRole.ACCOUNT -> account!!.id
                AccountRole.SOURCE -> source!!.id
                AccountRole.DESTINATION -> destination!!.id
            } to effect.deltaMinor
        }
        return PreparedTransaction(payload, draft, accounts, deltas, product)
    }

    /** Balance change per account that the transaction has in the ledger now. */
    fun currentDeltas(db: JdbcClient, transactionId: UUID): Map<UUID, Long> =
        db.sql("select account_id, delta_minor from app.account_entry where transaction_id = ? and not deleted")
            .param(transactionId)
            .query { rs, _ -> rs.getObject("account_id", UUID::class.java) to rs.getLong("delta_minor") }
            .list().toMap()

    /** BR-TRX-010: the transaction is the latest of every account it affects. */
    fun requireLatest(db: JdbcClient, transactionId: UUID, accountIds: Collection<UUID>) {
        val latest = accountIds.associate { accountId ->
            accountId.toString() to db.sql(
                "select sequence, transaction_id from app.account_entry where account_id = ? and not deleted order by sequence desc limit 1",
            ).param(accountId).query { rs, _ ->
                LedgerEntry(accountId.toString(), rs.getLong("sequence"), rs.getObject("transaction_id", UUID::class.java).toString())
            }.list()
        }
        LatestTransaction.checkFullEdit(transactionId.toString(), latest).orReject()
    }

    /** BR-PLN-013: the transactions are, together, the latest of every account they affect. */
    fun requireLatestTogether(db: JdbcClient, transactionIds: Set<UUID>, accountIds: Collection<UUID>) {
        val ids = transactionIds.map(UUID::toString).toSet()
        val entries = accountIds.associate { accountId ->
            accountId.toString() to db.sql("select sequence, transaction_id from app.account_entry where account_id = ? and not deleted")
                .param(accountId).query { rs, _ ->
                    LedgerEntry(accountId.toString(), rs.getLong("sequence"), rs.getObject("transaction_id", UUID::class.java).toString())
                }.list()
        }
        LatestTransaction.checkGroupDelete(ids, entries).orReject()
    }

    /** The account of an income or expense, or the source of a transfer. */
    fun mainAccountId(db: JdbcClient, transactionId: UUID): UUID? =
        db.sql("select coalesce(account_id, source_account_id) from app.transaction where id = ?").param(transactionId)
            .query(UUID::class.java).list().firstOrNull()

    /**
     * BR-XCT-007: a transaction cannot be recorded with a time earlier than the latest transaction already
     * stored for any account it affects. Checked under the account locks, so the order of arrival
     * (`sequence`) is always the order by time of BR-TRX-009; equal times keep the order of arrival.
     */
    fun requireNotBeforeLatest(db: JdbcClient, accountIds: Collection<UUID>, recordedAt: Instant) {
        for (accountId in accountIds.sorted()) {
            val newer = db.sql("select exists (select 1 from app.account_entry where account_id = ? and not deleted and recorded_at > ?)")
                .params(accountId, recordedAt.atOffset(ZoneOffset.UTC)).query(Boolean::class.java).single()
            if (newer) throw CommandRejected("BR-XCT-007", "before_latest", mapOf("accountId" to accountId))
        }
    }

    /**
     * BR-TRX-012: a transaction moves to an account only if it would also be the latest there, that is,
     * the account has no transaction with a later time; with equal times the order of recording decides.
     */
    fun requireLatestIn(db: JdbcClient, accountId: UUID, recordedAt: Instant) {
        val newer = db.sql("select exists (select 1 from app.account_entry where account_id = ? and not deleted and recorded_at > ?)")
            .params(accountId, recordedAt.atOffset(ZoneOffset.UTC)).query(Boolean::class.java).single()
        if (newer) throw CommandRejected("BR-TRX-012")
    }

    /**
     * Replaces the effect [old] of a transaction with [new] in one operation (BR-TRX-012): every
     * resulting balance respects its account's bound (BR-TRX-008, BR-ACC-004) or nothing changes.
     * Returns the balance of each affected account.
     */
    fun replaceEffects(
        db: JdbcClient,
        userId: UUID,
        transactionId: UUID,
        recordedAt: Instant,
        accounts: Map<UUID, LedgerAccount>,
        old: Map<UUID, Long>,
        new: Map<UUID, Long>,
    ): Map<UUID, Long> {
        val affected = (old.keys + new.keys).sorted()
        val balances = affected.associateWith { id ->
            val account = accounts.getValue(id)
            val balance = Math.addExact(Math.subtractExact(account.balanceMinor, old[id] ?: 0L), new[id] ?: 0L)
            val refused = if (balance == account.balanceMinor) null else account.limits.checkBalance(balance) as? RuleResult.Rejected
            if (refused != null) {
                // The money that could leave the account without this transaction's own effect.
                val available = account.limits.availableMinor(account.balanceMinor - (old[id] ?: 0L))
                val inPockets = refused.violation.ruleId == Pockets.RULE
                throw CommandRejected(refused.violation.ruleId, if (inPockets) refused.violation.detail else null, mapOf("accountId" to id, "availableMinor" to available))
            }
            balance
        }
        for (id in affected) {
            val account = accounts.getValue(id)
            val balance = balances.getValue(id)
            val newDelta = new[id]
            var lastSequence = account.lastSequence
            when {
                id in old && newDelta != null ->
                    db.sql("update app.account_entry set delta_minor = ?, balance_after_minor = ? where account_id = ? and transaction_id = ? and not deleted")
                        .params(newDelta, balance, id, transactionId).update()
                id in old ->
                    db.sql("update app.account_entry set deleted = true where account_id = ? and transaction_id = ? and not deleted")
                        .params(id, transactionId).update()
                else -> {
                    lastSequence += 1
                    db.sql(
                        """
                        insert into app.account_entry (user_id, account_id, sequence, transaction_id, delta_minor, balance_after_minor, recorded_at)
                        values (?, ?, ?, ?, ?, ?, ?)
                        """,
                    ).params(account.ownerId, id, lastSequence, transactionId, newDelta, balance, recordedAt.atOffset(ZoneOffset.UTC)).update()
                }
            }
            db.sql("update app.account set balance_minor = ?, last_sequence = ? where id = ?").params(balance, lastSequence, id).update()
            // BR-ACC-006, BR-ACC-007: a crossing notifies once. Each member of a joint account has their own
            // alerts, read in their own transaction after this one commits (FR-ACC-020).
            if (balance != account.balanceMinor) {
                if (account.joint) events.publishEvent(JointBalanceChanged(id)) else alerts.balanceChanged(db, userId, id)
            }
        }
        return balances
    }

    /** Whether a transaction with the effect [old] can go: it is the latest of its accounts and none of its money is in a pocket (BR-ACC-032). */
    fun canGo(db: JdbcClient, transactionId: UUID, accounts: Map<UUID, LedgerAccount>, old: Map<UUID, Long>): Boolean =
        runCatching { requireLatest(db, transactionId, old.keys) }.isSuccess &&
            old.all { (id, delta) -> accounts.getValue(id).let { it.limits.checkBalance(it.balanceMinor - delta) is RuleResult.Ok } }

    /** DEC-190: the operating costs of a transaction, replaced as a whole, concepts trimmed, in the order typed. */
    fun replaceOperatingCosts(db: JdbcClient, userId: UUID, transactionId: UUID, costs: List<com.yourfinanceapp.rules.ledger.OperatingCost>) {
        db.sql("delete from app.transaction_operating_cost where transaction_id = ?").param(transactionId).update()
        costs.forEachIndexed { i, c ->
            db.sql("insert into app.transaction_operating_cost (user_id, transaction_id, position, concept, amount_minor) values (?, ?, ?, ?, ?)")
                .params(userId, transactionId, i + 1, c.concept.trim(), c.amountMinor).update()
        }
    }

    fun replaceTags(db: JdbcClient, userId: UUID, transactionId: UUID, tagIds: List<String>) {
        db.sql("delete from app.transaction_tag where transaction_id = ?").param(transactionId).update()
        for (tagId in tagIds) {
            db.sql("insert into app.transaction_tag (user_id, transaction_id, tag_id) values (?, ?, ?)")
                .params(userId, transactionId, UUID.fromString(tagId)).update()
        }
    }

    /** BR-CUR-002: the rate to the local currency the transaction keeps, null while the rates of its date are not known. */
    fun localRate(db: JdbcClient, userId: UUID, prepared: PreparedTransaction, recordedAt: Instant): BigDecimal? =
        rates.toLocal(db, userId, prepared.draft.amountMinor, prepared.currency, prepared.draft.original, recordedAt.atOffset(ZoneOffset.UTC).toLocalDate())

    fun effectiveRate(prepared: PreparedTransaction): BigDecimal? =
        prepared.draft.destinationAmountMinor?.let { Conversion.effectiveRate(prepared.draft.amountMinor, it) }

    /**
     * BR-ACC-013: whether [edited], about to be written, has everything its installments are made of as it is now, so they
     * stay: the user may have put it in them another day, or in another number (BR-ACC-041). Asked before writing it.
     */
    fun keepsPlan(db: JdbcClient, edited: PreparedTransaction, occurredOn: java.time.LocalDate?): Boolean = db.sql(
        """
        select type = ? and coalesce(account_id, source_account_id) = ? and amount_minor = ? and installments = ? and interest_free = ? and interest_in_one = ?
          and occurred_on is not distinct from ?::date
        from app.transaction where id = ?
        """,
    ).params(
        edited.type.code, edited.mainAccount.id, edited.draft.amountMinor, edited.draft.installments, edited.draft.interestFree, edited.draft.interestInOne, occurredOn, edited.payload.id,
    ).query(Boolean::class.java).single()

    /**
     * FR-ACC-014: with more than one installment, a credit card purchase or cash advance gets a plan at the
     * rate of the card and charged as the card does at that moment (BR-ACC-013); a previous plan of the same
     * transaction is replaced.
     */
    fun replacePlan(db: JdbcClient, userId: UUID, prepared: PreparedTransaction, recordedAt: Instant, zone: String) {
        val transactionId = prepared.payload.id
        plans.deleteForOrigin(db, transactionId)
        // BR-DBT-011: money borrowed from a bank loan is repaid in fixed installments over the loan's term.
        val main = prepared.mainAccount
        if (prepared.draft.type == TransactionType.TRANSFER && main.type == AccountType.LOAN) {
            val term = db.sql("select term_months from app.account where id = ?").param(main.id).query(Int::class.java).single()
            val monthlyRate = Rates.monthly(main.interestRate!!, main.rateType!!)
            val start = recordedAt.atZone(ZoneId.of(zone)).toLocalDate()
            plans.create(
                db, userId, planId(transactionId), main.id, transactionId, plans.name(db, main.id, prepared.draft.note, null),
                prepared.draft.amountMinor, PlanTerms(monthlyRate),
                start, Amortization.fixedInstallment(prepared.draft.amountMinor, term, monthlyRate, start),
            )
            return
        }
        if (!Transactions.hasPlan(prepared.draft.installments, prepared.draft.interestInOne)) return
        val card = prepared.mainAccount
        val advance = prepared.draft.type == TransactionType.TRANSFER
        val terms = if (prepared.draft.interestFree) PlanTerms(BigDecimal.ZERO)
        else card.charging.terms(Rates.monthly(com.yourfinanceapp.rules.account.Accounts.cardRate(card.interestRate!!, card.cashAdvanceRate, advance), card.rateType!!), advance)
        val start = recordedAt.atZone(ZoneId.of(zone)).toLocalDate()
        plans.create(
            db, userId, planId(transactionId), card.id, transactionId, plans.name(db, card.id, prepared.draft.note, prepared.payload.categoryId),
            prepared.draft.amountMinor, terms, start, Amortization.card(prepared.draft.amountMinor, prepared.draft.installments, terms, start, card.cycle),
        )
    }

    /**
     * BR-TRX-028: the debit card to store: the [requested] one while it is the user's and spends from the account, or
     * the one it had, [kept]. A card that was deleted or moved meanwhile never stops what was paid with it.
     */
    fun debitCard(db: JdbcClient, requested: UUID?, accountId: UUID?, method: PaymentMethod?, kept: UUID? = null): UUID? = when {
        method != PaymentMethod.DEBIT_CARD || accountId == null -> null
        requested == null || requested == kept -> kept
        else -> db.sql("select id from app.card where id = ? and kind = 'debit' and account_id = ? and user_id = app.current_user_id()").params(requested, accountId).query(UUID::class.java).list().firstOrNull()
    }

    /** Stores a checked transaction; its effect on the balances is applied with [replaceEffects]. */
    fun insert(
        db: JdbcClient,
        userId: UUID,
        prepared: PreparedTransaction,
        recordedAt: Instant,
        zone: String,
        receivedAt: Instant,
        origin: TransactionOrigin = TransactionOrigin.MANUAL,
        originRef: UUID? = null,
    ) {
        val payload = prepared.payload
        val draft = prepared.draft
        val transfer = draft.type == TransactionType.TRANSFER
        val day = OccurredOn.check(payload.occurredOn, recordedAt, zone).orRejectWithReason()
        val happenedAt = OccurredOn.instant(day, recordedAt, zone)
        db.sql(
            """
            insert into app.transaction (id, user_id, type, amount_minor, currency, account_id, source_account_id, destination_account_id,
              destination_amount_minor, effective_rate, category_id, note, counterparty_id, payment_method, warranty_months,
              warranty_product, gross_amount_minor, installments, original_amount_minor, original_currency, recorded_at, recorded_zone,
              received_at, local_rate, origin, origin_ref, occurred_on, interest_free, interest_in_one, debit_card_id)
            values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
        ).params(
            payload.id, userId, draft.type.code, draft.amountMinor, prepared.currency,
            if (transfer) null else payload.accountId, if (transfer) payload.sourceAccountId else null,
            if (transfer) payload.destinationAccountId else null, draft.destinationAmountMinor, effectiveRate(prepared),
            payload.categoryId, draft.note, payload.counterpartyId, draft.paymentMethod!!.code, draft.warrantyMonths,
            prepared.warrantyProduct, draft.grossAmountMinor, draft.installments, draft.original?.amountMinor, draft.original?.currency,
            recordedAt.atOffset(ZoneOffset.UTC), zone, receivedAt.atOffset(ZoneOffset.UTC),
            localRate(db, userId, prepared, happenedAt), origin.code, originRef, day, draft.interestFree, draft.interestInOne,
            debitCard(db, payload.debitCardId, payload.accountId, draft.paymentMethod),
        ).update()
    }

    companion object {
        /** The plan of a transaction has an id derived from it, so a device can know it before uploading. */
        fun planId(transactionId: UUID): UUID = InstallmentPlans.planId(transactionId)
    }
}
