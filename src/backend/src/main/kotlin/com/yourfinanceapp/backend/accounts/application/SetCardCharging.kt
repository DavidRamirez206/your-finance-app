package com.yourfinanceapp.backend.accounts.application

import com.yourfinanceapp.backend.common.commands.CommandContext
import com.yourfinanceapp.backend.common.commands.CommandHandler
import com.yourfinanceapp.backend.common.commands.CommandRejected
import com.yourfinanceapp.backend.common.commands.orRejectWithReason
import com.yourfinanceapp.backend.installments.application.InstallmentPlans
import com.yourfinanceapp.rules.account.CardCharging
import com.yourfinanceapp.rules.interest.PlanMethod
import com.yourfinanceapp.rules.ledger.AccountType
import java.util.UUID
import org.springframework.stereotype.Component

/** The whole of what the card [id] remembers; [pendingToo]: what is pending is charged again too. */
data class CardChargingPayload(
    val id: UUID,
    val method: String? = null,
    val firstInterestFree: Boolean = false,
    val advanceInstallments: Int? = null,
    val abroadInstallments: Int? = null,
    val purchaseInstallments: Int? = null,
    val interestInOne: Boolean = false,
    val pendingToo: Boolean = false,
)

/** FR-ACC-033, BR-ACC-037: how a credit card charges what is paid in installments. No balance and no transaction changes. */
@Component
class SetCardChargingHandler(private val support: AccountSupport, private val plans: InstallmentPlans) : CommandHandler {
    override val type = "SetCardCharging"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = support.payload(context, CardChargingPayload::class.java)
        val db = context.db
        val (owned, type) = db.sql("select user_id = app.current_user_id(), type from app.account where id = ? for update").param(payload.id)
            .query { rs, _ -> rs.getBoolean(1) to AccountType.fromCode(rs.getString(2)) }.list().firstOrNull() ?: throw CommandRejected("BR-XCT-008", "not_found")
        if (!owned) throw CommandRejected("BR-SHR-001", "not_owner")
        EnabledAccounts.require(db, listOf(payload.id))
        val method = payload.method?.let { PlanMethod.fromCode(it) ?: throw CommandRejected(CardCharging.RULE, "method") }
        val charging = CardCharging(method, payload.firstInterestFree, payload.advanceInstallments, payload.abroadInstallments, payload.purchaseInstallments, payload.interestInOne)
            .check(type).orRejectWithReason()
        support.setCharging(db, payload.id, charging)
        val changed = if (payload.pendingToo) plans.chargeAgain(db, context.userId, payload.id, charging) else 0
        return support.version(db, payload.id) + ("plans" to changed)
    }
}
