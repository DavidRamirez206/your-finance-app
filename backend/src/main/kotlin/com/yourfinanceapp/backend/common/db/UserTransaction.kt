package com.yourfinanceapp.backend.common.db

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import java.util.UUID

/**
 * The only way to reach user data (ADR-0022): one database transaction as `yfa_backend` whose first
 * statement sets `app.user_id`, so row level security limits every query to that user.
 */
@Component
class UserTransaction(private val jdbc: JdbcClient, transactionManager: PlatformTransactionManager) {
    private val template = TransactionTemplate(transactionManager)

    /**
     * Runs [block] as [userId]. One transaction at a time per user: versions of a user's rows are committed
     * in order, so the change feed never skips a row that commits late. A transaction that writes rows of
     * shopping lists or groups names them in [shared] and is also serialized with every other writer of
     * each of them. The order is fixed, so two transactions cannot wait for each other: the user first,
     * then the lists and groups by id.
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
     * Runs [block] as [userId] after waiting for every writer of the lists and groups the user takes part
     * in, as the change feed needs: what it reads is everything committed up to the versions it returns.
     */
    fun <T> runAfterSharedWriters(userId: UUID, block: (JdbcClient) -> T): T {
        val result = template.execute {
            jdbc.sql("select set_config('app.user_id', ?, true)").param(userId.toString()).query(String::class.java).single()
            lock(jdbc, userId)
            jdbc.sql("select id from app.shopping_list union select id from app.grp").query(UUID::class.java).list()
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
