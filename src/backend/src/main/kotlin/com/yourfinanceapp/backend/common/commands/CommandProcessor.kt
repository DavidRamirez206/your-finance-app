package com.yourfinanceapp.backend.common.commands

import com.yourfinanceapp.backend.common.db.UserTransaction
import java.time.Clock
import java.time.Duration
import java.util.UUID
import org.postgresql.util.PSQLException
import org.slf4j.LoggerFactory
import org.springframework.dao.DataAccessException
import org.springframework.stereotype.Service
import org.springframework.transaction.TransactionException

class UnknownCommandType(val type: String) : RuntimeException("unknown command type")

/**
 * Processes one command in one database transaction (ADR-0002): idempotent by command id, re-validated
 * against the server's data (BR-XCT-008), answered `accepted` or `rejected` with the rule id.
 */
@Service
class CommandProcessor(
    handlers: List<CommandHandler>,
    private val observers: List<CommandObserver>,
    private val userTransaction: UserTransaction,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val handlers = handlers.associateBy { it.type }

    /**
     * [jointAccountId] is set by the endpoint of a joint account (ADR-0027): its lock is taken with the
     * user's, and the handlers may write the account.
     */
    fun process(userId: UUID, request: CommandRequest, jointAccountId: UUID? = null): CommandResponse =
        CurrentCommand.during(request.commandId) { apply(userId, request, jointAccountId) }

    private fun apply(userId: UUID, request: CommandRequest, jointAccountId: UUID?): CommandResponse {
        val handler = handlers[request.type] ?: throw UnknownCommandType(request.type)
        val receivedAt = clock.instant()
        val rejection = try {
            return userTransaction.run(userId, handler.sharedThings(request) + listOfNotNull(jointAccountId)) { db ->
                val previous = db.sql("select outcome, reason from app.command_log where command_id = ?")
                    .param(request.commandId)
                    .query { rs, _ -> rs.getString("outcome") to rs.getString("reason") }
                    .list().firstOrNull()
                if (previous != null) return@run replay(previous.first, previous.second)

                // BR-XCT-007: a recorded time later than the receipt time is not plausible.
                if (request.recordedAt.isAfter(receivedAt.plus(CLOCK_TOLERANCE))) {
                    throw CommandRejected("BR-XCT-007", "recorded_in_future")
                }
                val context = CommandContext(db, userId, request, receivedAt, jointAccountId)
                val result = handler.handle(context)
                observers.filter { request.type in it.types }.forEach { it.after(context) }
                logCommand(db, userId, request, CommandResponse.ACCEPTED, null)
                CommandResponse(CommandResponse.ACCEPTED, result = result)
            }
        } catch (e: CommandRejected) {
            e
        } catch (e: DataAccessException) {
            // Only a broken constraint is the command's fault; anything else (the database unreachable, a
            // deadlock, a timeout) goes up as a technical failure, so the device tries again later instead
            // of stopping its queue on a rejection.
            fromConstraint(e) ?: throw e
        } catch (e: TransactionException) {
            fromConstraint(e) ?: throw e
        }
        log.info("command rejected type={} rule={}", request.type, rejection.ruleId)
        rememberRejection(userId, request, rejection)
        return rejected(rejection.ruleId, rejection.messageKey, rejection.details)
    }

    private fun replay(outcome: String, reason: String?): CommandResponse =
        if (outcome == CommandResponse.ACCEPTED) {
            CommandResponse(CommandResponse.ACCEPTED, replayed = true)
        } else {
            val (ruleId, messageKey) = (reason ?: FALLBACK_RULE).split('|').let { it[0] to it.getOrNull(1) }
            CommandResponse(CommandResponse.REJECTED, replayed = true, ruleId = ruleId, messageKey = messageKey)
        }

    private fun rejected(ruleId: String, messageKey: String, details: Map<String, Any?>) =
        CommandResponse(CommandResponse.REJECTED, ruleId = ruleId, messageKey = messageKey, details = details.ifEmpty { null })

    /** The data changes were rolled back; the rejection is kept so a retry gets the same answer. */
    private fun rememberRejection(userId: UUID, request: CommandRequest, rejection: CommandRejected) {
        try {
            userTransaction.run(userId) { db ->
                logCommand(db, userId, request, CommandResponse.REJECTED, "${rejection.ruleId}|${rejection.messageKey}")
            }
        } catch (e: DataAccessException) {
            log.warn("could not store the rejection of a command type={}", request.type)
        }
    }

    private fun logCommand(db: org.springframework.jdbc.core.simple.JdbcClient, userId: UUID, request: CommandRequest, outcome: String, reason: String?) {
        db.sql(
            """
            insert into app.command_log (command_id, user_id, device_id, type, received_at, outcome, reason)
            values (?, ?, ?, ?, now(), ?, ?)
            """,
        ).params(request.commandId, userId, request.deviceId, commandTypeCode(request.type), outcome, reason).update()
    }

    /**
     * A database constraint stopped the change (SQLState class 23): name the rule it protects, never the SQL
     * error. Null when the failure is not a constraint. The SQL message is never logged: it quotes the row.
     */
    private fun fromConstraint(e: Exception): CommandRejected? {
        val sql = generateSequence<Throwable>(e) { it.cause }.filterIsInstance<PSQLException>().firstOrNull() ?: return null
        if (sql.sqlState?.startsWith(INTEGRITY_CLASS) != true) return null
        val constraint = sql.serverErrorMessage?.constraint
        val known = CONSTRAINT_RULES[constraint]
        if (known == null) log.warn("command stopped by the database sqlState={} constraint={}", sql.sqlState, constraint)
        return known?.let { CommandRejected(it.first, it.second) } ?: CommandRejected(FALLBACK_RULE)
    }

    companion object {
        /** ADR-0004: tolerance between the corrected device clock and the server clock. */
        val CLOCK_TOLERANCE: Duration = Duration.ofMinutes(2)
        const val FALLBACK_RULE = "BR-XCT-008"
        private const val INTEGRITY_CLASS = "23"

        private val CONSTRAINT_RULES = mapOf(
            "account_name_unique" to ("BR-ACC-001" to "duplicate"),
            "account_balance_bounds" to ("BR-ACC-004" to null),
            "pocket_name_unique" to ("BR-ACC-032" to "duplicate"),
            "account_currency_fk" to ("FR-CUR-002" to null),
            "category_default_unnamed" to ("BR-CAT-007" to null),
            "category_default_fixed" to ("BR-CAT-007" to null),
            "planned_payment_currency_fk" to ("FR-CUR-002" to null),
        )

        /** `CreateAccount` → `create_account`, the form stored in the command log. */
        fun commandTypeCode(type: String): String =
            type.replace(Regex("(?<=[a-z0-9])(?=[A-Z])"), "_").lowercase()
    }
}
