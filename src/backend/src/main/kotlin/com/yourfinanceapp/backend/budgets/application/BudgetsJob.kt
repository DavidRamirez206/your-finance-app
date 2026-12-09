package com.yourfinanceapp.backend.budgets.application

import com.yourfinanceapp.backend.common.db.SystemDatabase
import com.yourfinanceapp.backend.common.db.UserTransaction
import com.yourfinanceapp.backend.common.jobs.isolated
import java.time.Clock
import java.time.Instant
import java.util.UUID
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

/**
 * FR-BUD-006, BR-BUD-006: the projection of a budget also changes as the days of its period pass, with no
 * new expense (AC-BUD-006-02). Every hour the budgets of the users who have the tendency alert on are
 * evaluated again; each alert still notifies once per crossing (BR-BUD-008), so calling it twice sends
 * nothing more.
 */
@Component
class BudgetsJob(
    private val system: SystemDatabase,
    private val users: UserTransaction,
    private val watcher: BudgetWatcher,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** The number of users whose budgets were evaluated. */
    fun run(now: Instant = clock.instant()): Int {
        val userIds = system.run { db -> db.sql("select distinct user_id from app.budget where tendency_alert order by 1").query(UUID::class.java).list() }
        val done = userIds.sumOf { userId -> isolated(log, "budgets job", userId, 0) { users.run(userId) { db -> watcher.evaluate(db, userId, now, notify = true) }; 1 } }
        log.info("budgets job users={}", done)
        return done
    }
}
