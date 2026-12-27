package com.yourfinanceapp.backend.groups.application

import com.yourfinanceapp.backend.common.commands.CommandContext
import com.yourfinanceapp.backend.common.commands.CommandHandler
import com.yourfinanceapp.backend.common.commands.CommandRejected
import com.yourfinanceapp.backend.common.commands.orReject
import com.yourfinanceapp.backend.common.commands.orRejectWithReason
import com.yourfinanceapp.backend.debts.application.DebtMovements
import com.yourfinanceapp.backend.transactions.application.TransactionLedger
import com.yourfinanceapp.rules.ledger.Refunds
import com.yourfinanceapp.rules.debt.DebtKind
import com.yourfinanceapp.rules.debt.DebtSource
import com.yourfinanceapp.rules.debt.Debts
import com.yourfinanceapp.rules.group.Groups
import com.yourfinanceapp.rules.group.SharedExpenses
import com.yourfinanceapp.rules.ledger.TransactionType
import java.time.LocalDate
import java.util.UUID
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component

/** The part of one of the user's expenses that a saved person owes them (FR-GRP-008); [id] is the debt it becomes. */
data class PersonPartPayload(val id: UUID, val transactionId: UUID, val counterpartyId: UUID, val amountMinor: Long, val dueDate: LocalDate? = null)

data class PartIdPayload(val id: UUID)

/** What the user spent their part of an expense somebody else paid on (BR-GRP-006). */
data class ClassifyPartPayload(val id: UUID, val categoryId: UUID)

/** BR-GRP-006: what others owe of an expense, or were asked for and did not answer yet. */
@Component
class SharedParts {
    fun of(db: JdbcClient, transactionId: UUID): Long = db.sql(
        """
        select app.shared_with_others(?) + coalesce((
          select sum(sh.amount_minor) from app.split_share sh join app.split s on s.id = sh.split_id where s.transaction_id = ? and sh.state = 'pending'), 0)
        """,
    ).params(transactionId, transactionId).query(Long::class.java).single()
}

/**
 * FR-GRP-008, DEC-251: the part of someone without the app is at once a debt they have with the user, with no money moving:
 * it already left with the expense.
 */
@Component
class ShareWithPersonHandler(private val ledger: TransactionLedger, private val debts: DebtMovements, private val parts: SharedParts) : CommandHandler {
    override val type = "ShareWithPerson"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = ledger.payload(context, PersonPartPayload::class.java)
        val db = context.db
        data class Expense(val expense: Boolean, val amount: Long, val currency: String, val account: UUID?)
        val expense = db.sql("select type = 'expense' and origin <> 'debt' and not deleted, amount_minor, currency, (select a.id from app.account a where a.id = account_id and a.user_id = app.current_user_id()) from app.transaction where id = ? and user_id = app.current_user_id() for update")
            .param(payload.transactionId).query { rs, _ -> Expense(rs.getBoolean(1), rs.getLong(2), rs.getString(3).trim(), rs.getObject(4, UUID::class.java)) }
            .list().firstOrNull() ?: throw CommandRejected("BR-XCT-008", "not_found")
        if (!expense.expense) throw CommandRejected(Groups.SPLIT_RULE, "not_expense")
        // The debt is the user's alone, so it needs an account of theirs.
        if (expense.account == null) throw CommandRejected(Groups.SPLIT_RULE, "joint_account")
        Refunds.checkDivide(db.sql("select refunded_minor from app.transaction where id = ?").param(payload.transactionId).query(Long::class.java).single()).orRejectWithReason()
        val person = db.sql("select exists (select 1 from app.counterparty where id = ? and user_id = app.current_user_id() and kind = 'person')")
            .param(payload.counterpartyId).query(Boolean::class.java).single()
        val today = debts.today(context.request.recordedAt, context.request.recordedZone)
        Debts.checkDefinition(DebtKind.LENT, DebtSource.PERSON, payload.amountMinor, payload.dueDate, today, hasCounterparty = person, hasAccount = true, needsDueDate = true).orReject()
        val asked = db.sql("select count(*) from app.debt where shared_transaction_id = ?").param(payload.transactionId).query(Int::class.java).single()
        if (asked >= Groups.MAX_FRIENDS_IN_SPLIT) throw CommandRejected(Groups.SPLIT_RULE, "too_many")
        SharedExpenses.checkFits(expense.amount, parts.of(db, payload.transactionId) + payload.amountMinor).orRejectWithReason()
        db.sql(
            """
            insert into app.debt (id, user_id, kind, source, counterparty_id, account_id, currency, principal_minor, outstanding_minor, due_date, status,
              shared_minor, shared_transaction_id)
            values (?, ?, 'lent', 'person', ?, ?, ?, ?, ?, ?, 'active', ?, ?)
            """,
        ).params(
            payload.id, context.userId, payload.counterpartyId, expense.account, expense.currency, payload.amountMinor, payload.amountMinor, payload.dueDate,
            payload.amountMinor, payload.transactionId,
        ).update()
        return debts.result(db, payload.id, emptyMap())
    }
}

/** FR-GRP-008: the user no longer expects that part: the debt goes and the expense is theirs again; repeating it changes nothing. */
@Component
class GiveUpPartHandler(private val ledger: TransactionLedger) : CommandHandler {
    override val type = "GiveUpPart"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val id = ledger.payload(context, PartIdPayload::class.java).id
        val db = context.db
        val found = db.sql("select shared_minor is not null and kind = 'lent' from app.debt where id = ? and user_id = app.current_user_id() for update").param(id)
            .query(Boolean::class.java).list().firstOrNull() ?: return emptyMap()
        if (!found) throw CommandRejected("BR-XCT-008", "not_found")
        val linked = db.sql("select exists (select 1 from app.debt_link where ? in (lender_debt_id, borrower_debt_id))").param(id).query(Boolean::class.java).single()
        val records = db.sql("select count(*) from app.debt_record where debt_id = ?").param(id).query(Int::class.java).single()
        SharedExpenses.checkGiveUp(linked, records).orRejectWithReason()
        db.sql("delete from app.debt where id = ?").param(id).update()
        return emptyMap()
    }
}

/** BR-GRP-006: the category of the user's part of an expense somebody else paid; it changes no money. */
@Component
class ClassifyPartHandler(private val ledger: TransactionLedger) : CommandHandler {
    override val type = "ClassifyPart"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = ledger.payload(context, ClassifyPartPayload::class.java)
        if (ledger.categoryType(context.db, payload.categoryId, TransactionType.EXPENSE) != TransactionType.EXPENSE) throw CommandRejected("BR-CAT-008", "type")
        val changed = context.db.sql("update app.debt set shared_category_id = ? where id = ? and user_id = app.current_user_id() and kind = 'borrowed' and shared_minor is not null")
            .params(payload.categoryId, payload.id).update()
        if (changed == 0) throw CommandRejected("BR-XCT-008", "not_found")
        return emptyMap()
    }
}
