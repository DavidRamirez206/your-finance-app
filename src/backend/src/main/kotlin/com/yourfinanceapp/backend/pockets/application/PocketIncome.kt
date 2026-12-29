package com.yourfinanceapp.backend.pockets.application

import com.yourfinanceapp.backend.transactions.application.LedgerAccount
import com.yourfinanceapp.rules.account.Pockets
import com.yourfinanceapp.rules.ledger.TransactionType
import java.math.BigDecimal
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component

/** An income as it is, or was: what entered which account. */
data class AccountIncome(val accountId: UUID, val amountMinor: Long) {
    companion object {
        /** Null when it is not an income: transfers, loans and what a purchase gives back are not one (BR-ACC-035). */
        fun of(type: TransactionType, accountId: UUID?, amountMinor: Long): AccountIncome? =
            if (type == TransactionType.INCOME && accountId != null) AccountIncome(accountId, amountMinor) else null
    }
}

/** BR-ACC-035: the part of each new income that goes to the pockets of its account, kept in step when the income changes. */
@Component
class PocketIncome {
    private class Row(val part: Pockets.IncomePart, val accountId: UUID, val linked: Boolean)

    /**
     * Shares the income [transactionId], which was [before] and is [after] now, among the pockets. Answers the
     * [accounts], already locked, with what their pockets hold then: the balance is checked against it.
     */
    fun share(
        db: JdbcClient, userId: UUID, transactionId: UUID, recordedAt: Instant, accounts: Map<UUID, LedgerAccount>, before: AccountIncome?, after: AccountIncome?,
    ): Map<UUID, LedgerAccount> {
        val ids = listOfNotNull(before?.accountId, after?.accountId).distinct()
        if (ids.isEmpty()) return accounts
        val rows = db.sql(
            """
            select p.id, p.account_id, p.amount_minor, p.income_percent as percent, coalesce(sum(m.delta_minor), 0) as given, count(m.id) as moves,
                   max(m.income_percent) as applied
            from app.pocket p left join app.pocket_move m on m.pocket_id = p.id and m.transaction_id = ?
            where p.account_id = any(?) group by p.id order by p.id
            """,
        ).params(transactionId, ids.toTypedArray()).query { rs, _ ->
            // A corrected income keeps the percentage it was shared with.
            val applied: BigDecimal? = rs.getBigDecimal("applied")
            val percent = applied ?: rs.getBigDecimal("percent") ?: return@query null
            val part = Pockets.IncomePart(rs.getString("id"), percent, rs.getLong("amount_minor"), rs.getLong("given"), rs.getInt("moves"))
            Row(part, rs.getObject("account_id", UUID::class.java), linked = applied != null)
        }.list().filterNotNull()
        // Only a new income of the account is shared: correcting one from before the pocket took its part changes nothing.
        val isNew = after != null && before?.accountId != after.accountId
        val parts = rows.filter { it.linked || (isNew && it.accountId == after?.accountId) }
        val changed = mutableMapOf<UUID, Long>()
        for ((accountId, group) in parts.groupBy { it.accountId }) {
            val income = after?.takeIf { it.accountId == accountId }?.amountMinor
            for (move in Pockets.shareIncome(transactionId.toString(), income, group.map { it.part })) {
                val pocketId = UUID.fromString(move.pocketId)
                db.sql("update app.pocket set amount_minor = ? where id = ?").params(move.afterMinor, pocketId).update()
                db.sql("insert into app.pocket_move (id, user_id, pocket_id, delta_minor, amount_after_minor, recorded_at, transaction_id, income_percent) values (?, ?, ?, ?, ?, ?, ?, ?)")
                    .params(UUID.fromString(move.id), userId, pocketId, move.deltaMinor, move.afterMinor, recordedAt.atOffset(ZoneOffset.UTC), transactionId, move.percent).update()
                changed.merge(accountId, move.deltaMinor, Long::plus)
            }
        }
        // The device made its own shares meanwhile: every pocket is sent again, also those that did not change here.
        db.sql("update app.pocket set updated_at = now() where account_id = any(?)").param(ids.toTypedArray()).update()
        return accounts.mapValues { (id, account) -> changed[id]?.let { account.copy(pocketedMinor = account.pocketedMinor + it) } ?: account }
    }
}
