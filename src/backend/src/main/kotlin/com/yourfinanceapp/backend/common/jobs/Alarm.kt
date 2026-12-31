package com.yourfinanceapp.backend.common.jobs

import com.yourfinanceapp.backend.common.web.ErrorHandling
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ScheduledFuture
import org.slf4j.LoggerFactory
import org.springframework.scheduling.TaskScheduler

/**
 * ADR-0043: a job with one timer, set for the moment it has something to do. Between that moment and the one before it
 * nothing runs and nothing is asked to the database. The timer is set again after each run and, with [changed], when
 * what decides the moment changes.
 */
class Alarm(
    private val job: String,
    private val scheduler: TaskScheduler,
    private val clock: Clock,
    /** The first moment after the given one at which there is something to do; null when there is none. */
    private val next: (Instant) -> Instant?,
    /** Does what is due; false when it has to be done again soon. */
    private val run: () -> Boolean,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private var timer: ScheduledFuture<*>? = null
    private var at: Instant? = null
    private var failures = 0

    @Synchronized
    fun set(moment: Instant?) {
        timer?.cancel(false)
        at = moment
        timer = moment?.let { scheduler.schedule(::ring, it) }
    }

    /** What decides the next moment changed: the timer is brought forward when it now comes before. It never delays who changed it. */
    fun changed() {
        scheduler.schedule({ guarded { bringForward() } }, clock.instant())
    }

    @Synchronized
    private fun bringForward() {
        val moment = next(clock.instant()) ?: return
        if (at?.let { moment.isBefore(it) } != false) set(moment)
    }

    private fun ring() {
        val done = guarded(run) == true
        plan(done)
    }

    /** The next moment or, after a failure, a new attempt that waits longer each time: a database that is down is not asked over and over. */
    @Synchronized
    private fun plan(done: Boolean) {
        failures = if (done) 0 else failures + 1
        val now = clock.instant()
        val coming = try {
            next(now)
        } catch (e: Throwable) {
            report(e)
            failures = maxOf(1, failures)
            null
        }
        val again = if (failures == 0) null else now.plus(waitAfter(failures))
        set(listOfNotNull(coming, again).minOrNull())
    }

    /** Whatever fails: a timer that is not set again would stay silent until the next start. */
    private fun <T> guarded(block: () -> T): T? = try {
        block()
    } catch (e: Throwable) {
        report(e)
        null
    }

    private fun report(e: Throwable) = log.error("scheduled job failed job={} error={} at={}", job, ErrorHandling.rootClass(e), ErrorHandling.frames(e))

    companion object {
        private val FIRST_WAIT: Duration = Duration.ofMinutes(1)
        private val LONGEST_WAIT: Duration = Duration.ofMinutes(15)

        /** 1, 2, 4 and 8 minutes, and 15 from then on. */
        fun waitAfter(failures: Int): Duration = minOf(LONGEST_WAIT, FIRST_WAIT.multipliedBy(1L shl (failures - 1).coerceIn(0, 10)))
    }
}
