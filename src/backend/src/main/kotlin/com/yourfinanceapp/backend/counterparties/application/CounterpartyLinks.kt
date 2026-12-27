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
 * FR-CPT-005: links a counterparty to a friend of the user (BR-CPT-003, DEC-108). Anyone who is not a
 * current friend, the user included, gets the same answer.
 */
@Component
class CounterpartyLinks {
    fun link(db: JdbcClient, userId: UUID, counterpartyId: UUID, friendId: UUID?): LinkOutcome {
        val kind = db.sql("select kind from app.counterparty where id = ? for update").param(counterpartyId).query(String::class.java).list().firstOrNull()
            ?: return LinkOutcome.Refused("BR-XCT-008", "not_found")
        // DEC-260: a friend is a person, never a company.
        if (kind != "person") return LinkOutcome.Refused("BR-CPT-003", "not_person")
        val isFriend = friendId != null && friendId != userId &&
            db.sql("select app.is_friend(?)").param(friendId).query(Boolean::class.java).single()
        (Counterparties.checkLinkTarget(isFriend) as? RuleResult.Rejected)?.let { return LinkOutcome.Refused(it.violation.ruleId, it.violation.detail) }
        db.sql("update app.counterparty set linked_user_id = ? where id = ?").params(friendId, counterpartyId).update()
        val username = db.sql("select app.username_of(?)").param(friendId).query(String::class.java).single()
        val version = db.sql("select version from app.counterparty where id = ?").param(counterpartyId).query(Long::class.java).single()
        return LinkOutcome.Linked(username, version)
    }
}
