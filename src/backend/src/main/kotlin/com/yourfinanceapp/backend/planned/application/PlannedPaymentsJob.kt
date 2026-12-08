package com.yourfinanceapp.backend.planned.application

import com.yourfinanceapp.backend.common.jobs.isolated
import com.yourfinanceapp.backend.common.db.SystemDatabase
import com.yourfinanceapp.backend.common.db.UserTransaction
import java.time.Clock
import java.time.LocalDate
import java.util.UUID
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

/** ADR-0024: the daily completion of the occurrences of recurring planned payments, one user at a time. */
@Service
class PlannedPaymentsJob(
    private val system: SystemDatabase,
    private val users: UserTransaction,
    private val store: PlannedPaymentStore,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun run(today: LocalDate = LocalDate.now(clock)): Int {
        val userIds = system.run { db ->
            db.sql("select distinct user_id from app.planned_payment where frequency = 'recurring' and installment_plan_id is null order by 1")
                .query(UUID::class.java).list()
        }
        val created = userIds.sumOf { userId -> isolated(log, "planned payments job", userId, 0) { users.run(userId) { db -> store.extendAll(db, userId, today) } } }
        log.info("planned payments job users={} occurrencesCreated={}", userIds.size, created)
        return created
    }
}
