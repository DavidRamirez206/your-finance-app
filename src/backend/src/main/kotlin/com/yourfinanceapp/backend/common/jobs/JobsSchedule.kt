package com.yourfinanceapp.backend.common.jobs

import com.yourfinanceapp.backend.budgets.application.BudgetsJob
import com.yourfinanceapp.backend.common.db.SystemDatabase
import com.yourfinanceapp.backend.common.web.ErrorHandling
import com.yourfinanceapp.backend.goals.application.ChallengesJob
import com.yourfinanceapp.backend.notifications.application.ReminderTimesChanged
import com.yourfinanceapp.backend.notifications.application.RemindersJob
import com.yourfinanceapp.backend.planned.application.PlannedPaymentsJob
import java.sql.Timestamp
import java.time.Clock
import java.time.DateTimeException
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.event.EventListener
import org.springframework.scheduling.TaskScheduler
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener

/** ADR-0043: scheduling inside the backend, for the jobs that no one outside has to call. */
@Configuration
@EnableScheduling
@ConditionalOnProperty("yfa.jobs.schedule.enabled", havingValue = "true", matchIfMissing = true)
class JobsScheduling {
    /** Three threads, for every job of the backend: a slow one never delays the reminders. */
    @Bean(destroyMethod = "shutdown")
    fun taskScheduler(): ThreadPoolTaskScheduler = ThreadPoolTaskScheduler().apply {
        poolSize = 3
        isRemoveOnCancelPolicy = true
        setThreadNamePrefix("jobs-")
    }
}

/**
 * ADR-0043: the backend runs its own jobs, since its instance is always awake. It never looks at intervals whether there
 * is something to do: each job has one timer, set for the next moment at which there is ([Alarm]). A job that fails is
 * logged and tried again, and never stops the others.
 */
@Component
@ConditionalOnProperty("yfa.jobs.schedule.enabled", havingValue = "true", matchIfMissing = true)
class JobsSchedule(
    private val reminders: RemindersJob,
    private val budgets: BudgetsJob,
    private val challenges: ChallengesJob,
    private val planned: PlannedPaymentsJob,
    private val system: SystemDatabase,
    private val clock: Clock,
    @Qualifier("taskScheduler") scheduler: TaskScheduler,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** The notifications of BR-NOT-006, at the times the users chose. */
    private val reminding = Alarm("reminders", scheduler, clock, reminders::next, ::remind)

    /** What changes only because a day begins somewhere: the pace of a budget, a challenge that ended, the next occurrences. */
    private val newDay = Alarm("new day", scheduler, clock, ::nextDayStart, ::startDay)

    /** When the notifications of someone began to fail, while they are tried again. */
    private var failingSince: Instant? = null

    /** On starting, what came due while no instance was running; the work of the day waits until the start is over. */
    @EventListener(ApplicationReadyEvent::class)
    fun start() {
        reminding.set(clock.instant())
        newDay.set(clock.instant().plus(AFTER_START))
    }

    /** Someone chose another time, or lives in another time zone: the next moment may come before the one that was set. */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    fun on(@Suppress("UNUSED_PARAMETER") event: ReminderTimesChanged) {
        reminding.changed()
        newDay.changed()
    }

    /**
     * The notifications whose time came since the last run (BR-NOT-005). Until when they were sent is kept in the
     * database, so a restart goes on from there and misses nothing. The first run ever has nothing behind it: what was
     * due before is not sent all at once.
     */
    private fun remind(): Boolean {
        val now = clock.instant()
        val since = doneUntil(REMINDERS) ?: return true.also { done(REMINDERS, now) }
        if (!since.isBefore(now)) return true
        val sent = reminders.run(now, since)
        // Someone's failed: the same stretch is run again, which sends nothing twice, but not for ever.
        val first = failingSince ?: now
        val settled = sent.failed == 0 || Duration.between(first, now) >= GIVE_UP
        failingSince = if (settled) null else first
        if (settled) done(REMINDERS, now)
        return settled
    }

    /** FR-BUD-006, FR-GOL-011 and ADR-0024; doing any of them again changes nothing more. */
    private fun startDay(): Boolean =
        listOf(guarded("budgets") { budgets.run() }, guarded("challenges") { challenges.run() }, guarded("occurrences") { planned.run() }).all { it }

    /** The next midnight of the time zones of the users, or of UTC, by which the challenges end. */
    private fun nextDayStart(after: Instant): Instant? {
        val zones = system.run { db -> db.sql("select distinct time_zone from app.app_user").query(String::class.java).list() }.mapNotNull { id ->
            try { ZoneId.of(id) } catch (e: DateTimeException) { null }
        }
        return (zones + ZoneOffset.UTC).minOf { zone -> after.atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant() }
    }

    private fun doneUntil(job: String): Instant? = system.run { db ->
        db.sql("select done_until from app.job_run where job = ?").param(job).query(Timestamp::class.java).list().firstOrNull()?.toInstant()
    }

    private fun done(job: String, until: Instant) {
        system.run { db ->
            db.sql(
                "insert into app.job_run (job, done_until) values (?, ?) on conflict (job) do update set done_until = greatest(app.job_run.done_until, excluded.done_until)",
            ).params(job, Timestamp.from(until)).update()
        }
    }

    private fun guarded(job: String, block: () -> Unit): Boolean = try {
        block()
        true
    } catch (e: RuntimeException) {
        log.error("scheduled job failed job={} error={} at={}", job, ErrorHandling.rootClass(e), ErrorHandling.frames(e))
        false
    }

    private companion object {
        const val REMINDERS = "reminders"

        val AFTER_START: Duration = Duration.ofMinutes(3)

        /** How long the notifications of someone are tried again. */
        val GIVE_UP: Duration = Duration.ofMinutes(5)
    }
}
