package com.yourfinanceapp.backend.common.jobs

import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestDatabase
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.Delayed
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler
import org.springframework.test.annotation.DirtiesContext
import org.springframework.test.context.TestPropertySource

/** ADR-0043 in the application as it is deployed: nobody has to configure or call anything for the timers to be set. */
@TestPropertySource(properties = ["yfa.jobs.schedule.enabled=true"])
@DirtiesContext
class JobsSchedulingIT : IntegrationTest() {
    @Autowired private lateinit var scheduler: ThreadPoolTaskScheduler

    private fun waits(): List<Duration> = scheduler.scheduledThreadPoolExecutor.queue.map { Duration.ofMillis((it as Delayed).getDelay(TimeUnit.MILLISECONDS)) }.sorted()

    private fun until(what: String, condition: () -> Boolean) {
        val end = Instant.now().plusSeconds(20)
        while (!condition()) {
            check(Instant.now().isBefore(end)) { "$what did not happen; timers ${waits()}" }
            Thread.sleep(20)
        }
    }

    @Test
    fun `ADR-0043 the backend sets its timers by itself, and a chosen time moves them`() {
        val user = registerUser()
        until("the first run") { TestDatabase.queryAsOwner("select count(*) from app.job_run where job = 'reminders'") == "1" }
        until("the work of the day") { waits().any { it <= Duration.ofMinutes(3) } }

        // In two minutes, in the time zone of the user.
        val soon = Instant.now().plusSeconds(120).atZone(ZoneId.of("America/Bogota")).format(DateTimeFormatter.ofPattern("HH:mm"))
        assertEquals("accepted", command(user, "UpdateNotificationPreferences", mapOf("reminderTimes" to mapOf("usage_reminder" to soon))).outcome)
        // Two timers and nothing else, both within three minutes: nothing repeats at intervals.
        until("the timer of the new time") { waits().let { it.size == 2 && it.first() > Duration.ZERO && it.last() <= Duration.ofMinutes(3) } }
    }
}
