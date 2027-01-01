package com.yourfinanceapp.backend.common.jobs

import com.yourfinanceapp.backend.budgets.application.BudgetsJob
import com.yourfinanceapp.backend.common.db.SystemDatabase
import com.yourfinanceapp.backend.goals.application.ChallengesJob
import com.yourfinanceapp.backend.notifications.application.ReminderTimesChanged
import com.yourfinanceapp.backend.notifications.application.RemindersJob
import com.yourfinanceapp.backend.planned.application.PlannedPaymentsJob
import com.yourfinanceapp.backend.common.security.FakeTokenVerifier
import com.yourfinanceapp.backend.support.CommandAnswer
import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestDatabase
import com.yourfinanceapp.backend.support.TestUser
import java.io.IOException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.Delayed
import java.util.concurrent.FutureTask
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.scheduling.TaskScheduler
import org.springframework.scheduling.Trigger
import org.springframework.test.context.event.ApplicationEvents
import org.springframework.test.context.event.RecordApplicationEvents
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post

/** ADR-0043: the backend sends its scheduled notifications by itself, with nobody calling it and without looking at intervals. */
@RecordApplicationEvents
class JobsScheduleIT : IntegrationTest() {
    @Autowired private lateinit var reminders: RemindersJob
    @Autowired private lateinit var budgets: BudgetsJob
    @Autowired private lateinit var challenges: ChallengesJob
    @Autowired private lateinit var planned: PlannedPaymentsJob
    @Autowired private lateinit var system: SystemDatabase
    @Autowired private lateinit var events: ApplicationEvents

    private var now: Instant = Instant.EPOCH
    private val clock = object : Clock() {
        override fun instant(): Instant = now
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = this
    }

    /** The timers of one instance of the backend: they go off when the test reaches their moment. */
    private inner class Timers : TaskScheduler {
        private inner class Timer(val at: Instant, task: Runnable) : FutureTask<Any?>(task, null), ScheduledFuture<Any?> {
            override fun getDelay(unit: TimeUnit): Long = unit.convert(Duration.between(now, at))
            override fun compareTo(other: Delayed): Int = getDelay(TimeUnit.NANOSECONDS).compareTo(other.getDelay(TimeUnit.NANOSECONDS))
        }

        private val set = mutableListOf<Timer>()

        /** The moments at which something of the backend ran. */
        val rang = mutableListOf<Instant>()

        fun reach(end: Instant) {
            while (true) {
                val timer = set.filter { !it.isDone && !it.at.isAfter(end) }.minByOrNull { it.at } ?: break
                now = maxOf(now, timer.at)
                rang += now
                timer.run()
            }
            now = end
        }

        override fun schedule(task: Runnable, startTime: Instant): ScheduledFuture<*> = Timer(startTime, task).also { set += it }
        override fun schedule(task: Runnable, trigger: Trigger): ScheduledFuture<*>? = error("no intervals")
        override fun scheduleAtFixedRate(task: Runnable, startTime: Instant, period: Duration): ScheduledFuture<*> = error("no intervals")
        override fun scheduleAtFixedRate(task: Runnable, period: Duration): ScheduledFuture<*> = error("no intervals")
        override fun scheduleWithFixedDelay(task: Runnable, startTime: Instant, delay: Duration): ScheduledFuture<*> = error("no intervals")
        override fun scheduleWithFixedDelay(task: Runnable, delay: Duration): ScheduledFuture<*> = error("no intervals")
    }

    /** One running instance: started at a moment, it lives while the test advances it. */
    private inner class Instance(startedAt: String) {
        val timers = Timers()
        val schedule = JobsSchedule(reminders, budgets, challenges, planned, system, clock, timers)

        init {
            now = Instant.parse(startedAt)
            schedule.start()
            reach(startedAt)
        }

        fun reach(moment: String) = timers.reach(Instant.parse(moment))
        fun rang(): List<String> = timers.rang.map { it.toString() }
    }

    private fun usage(user: TestUser): Int = asUser(user) { it.sql("select count(*) from app.notification where type = 'usage_reminder'").query(Int::class.java).single() }

    private fun doneUntil(): String = TestDatabase.queryAsOwner("select coalesce(max(done_until at time zone 'UTC')::text, 'never') from app.job_run where job = 'reminders'")

    private fun remindAt(user: TestUser, type: String, time: String) =
        assertEquals("accepted", command(user, "UpdateNotificationPreferences", mapOf("reminderTimes" to mapOf(type to time))).outcome)

    /** A planned payment of a cash account of its own. */
    private fun plan(user: TestUser, name: String, vararg more: Pair<String, Any?>) {
        val account = UUID.randomUUID()
        fun ok(answer: CommandAnswer) = assertEquals("accepted", answer.outcome, answer.body.toString())
        ok(command(user, "CreateAccount", mapOf("id" to account, "name" to "Cash", "description" to "Cash", "type" to "cash", "currency" to "COP", "color" to "#00796B", "initialBalanceMinor" to 0)))
        val category = asUser(user) { it.sql("select id from app.category where default_key = 'housing_rent'").query(UUID::class.java).single() }
        ok(
            command(
                user, "CreatePlannedPayment",
                mapOf("id" to UUID.randomUUID(), "type" to "expense", "name" to name, "categoryId" to category, "accountId" to account, "amountMinor" to 1000, "currency" to "COP", "paymentMethod" to "cash") + more,
                recordedAt = Instant.parse("2026-03-01T10:00:00Z"),
            ),
        )
    }

    /** Everyone lives in Bogotá and has the times of a new user, so a test knows every moment there is. */
    @BeforeTest
    fun everyoneAsNew() = TestDatabase.asOwner(
        """
        delete from app.job_run;
        update app.app_user set time_zone = 'America/Bogota' where time_zone <> 'America/Bogota';
        update app.notification_preference p set remind_at = t.default_remind_at from app.notification_type t where t.code = p.type and p.remind_at is distinct from t.default_remind_at;
        update app.planned_payment set remind_at = null where remind_at is not null;
        update app.debt set remind_at = null where remind_at is not null;
        """,
    )

    @AfterTest
    fun forget() = TestDatabase.asOwner("delete from app.job_run")

    @Test
    fun `ADR-0043 it wakes up only at the moments that someone chose and when a day begins`() {
        val user = registerUser()
        val instance = Instance("2026-03-10T02:00:00Z")
        // The very first run has nothing behind it: 20:00 in Bogotá is 01:00 UTC and has already passed.
        assertEquals(0 to "2026-03-10 02:00:00", usage(user) to doneUntil())
        instance.reach("2026-03-11T00:59:59Z")
        assertEquals(0, usage(user))
        instance.reach("2026-03-11T13:00:00Z")
        assertEquals(1, usage(user))
        assertEquals(
            listOf(
                "2026-03-10T02:00:00Z", // it starts
                "2026-03-10T02:03:00Z", // the work of the day
                "2026-03-10T05:00:00Z", // the day begins in Bogotá
                "2026-03-10T14:00:00Z", // 9:00: payments, debts and warranties
                "2026-03-11T00:00:00Z", // the day begins in UTC
                "2026-03-11T01:00:00Z", // 20:00: the app usage reminder
                "2026-03-11T05:00:00Z",
            ),
            instance.rang(),
        )
    }

    @Test
    fun `ADR-0043 a restart sends what came due while nothing was running, and two instances send it once`() {
        val user = registerUser()
        Instance("2026-03-11T02:00:00Z").reach("2026-03-12T00:58:00Z")
        assertEquals(0, usage(user))
        // Down from 19:58 to 20:07.
        val second = Instance("2026-03-12T01:07:00Z")
        assertEquals(1 to "2026-03-12 01:07:00", usage(user) to doneUntil())
        // During a deploy there are two: the other one finds it done, and at the next moment both wake up.
        val third = Instance("2026-03-12T01:07:00Z")
        second.reach("2026-03-13T01:00:00Z")
        third.reach("2026-03-13T01:00:00Z")
        assertEquals(2, usage(user))
        // Down for hours and through midnight: what the day before had to say about "today" is not said later.
        Instance("2026-03-14T13:00:00Z")
        assertEquals(2, usage(user))
        // But its last minutes are, when it starts right after them.
        remindAt(user, "usage_reminder", "23:58")
        Instance("2026-03-15T04:57:00Z")
        Instance("2026-03-15T05:03:00Z")
        assertEquals(3, usage(user))
    }

    @Test
    fun `DEC-311 a time chosen for within a while brings the timer forward`() {
        val user = registerUser()
        val instance = Instance("2026-03-10T23:30:00Z")
        instance.reach("2026-03-10T23:40:00Z")
        // At 18:40 the user asks to be reminded at 18:47, instead of at 20:00.
        remindAt(user, "usage_reminder", "18:47")
        assertEquals(1, events.stream(ReminderTimesChanged::class.java).count())
        instance.schedule.on(ReminderTimesChanged)
        instance.reach("2026-03-10T23:46:59Z")
        assertEquals(0, usage(user))
        instance.reach("2026-03-10T23:47:00Z")
        assertEquals(1, usage(user))
        // A time that comes later than what was set does not bring anything forward.
        remindAt(user, "usage_reminder", "21:00")
        instance.schedule.on(ReminderTimesChanged)
        instance.reach("2026-03-11T00:30:00Z")
        assertEquals(listOf("2026-03-10T23:47:00Z", "2026-03-11T00:00:00Z"), instance.rang().filter { it > "2026-03-10T23:40:00Z" }.distinct())
    }

    @Test
    fun `AC-PLN-006-07 it wakes up at the own time of a planned payment on the days it reminds, and on no other`() {
        val user = registerUser()
        plan(user, "Rent", "paymentDate" to "2026-03-12", "reminders" to listOf("one_day", "same_day"), "remindAt" to "18:47")
        assertEquals(1, events.stream(ReminderTimesChanged::class.java).count())
        val instance = Instance("2026-03-09T06:00:00Z")
        instance.reach("2026-03-16T06:00:00Z")
        // The day before, its date and the day after (AC-PLN-006-09).
        assertEquals(listOf("2026-03-11T23:47:00Z", "2026-03-12T23:47:00Z", "2026-03-13T23:47:00Z"), instance.rang().filter { it.endsWith("23:47:00Z") })
        val told = asUser(user) { it.sql("select count(*) from app.notification where type = 'planned_payments'").query(Int::class.java).single() }
        assertEquals(3, told)
    }

    @Test
    fun `ADR-0043 a new user and a phone in another time zone move the timer too`() {
        val uid = "uid-" + UUID.randomUUID()
        val registration = mapOf("firstName" to "Ana", "lastName" to "Pérez", "country" to "CO", "localCurrency" to "COP")
        val status = mockMvc.perform(
            post("/v1/profile").header(FakeTokenVerifier.HEADER, uid)
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(registration)),
        ).andReturn().response.status
        assertEquals(201, status)
        assertEquals(1, events.stream(ReminderTimesChanged::class.java).count())

        val user = registerUser()
        fun device(zone: String) = mockMvc.perform(
            post("/v1/devices").header(FakeTokenVerifier.HEADER, user.firebaseUid)
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(mapOf("id" to UUID.randomUUID(), "timeZone" to zone))),
        ).andReturn().response.status
        val instance = Instance("2026-03-10T06:00:00Z")
        instance.reach("2026-03-10T06:10:00Z")
        assertEquals(204, device("Asia/Tokyo"))
        // The same zone again says nothing new.
        assertEquals(204, device("Asia/Tokyo"))
        assertEquals(2, events.stream(ReminderTimesChanged::class.java).count())
        instance.schedule.on(ReminderTimesChanged)
        // 20:00 in Tokyo is 11:00 UTC, and its next day begins at 15:00 UTC.
        instance.reach("2026-03-10T16:00:00Z")
        assertEquals(1, usage(user))
        assertEquals(listOf("2026-03-10T11:00:00Z", "2026-03-10T14:00:00Z", "2026-03-10T15:00:00Z"), instance.rang().filter { it > "2026-03-10T06:10:00Z" })
    }

    /** Nothing can be written for [user] while [block] runs, as when the database fails for one of them. */
    private fun failingFor(user: TestUser, block: () -> Unit) {
        TestDatabase.asOwner(
            """
            create function app.tg_test_refuse() returns trigger language plpgsql as 'begin if new.user_id = ''${user.id}'' then raise exception ''down''; end if; return new; end';
            create trigger test_refuse before insert on app.notification for each row execute function app.tg_test_refuse();
            """,
        )
        try {
            block()
        } finally {
            TestDatabase.asOwner("drop trigger test_refuse on app.notification; drop function app.tg_test_refuse();")
        }
    }

    @Test
    fun `ADR-0043 a user whose reminder failed is tried again soon, without repeating the others'`() {
        val broken = registerUser()
        val fine = registerUser()
        val instance = Instance("2026-03-11T00:59:00Z")
        failingFor(broken) {
            instance.reach("2026-03-11T01:00:30Z")
            assertEquals(listOf(0, 1), listOf(usage(broken), usage(fine)))
            assertEquals("2026-03-11 00:59:00", doneUntil())
        }
        instance.reach("2026-03-11T01:01:00Z")
        assertEquals(listOf(1, 1), listOf(usage(broken), usage(fine)))
        assertEquals("2026-03-11 01:01:00", doneUntil())
    }

    @Test
    fun `ADR-0043 it is not tried again for ever`() {
        val broken = registerUser()
        val instance = Instance("2026-03-11T00:50:00Z")
        failingFor(broken) { instance.reach("2026-03-11T04:59:00Z") }
        // Each time it waits longer, and after five minutes it goes on without it.
        assertEquals(listOf("2026-03-11T01:00:00Z", "2026-03-11T01:01:00Z", "2026-03-11T01:03:00Z", "2026-03-11T01:07:00Z"), instance.rang().filter { it > "2026-03-11T00:55:00Z" })
        assertEquals("2026-03-11 01:07:00", doneUntil())
        assertEquals(0, usage(broken))
    }

    @Test
    fun `ADR-0043 while the database is down it waits longer each time, and then it goes on`() {
        val user = registerUser()
        val instance = Instance("2026-03-11T00:59:00Z")
        instance.reach("2026-03-11T00:59:30Z")
        TestDatabase.asOwner("alter table app.job_run rename to job_run_away")
        try {
            instance.reach("2026-03-11T01:40:00Z")
        } finally {
            TestDatabase.asOwner("alter table app.job_run_away rename to job_run")
        }
        assertEquals(
            listOf("01:00:00", "01:01:00", "01:02:00", "01:03:00", "01:07:00", "01:15:00", "01:30:00"),
            instance.rang().filter { it > "2026-03-11T00:59:30Z" }.map { it.substring(11, 19) },
        )
        assertEquals(0, usage(user))
        instance.reach("2026-03-11T01:45:00Z")
        assertEquals(1, usage(user))
    }

    @Test
    fun `ADR-0043 the work of a day begins with it, and what fails is done again`() {
        val user = registerUser()
        plan(user, "Gym", "paymentDate" to "2026-03-12", "reminder" to "none", "recurrence" to mapOf("unit" to "week", "every" to 1, "weekdays" to listOf(3), "end" to "never"))
        fun last(): String = asUser(user) { it.sql("select max(due_date)::text from app.occurrence").query(String::class.java).single() }
        val before = last()
        val instance = Instance("2026-06-10T06:00:00Z")
        TestDatabase.asOwner("alter table app.challenge rename to challenge_away")
        try {
            instance.reach("2026-06-10T06:03:30Z")
        } finally {
            TestDatabase.asOwner("alter table app.challenge_away rename to challenge")
        }
        // The challenges failed; the occurrences went on all the same.
        val extended = last()
        assertEquals(true, extended > before, "$before → $extended")
        instance.reach("2026-06-10T13:00:00Z")
        assertEquals(listOf("2026-06-10T06:03:00Z", "2026-06-10T06:04:00Z"), instance.rang().filter { it > "2026-06-10T06:00:00Z" })
    }

    @Test
    fun `ADR-0043 whatever fails, the timer is set again`() {
        val timers = Timers()
        now = Instant.parse("2026-03-11T01:00:00Z")
        val failures = ArrayDeque(listOf(IOException("no credentials"), StackOverflowError(), IllegalStateException("down")))
        var done = 0
        val alarm = Alarm("test", timers, clock, next = { it.plus(Duration.ofHours(1)) }, run = { failures.removeFirstOrNull()?.let { throw it }; done++; true })
        alarm.set(now)
        timers.reach(Instant.parse("2026-03-11T02:07:00Z"))
        assertEquals(listOf("01:00:00", "01:01:00", "01:03:00", "01:07:00", "02:07:00"), timers.rang.map { it.toString().substring(11, 19) })
        assertEquals(2, done)
    }

    @Test
    fun `ADR-0043 the waits after a failure grow up to fifteen minutes`() {
        assertEquals(listOf(1L, 2, 4, 8, 15, 15), (1..6).map { Alarm.waitAfter(it).toMinutes() })
        assertEquals(15L, Alarm.waitAfter(1_000).toMinutes())
    }

    @Test
    fun `ADR-0022 the role of requests does not touch the account of the jobs`() {
        val user = registerUser()
        assertEquals(true, runCatching { asUser(user) { it.sql("select count(*) from app.job_run").query(Int::class.java).single() } }.isFailure)
        assertEquals(true, runCatching { asUser(user) { it.sql("insert into app.job_run (job, done_until) values ('${UUID.randomUUID().toString().take(8)}', now())").update() } }.isFailure)
    }
}
