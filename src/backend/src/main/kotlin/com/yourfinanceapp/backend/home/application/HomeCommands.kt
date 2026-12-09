package com.yourfinanceapp.backend.home.application

import com.yourfinanceapp.backend.common.commands.CommandContext
import com.yourfinanceapp.backend.common.commands.CommandHandler
import com.yourfinanceapp.backend.common.commands.CommandRejected
import com.yourfinanceapp.backend.common.commands.orReject
import com.yourfinanceapp.backend.transactions.application.TransactionLedger
import com.yourfinanceapp.rules.home.CardKind
import com.yourfinanceapp.rules.home.HomeAccounts
import com.yourfinanceapp.rules.home.HomeLayout
import com.yourfinanceapp.rules.time.PeriodOption
import java.util.UUID
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component

data class HomeCardsPayload(val cards: List<String> = emptyList())

data class HomeAccountsPayload(val accountIds: List<UUID> = emptyList())

data class CardPeriodPayload(val card: String = "", val period: String = "")

/** The profile's version after a change of its layout, which every device downloads (BR-HOM-006). */
private fun profileVersion(db: JdbcClient, userId: UUID): Map<String, Any?> =
    mapOf("version" to db.sql("select version from app.app_user where id = ?").param(userId).query(Long::class.java).single())

/** `SetHomeCards`: the movable cards of the home, in order (FR-HOM-004 to FR-HOM-006, BR-HOM-004, BR-HOM-006). */
@Component
class SetHomeCardsHandler(private val ledger: TransactionLedger) : CommandHandler {
    override val type = "SetHomeCards"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val cards = HomeLayout.check(ledger.payload(context, HomeCardsPayload::class.java).cards).orReject()
        val db = context.db
        db.sql("delete from app.home_card where user_id = ?").param(context.userId).update()
        cards.forEachIndexed { index, kind ->
            db.sql("insert into app.home_card (user_id, kind, position) values (?, ?, ?)").params(context.userId, kind.code, index + 1).update()
        }
        // An empty home still changes the profile, so every device learns it.
        db.sql("update app.app_user set updated_at = now() where id = ?").param(context.userId).update()
        return profileVersion(db, context.userId)
    }
}

/** `SetHomeAccounts`: the 1 to 3 own accounts of the accounts card, in order (FR-HOM-008, BR-HOM-001). */
@Component
class SetHomeAccountsHandler(private val ledger: TransactionLedger) : CommandHandler {
    override val type = "SetHomeAccounts"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val db = context.db
        val own = db.sql("select id::text from app.account where user_id = ?").param(context.userId).query(String::class.java).list()
        val chosen = HomeAccounts.check(ledger.payload(context, HomeAccountsPayload::class.java).accountIds.map(UUID::toString), own).orReject()
        db.sql("delete from app.home_account where user_id = ?").param(context.userId).update()
        chosen.forEachIndexed { index, id ->
            db.sql("insert into app.home_account (user_id, account_id, position) values (?, ?::uuid, ?)").params(context.userId, id, index + 1).update()
        }
        return profileVersion(db, context.userId)
    }
}

/** `SetCardPeriod`: one period per card, on the home and in statistics (FR-HOM-012, FR-STA-023, DEC-153). */
@Component
class SetCardPeriodHandler(private val ledger: TransactionLedger) : CommandHandler {
    override val type = "SetCardPeriod"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = ledger.payload(context, CardPeriodPayload::class.java)
        val kind = CardKind.fromCode(payload.card) ?: throw CommandRejected("BR-HOM-004", "unknown_card")
        val option = PeriodOption.entries.firstOrNull { it.code == payload.period } ?: throw CommandRejected("BR-HOM-002", "unknown_period")
        val period = HomeLayout.checkPeriod(kind, option).orReject()
        val db = context.db
        db.sql(
            "insert into app.card_setting (user_id, kind, period) values (?, ?, ?::app.card_period) on conflict (user_id, kind) do update set period = excluded.period",
        ).params(context.userId, kind.code, period.code).update()
        return profileVersion(db, context.userId)
    }
}
