package com.yourfinanceapp.backend.pockets.application

import com.yourfinanceapp.backend.accounts.application.AlertWatcher
import com.yourfinanceapp.backend.accounts.application.EnabledAccounts
import com.yourfinanceapp.backend.common.commands.CommandContext
import com.yourfinanceapp.backend.common.commands.CommandHandler
import com.yourfinanceapp.backend.common.commands.CommandRejected
import com.yourfinanceapp.backend.common.commands.orRejectWithReason
import com.yourfinanceapp.backend.transactions.application.LedgerAccount
import com.yourfinanceapp.backend.transactions.application.TransactionLedger
import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.account.Accounts
import com.yourfinanceapp.rules.account.Pockets
import java.math.BigDecimal
import java.time.ZoneOffset
import java.util.UUID
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component

/** A pocket as the user left it; [accountId] is only read when it is created: a pocket never changes account. */
data class PocketPayload(
    val id: UUID, val accountId: UUID? = null, val name: String = "", val color: String = "", val icon: String = "",
    /** BR-ACC-035: the part of each new income that goes to it, 0 when none; null when the app does not know of it. */
    val incomePercent: BigDecimal? = null,
)

/** Money put in a pocket, positive, or taken out of it, negative. */
data class PocketMovePayload(val id: UUID, val pocketId: UUID, val deltaMinor: Long)

/** [onlyEmpty] comes from the apps that know DEC-279; without it, an older app deletes a pocket with money, which never left its account (DEC-294). */
data class PocketIdPayload(val id: UUID, val onlyEmpty: Boolean = false)

/** What the pocket commands share: the pocket, read under the lock of its account, and the checks of its data. */
@Component
class PocketSupport(private val ledger: TransactionLedger) {
    class Stored(val id: UUID, val amountMinor: Long, val account: LedgerAccount)

    fun <T> payload(context: CommandContext, type: Class<T>): T = ledger.payload(context, type)

    /** The account's lock is the one its transactions take, so what is set aside and what is spent never cross. */
    fun account(db: JdbcClient, id: UUID): LedgerAccount {
        val mine = db.sql("select exists (select 1 from app.account where id = ? and user_id = app.current_user_id())").param(id).query(Boolean::class.java).single()
        if (!mine) throw CommandRejected("BR-XCT-008", "not_found")
        // A joint account has no pockets; it is told so, and not that a connection is needed.
        return ledger.lockAccounts(db, listOf(id), online = true).getValue(id)
    }

    fun lock(db: JdbcClient, id: UUID): Stored {
        val accountId = db.sql("select account_id from app.pocket where id = ?").param(id).query(UUID::class.java).list().firstOrNull() ?: throw CommandRejected("BR-XCT-008", "not_found")
        val account = account(db, accountId)
        val amount = db.sql("select amount_minor from app.pocket where id = ? for update").param(id).query(Long::class.java).list().firstOrNull() ?: throw CommandRejected("BR-XCT-008", "not_found")
        return Stored(id, amount, account)
    }

    /** Name, color and icon, ready to store. */
    fun checked(db: JdbcClient, payload: PocketPayload, accountId: UUID): Triple<String, String, String> {
        val others = db.sql("select name from app.pocket where account_id = ? and id <> ?").params(accountId, payload.id).query(String::class.java).list()
        val name = Pockets.checkName(payload.name, others).orRejectWithReason()
        val color = (Accounts.checkColor(payload.color) as? RuleResult.Ok)?.value ?: throw CommandRejected(Pockets.RULE, "color")
        val known = db.sql("select exists (select 1 from app.icon_catalog where key = ?)").param(payload.icon).query(Boolean::class.java).single()
        if (!known) throw CommandRejected(Pockets.RULE, "icon")
        return Triple(name, color, payload.icon)
    }

    /** The part of each new income, ready to store; one that is not sent stays as it was. */
    fun incomePercent(db: JdbcClient, payload: PocketPayload, accountId: UUID): BigDecimal? {
        if (payload.incomePercent == null) return db.sql("select income_percent from app.pocket where id = ?").param(payload.id).query { rs, _ -> listOf(rs.getBigDecimal(1)) }.list().firstOrNull()?.first()
        val others = db.sql("select income_percent from app.pocket where account_id = ? and id <> ? and income_percent is not null").params(accountId, payload.id).query(BigDecimal::class.java).list()
        return Pockets.checkIncomePercent(payload.incomePercent, others).orRejectWithReason()
    }

    fun version(db: JdbcClient, id: UUID): Map<String, Any?> = mapOf("version" to db.sql("select version from app.pocket where id = ?").param(id).query(Long::class.java).single())
}

/** FR-ACC-027: an empty pocket in one of the user's own accounts. */
@Component
class CreatePocketHandler(private val support: PocketSupport) : CommandHandler {
    override val type = "CreatePocket"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = support.payload(context, PocketPayload::class.java)
        val db = context.db
        val account = support.account(db, payload.accountId ?: throw CommandRejected("BR-XCT-008", "not_found"))
        EnabledAccounts.require(db, listOf(account.id))
        val existing = db.sql("select count(*) from app.pocket where account_id = ?").param(account.id).query(Int::class.java).single()
        Pockets.checkNew(account.type, account.joint, existing).orRejectWithReason()
        val (name, color, icon) = support.checked(db, payload, account.id)
        db.sql("insert into app.pocket (id, user_id, account_id, name, color, icon, income_percent) values (?, ?, ?, ?, ?, ?, ?)")
            .params(payload.id, context.userId, account.id, name, color, icon, support.incomePercent(db, payload, account.id)).update()
        return support.version(db, payload.id)
    }
}

/** FR-ACC-027, FR-ACC-031: the name, the color and the icon of a pocket, and the part of each income it takes. */
@Component
class UpdatePocketHandler(private val support: PocketSupport) : CommandHandler {
    override val type = "UpdatePocket"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = support.payload(context, PocketPayload::class.java)
        val db = context.db
        val pocket = support.lock(db, payload.id)
        val (name, color, icon) = support.checked(db, payload, pocket.account.id)
        db.sql("update app.pocket set name = ?, color = ?, icon = ?, income_percent = ? where id = ?").params(name, color, icon, support.incomePercent(db, payload, pocket.account.id), pocket.id).update()
        return support.version(db, pocket.id)
    }
}

/** FR-ACC-027, BR-ACC-032: an empty pocket goes with its history. */
@Component
class DeletePocketHandler(private val support: PocketSupport, private val alerts: AlertWatcher) : CommandHandler {
    override val type = "DeletePocket"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val db = context.db
        val payload = support.payload(context, PocketIdPayload::class.java)
        val pocket = support.lock(db, payload.id)
        val linked = db.sql("select exists (select 1 from app.goal_pocket where pocket_id = ?)").param(pocket.id).query(Boolean::class.java).single()
        if (linked) throw CommandRejected(Pockets.RULE, "goal")
        if (payload.onlyEmpty) Pockets.checkDelete(pocket.amountMinor).orRejectWithReason()
        db.sql("delete from app.pocket where id = ?").param(pocket.id).update()
        // What an older app deletes with money can be used again.
        alerts.balanceChanged(db, context.userId, pocket.account.id)
        return mapOf("deleted" to pocket.id)
    }
}

/** FR-ACC-028: puts money in a pocket or takes it out; the balance of the account does not change, but what can be used of it does (BR-ACC-006). */
@Component
class MovePocketMoneyHandler(private val support: PocketSupport, private val alerts: AlertWatcher) : CommandHandler {
    override val type = "MovePocketMoney"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = support.payload(context, PocketMovePayload::class.java)
        val db = context.db
        val pocket = support.lock(db, payload.pocketId)
        val after = if (payload.deltaMinor < 0) {
            Pockets.take(-payload.deltaMinor, pocket.amountMinor)
        } else {
            Pockets.put(payload.deltaMinor, pocket.amountMinor, Pockets.availableMinor(pocket.account.balanceMinor, pocket.account.pocketedMinor))
        }.orRejectWithReason()
        db.sql("update app.pocket set amount_minor = ? where id = ?").params(after, pocket.id).update()
        db.sql("insert into app.pocket_move (id, user_id, pocket_id, delta_minor, amount_after_minor, recorded_at) values (?, ?, ?, ?, ?, ?)")
            .params(payload.id, context.userId, pocket.id, payload.deltaMinor, after, context.request.recordedAt.atOffset(ZoneOffset.UTC)).update()
        alerts.balanceChanged(db, context.userId, pocket.account.id)
        return support.version(db, pocket.id) + mapOf("amountMinor" to after)
    }
}
