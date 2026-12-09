package com.yourfinanceapp.backend.common.db

import java.util.UUID
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.support.TransactionTemplate

/**
 * The only way to reach user data (ADR-0022): one database transaction as `yfa_backend` whose first
 * statement sets `app.user_id`, so row level security limits every query to that user.
 */
@Component
class UserTransaction(private val jdbc: JdbcClient, transactionManager: PlatformTransactionManager) {
    private val template = TransactionTemplate(transactionManager)
    private val separate = TransactionTemplate(transactionManager).apply {
        propagationBehavior = TransactionDefinition.PROPAGATION_REQUIRES_NEW
    }

    /**
     * Runs [block] as [userId]. One transaction at a time per user: versions of a user's rows are committed
     * in order, so the change feed never skips a row that commits late. A transaction that writes rows of
     * shared things (ADR-0030) names them in [shared] and is also serialized with every other writer of each
     * of them. The order is fixed, so two transactions cannot wait for each other: the user first,
     * then the shared things by id.
     */
    fun <T> run(userId: UUID, shared: Collection<UUID> = emptyList(), block: (JdbcClient) -> T): T {
        val result = template.execute {
            jdbc.sql("select set_config('app.user_id', ?, true)").param(userId.toString()).query(String::class.java).single()
            lock(jdbc, userId)
            shared.distinct().sorted().forEach { lock(jdbc, it) }
            Holder(block(jdbc))
        }
        return result!!.value
    }

    /**
     * Runs [block] as [userId] while writing rows that [userId] and [other] both see (a friend request, a
     * friendship). Both users are locked in ascending order, which keeps the lock order of [run]: users
     * first, then shared things.
     */
    fun <T> runForPair(userId: UUID, other: UUID, block: (JdbcClient) -> T): T {
        val result = template.execute {
            jdbc.sql("select set_config('app.user_id', ?, true)").param(userId.toString()).query(String::class.java).single()
            listOf(userId, other).distinct().sorted().forEach { lock(jdbc, it) }
            Holder(block(jdbc))
        }
        return result!!.value
    }

    /**
     * Runs [block] as [userId] while writing rows that other users see without being members yet (an
     * invitation reaches its invitee): [userId] and [others] are locked in ascending order, then [shared]
     * by id, the order every other transaction keeps.
     */
    fun <T> runLocking(userId: UUID, others: Collection<UUID>, shared: Collection<UUID>, block: (JdbcClient) -> T): T {
        val result = template.execute {
            jdbc.sql("select set_config('app.user_id', ?, true)").param(userId.toString()).query(String::class.java).single()
            (others + userId).distinct().sorted().forEach { lock(jdbc, it) }
            shared.distinct().sorted().forEach { lock(jdbc, it) }
            Holder(block(jdbc))
        }
        return result!!.value
    }

    /**
     * Runs [block] as [userId] in a transaction of its own, even when called while another transaction is
     * bound, as observers of committed changes are (ADR-0029).
     */
    fun <T> runSeparately(userId: UUID, block: (JdbcClient) -> T): T {
        val result = separate.execute {
            jdbc.sql("select set_config('app.user_id', ?, true)").param(userId.toString()).query(String::class.java).single()
            lock(jdbc, userId)
            Holder(block(jdbc))
        }
        return result!!.value
    }

    /**
     * Runs [block] as [userId] after waiting for every writer of the shared things the user is a member of,
     * as the change feed needs: what it reads is everything committed up to the versions it returns.
     */
    fun <T> runAfterSharedWriters(userId: UUID, block: (JdbcClient) -> T): T {
        val result = template.execute {
            jdbc.sql("select set_config('app.user_id', ?, true)").param(userId.toString()).query(String::class.java).single()
            lock(jdbc, userId)
            // Every shared thing the user is a member of (ADR-0030), visible through row level security.
            jdbc.sql("select distinct thing_id from app.membership where user_id = app.current_user_id()").query(UUID::class.java).list()
                .sorted().forEach { lock(jdbc, it) }
            Holder(block(jdbc))
        }
        return result!!.value
    }

    private fun lock(db: JdbcClient, id: UUID) {
        db.sql("select pg_advisory_xact_lock(hashtextextended(?, 0))").param(id.toString()).query { _, _ -> 0 }.list()
    }

    /** The app user of a signed-in Firebase user, or null before registration is completed. */
    fun resolveUserId(firebaseUid: String): UUID? =
        template.execute {
            jdbc.sql("select app.user_id_for_firebase_uid(?)::text").param(firebaseUid)
                .query { rs, _ -> Holder(rs.getString(1)) }.single().value?.let(UUID::fromString)
        }

    private class Holder<T>(val value: T)
}
