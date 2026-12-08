package com.yourfinanceapp.backend.counterparties.application

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.counterparty.Counterparties
import java.util.UUID
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component

/** Outcome of linking a counterparty to a user. */
sealed interface LinkOutcome {
    data class Linked(val username: String, val version: Long) : LinkOutcome

    /** A rule id and the reason of its message, never anything about other users. */
    data class Refused(val ruleId: String, val reason: String) : LinkOutcome
}

/**
 * FR-CPT-005: links a counterparty to the user with exactly that username (BR-CPT-003, BR-AUT-008). An
 * unknown username, the user's own and a text that cannot be a username get the same answer; lookups are
 * limited to [LIMIT] per hour per user (NFR-PRIV-002).
 */
@Component
class CounterpartyLinks {
    fun link(db: JdbcClient, userId: UUID, counterpartyId: UUID, username: String?): LinkOutcome {
        db.sql("select id from app.counterparty where id = ? for update").param(counterpartyId).query(UUID::class.java).list().firstOrNull()
            ?: return LinkOutcome.Refused("BR-XCT-008", "not_found")
        val wanted = when (val checked = Counterparties.checkUsername(username)) {
            is RuleResult.Rejected -> return LinkOutcome.Refused("BR-CPT-003", "no_match")
            is RuleResult.Ok -> checked.value ?: return LinkOutcome.Refused("BR-CPT-003", "no_match")
        }
        db.sql("delete from app.username_lookup where user_id = ? and looked_at < now() - interval '1 day'").param(userId).update()
        val recent = db.sql("select count(*) from app.username_lookup where user_id = ? and looked_at > now() - interval '1 hour'")
            .param(userId).query(Long::class.java).single()
        if (recent >= LIMIT) return LinkOutcome.Refused("BR-CPT-003", "too_many_attempts")
        db.sql("insert into app.username_lookup (user_id) values (?)").param(userId).update()

        val linked = db.sql("select app.user_id_for_username(?)").param(wanted).query(UUID::class.java).list().firstOrNull()
            ?: return LinkOutcome.Refused("BR-CPT-003", "no_match")
        db.sql("update app.counterparty set linked_user_id = ? where id = ?").params(linked, counterpartyId).update()
        val version = db.sql("select version from app.counterparty where id = ?").param(counterpartyId).query(Long::class.java).single()
        return LinkOutcome.Linked(wanted, version)
    }

    companion object {
        const val LIMIT = 30L
    }
}
