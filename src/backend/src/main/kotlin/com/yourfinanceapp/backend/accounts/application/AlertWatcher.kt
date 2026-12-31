package com.yourfinanceapp.backend.accounts.application

import com.yourfinanceapp.backend.common.commands.CurrentCommand
import com.yourfinanceapp.backend.notifications.application.Notifier
import com.yourfinanceapp.backend.notifications.application.Target
import com.yourfinanceapp.rules.ledger.AccountLimits
import com.yourfinanceapp.rules.ledger.AccountType
import com.yourfinanceapp.rules.notification.AlertKind
import com.yourfinanceapp.rules.notification.BalanceAlerts
import com.yourfinanceapp.rules.notification.NotificationKeys
import com.yourfinanceapp.rules.notification.NotificationTexts
import com.yourfinanceapp.rules.notification.NotificationType
import java.util.UUID
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component

/**
 * Minimum and maximum balance alerts (BR-ACC-006, BR-ACC-007): each fires once when its condition becomes
 * true and is armed again when it becomes false. The state lives in `alert_state`.
 */
@Component
class AlertWatcher(private val notifier: Notifier) {
    private data class Watched(
        val name: String,
        val currency: String,
        val limits: AccountLimits,
        val balanceMinor: Long,
        val thresholds: Map<AlertKind, Long?>,
    )

    /** After a transaction changes the balance of [accountId], or money goes in or out of its pockets: notifies the alerts that fire. */
    fun balanceChanged(db: JdbcClient, userId: UUID, accountId: UUID) = evaluate(db, userId, accountId, notify = true)

    /** After the alerts or the balance are set by editing the account: re-evaluated without notifying. */
    fun settingsChanged(db: JdbcClient, userId: UUID, accountId: UUID) = evaluate(db, userId, accountId, notify = false)

    private fun evaluate(db: JdbcClient, userId: UUID, accountId: UUID, notify: Boolean) {
        val states = db.sql("select kind, armed from app.alert_state where account_id = ?").param(accountId)
            .query { rs, _ -> AlertKind.fromCode(rs.getString(1)) to rs.getBoolean(2) }.list().toMap()
        if (states.isEmpty()) return
        val account = read(db, accountId) ?: return
        for ((kind, armed) in states) {
            // DEC-293: one turned on before its type stopped having it stays silent.
            if (!BalanceAlerts.offered(kind, account.limits.type)) continue
            val threshold = account.thresholds[kind] ?: continue
            val watched = BalanceAlerts.watchedMinor(kind, account.limits, account.balanceMinor)
            val outcome = BalanceAlerts.evaluate(kind, enabled = true, thresholdMinor = threshold, watchedMinor = watched, armed = armed)
            val nextArmed = if (notify) outcome.armed else !condition(kind, watched, threshold)
            if (nextArmed != armed) {
                db.sql("update app.alert_state set armed = ? where account_id = ? and kind = ?").params(nextArmed, accountId, kind.code).update()
            }
            if (notify && outcome.notify) tell(db, userId, accountId, account, kind, watched)
        }
    }

    private fun tell(db: JdbcClient, userId: UUID, accountId: UUID, account: Watched, kind: AlertKind, watched: Long) {
        val symbol = notifier.symbol(db, account.currency)
        val key = CurrentCommand.id?.let { NotificationKeys.balance(kind, accountId.toString(), it.toString()) }
        notifier.notify(db, userId, NotificationType.ACCOUNTS, Target("account", accountId), key) { reader ->
            val amount = reader.money(watched, symbol, account.currency)
            when (kind) {
                AlertKind.MINIMUM -> NotificationTexts.minimumBalance(reader, account.name, amount, credit = account.limits.type == AccountType.CREDIT_CARD, pocketed = account.limits.pocketedMinor > 0)
                AlertKind.MAXIMUM -> NotificationTexts.maximumBalance(reader, account.name, amount)
            }
        }
    }

    /**
     * FR-ACC-020: the alerts of a joint account member who is not its owner, from their own settings, in
     * their own transaction ([userId] is the current user).
     */
    fun memberBalanceChanged(db: JdbcClient, userId: UUID, accountId: UUID) = evaluateMember(db, userId, accountId, notify = true)

    /** FR-ACC-020: after a member sets their alerts: re-evaluated without notifying. */
    fun memberSettingsChanged(db: JdbcClient, userId: UUID, accountId: UUID) = evaluateMember(db, userId, accountId, notify = false)

    private fun evaluateMember(db: JdbcClient, userId: UUID, accountId: UUID, notify: Boolean) {
        val account = read(db, accountId) ?: return
        // An alert that is on has its threshold (constraints of account_member_setting).
        val settings = db.sql(
            """
            select min_alert_enabled, coalesce(min_alert_threshold_minor, 0) as min_threshold, min_alert_armed,
              max_alert_enabled, coalesce(max_alert_threshold_minor, 0) as max_threshold, max_alert_armed
            from app.account_member_setting where account_id = ? and user_id = ?
            """,
        ).params(accountId, userId).query { rs, _ ->
            mapOf(
                AlertKind.MINIMUM to Triple(rs.getBoolean("min_alert_enabled"), rs.getLong("min_threshold"), rs.getBoolean("min_alert_armed")),
                AlertKind.MAXIMUM to Triple(rs.getBoolean("max_alert_enabled"), rs.getLong("max_threshold"), rs.getBoolean("max_alert_armed")),
            )
        }.list().firstOrNull() ?: return
        for ((kind, setting) in settings) {
            val (enabled, threshold, armed) = setting
            if (!enabled) continue
            val watched = BalanceAlerts.watchedMinor(kind, account.limits, account.balanceMinor)
            val outcome = BalanceAlerts.evaluate(kind, enabled = true, thresholdMinor = threshold, watchedMinor = watched, armed = armed)
            val nextArmed = if (notify) outcome.armed else !condition(kind, watched, threshold)
            if (nextArmed != armed) {
                val column = if (kind == AlertKind.MINIMUM) "min_alert_armed" else "max_alert_armed"
                db.sql("update app.account_member_setting set $column = ? where account_id = ? and user_id = ?").params(nextArmed, accountId, userId).update()
            }
            if (notify && outcome.notify) tell(db, userId, accountId, account, kind, watched)
        }
    }

    private fun condition(kind: AlertKind, watched: Long, threshold: Long) = when (kind) {
        AlertKind.MINIMUM -> watched <= threshold
        AlertKind.MAXIMUM -> watched >= threshold
    }

    private fun read(db: JdbcClient, accountId: UUID): Watched? =
        db.sql(
            """
            select name, currency, type, credit_limit_minor, balance_minor, min_alert_enabled, min_alert_threshold_minor,
              max_alert_enabled, max_alert_threshold_minor, (select coalesce(sum(p.amount_minor), 0) from app.pocket p where p.account_id = a.id) as pocketed
            from app.account a where id = ?
            """,
        ).param(accountId).query { rs, _ ->
            fun long(column: String) = rs.getLong(column).takeUnless { rs.wasNull() }
            Watched(
                name = rs.getString("name"),
                currency = rs.getString("currency").trim(),
                limits = AccountLimits(AccountType.fromCode(rs.getString("type")), long("credit_limit_minor"), rs.getLong("pocketed")),
                balanceMinor = rs.getLong("balance_minor"),
                thresholds = mapOf(
                    AlertKind.MINIMUM to (if (rs.getBoolean("min_alert_enabled")) long("min_alert_threshold_minor") else null),
                    AlertKind.MAXIMUM to (if (rs.getBoolean("max_alert_enabled")) long("max_alert_threshold_minor") else null),
                ),
            )
        }.list().firstOrNull()
}
