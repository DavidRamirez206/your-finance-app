package com.yourfinanceapp.backend.counterparties.application

import com.yourfinanceapp.backend.common.commands.CommandContext
import com.yourfinanceapp.backend.common.commands.CommandHandler
import com.yourfinanceapp.backend.common.commands.CommandRejected
import com.yourfinanceapp.backend.common.commands.orReject
import com.yourfinanceapp.backend.transactions.application.TransactionLedger
import com.yourfinanceapp.rules.counterparty.Counterparties
import com.yourfinanceapp.rules.counterparty.CounterpartyKind
import com.yourfinanceapp.rules.counterparty.CounterpartyReferences
import java.util.UUID
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component

/** The names of a counterparty (FR-CPT-001, FR-CPT-003). The link to a user is made online (FR-CPT-005). */
/** [kind] is person, company or bank (DEC-172, DEC-260); only a person has a last name. Without it, a new one is a person and an edited one stays what it is. */
data class CounterpartyPayload(val id: UUID, val firstName: String? = null, val lastName: String? = null, val kind: String? = null, val saved: Boolean = true)

private fun kindOf(code: String?): CounterpartyKind? = code?.let { CounterpartyKind.ofOrNull(it) ?: throw CommandRejected("BR-CPT-001", "kind") }

data class CounterpartyIdPayload(val id: UUID)

private fun version(db: JdbcClient, id: UUID): Map<String, Any?> =
    mapOf("version" to db.sql("select version from app.counterparty where id = ?").param(id).query(Long::class.java).single())

private fun lock(db: JdbcClient, id: UUID) {
    db.sql("select id from app.counterparty where id = ? for update").param(id).query(UUID::class.java).list().firstOrNull()
        ?: throw CommandRejected("BR-XCT-008", "not_found")
}

/** FR-CPT-001: first and last name (BR-CPT-001); homonyms are allowed. */
@Component
class CreateCounterpartyHandler(private val ledger: TransactionLedger) : CommandHandler {
    override val type = "CreateCounterparty"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = ledger.payload(context, CounterpartyPayload::class.java)
        val kind = kindOf(payload.kind) ?: CounterpartyKind.PERSON
        val names = Counterparties.check(kind, payload.firstName, payload.lastName).orReject()
        context.db.sql("insert into app.counterparty (id, user_id, first_name, last_name, kind, saved) values (?, ?, ?, ?, ?, ?)")
            .params(payload.id, context.userId, names.firstName, names.lastName, kind.code, payload.saved).update()
        return version(context.db, payload.id)
    }
}

/** FR-CPT-003: new names; every record naming the counterparty shows them, since it is referenced by id. */
@Component
class UpdateCounterpartyHandler(private val ledger: TransactionLedger) : CommandHandler {
    override val type = "UpdateCounterparty"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = ledger.payload(context, CounterpartyPayload::class.java)
        lock(context.db, payload.id)
        val (current, linked) = context.db.sql("select kind, linked_user_id is not null from app.counterparty where id = ?").param(payload.id)
            .query { rs, _ -> CounterpartyKind.ofOrNull(rs.getString(1))!! to rs.getBoolean(2) }.single()
        val kind = kindOf(payload.kind) ?: current
        Counterparties.checkKind(current, kind, linked).orReject()
        val names = Counterparties.check(kind, payload.firstName, payload.lastName).orReject()
        context.db.sql("update app.counterparty set first_name = ?, last_name = ?, kind = ? where id = ?")
            .params(names.firstName, names.lastName, kind.code, payload.id).update()
        return version(context.db, payload.id)
    }
}

/** FR-CPT-003, AC-CPT-003-02: removing the link needs no lookup, so it also works offline. */
@Component
class UnlinkCounterpartyHandler(private val ledger: TransactionLedger) : CommandHandler {
    override val type = "UnlinkCounterparty"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val id = ledger.payload(context, CounterpartyIdPayload::class.java).id
        lock(context.db, id)
        context.db.sql("update app.counterparty set linked_user_id = null where id = ?").param(id).update()
        return version(context.db, id)
    }
}

/** FR-CPT-004: only a counterparty nothing references (BR-CPT-004); the rejection names what does. */
@Component
class DeleteCounterpartyHandler(private val ledger: TransactionLedger) : CommandHandler {
    override val type = "DeleteCounterparty"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val id = ledger.payload(context, CounterpartyIdPayload::class.java).id
        val db = context.db
        lock(db, id)
        val references = CounterpartyReferences(
            // DEC-093: deleted transactions do not count; deleting the counterparty leaves them without one (on delete set null).
            transactions = db.sql("select count(*) from app.transaction where counterparty_id = ? and not deleted").param(id).query(Long::class.java).single(),
            plannedPayments = db.sql("select name from app.planned_payment where counterparty_id = ? order by name").param(id).query(String::class.java).list(),
            debts = db.sql("select count(*) from app.debt where counterparty_id = ?").param(id).query(Long::class.java).single(),
        )
        if (!references.none) {
            val details = linkedMapOf<String, Any?>()
            if (references.transactions > 0) details["transactions"] = references.transactions
            if (references.plannedPayments.isNotEmpty()) details["plannedPayments"] = references.plannedPayments
            if (references.debts > 0) details["debts"] = references.debts
            throw CommandRejected("BR-CPT-004", details = details)
        }
        db.sql("delete from app.counterparty where id = ?").param(id).update()
        return emptyMap()
    }
}
