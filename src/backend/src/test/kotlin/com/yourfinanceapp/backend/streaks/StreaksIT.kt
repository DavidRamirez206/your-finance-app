package com.yourfinanceapp.backend.streaks

import com.yourfinanceapp.backend.support.ApiTest
import com.yourfinanceapp.backend.support.TestDatabase
import com.yourfinanceapp.backend.support.TestUser
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post

/** The personal streak, by the server's clock and computed when read (FR-STK-001, DEC-158). */
class StreaksIT : ApiTest() {
    private val bogota = ZoneId.of("America/Bogota")
    private fun today(zone: ZoneId = bogota): LocalDate = LocalDate.now(zone)

    private fun opened(user: TestUser) = json(call(user, post("/v1/streak/opened"))).let { it.path("current").asInt() to it.path("best").asInt() }

    private fun mine(user: TestUser) = json(call(user, get("/v1/streak"))).let { it.path("current").asInt() to it.path("best").asInt() }

    private fun counted(user: TestUser, vararg daysAgo: Long) =
        daysAgo.forEach { TestDatabase.asOwner("insert into app.streak_day (user_id, day) values ('${user.id}', '${today().minusDays(it)}') on conflict do nothing") }

    @Test
    fun `AC-STK-001-01 three days in a row, AC-STK-001-02 today still open`() {
        val ana = registerUser()
        counted(ana, 2, 1)
        assertEquals(2 to 2, mine(ana))
        assertEquals(3 to 3, opened(ana))
        assertEquals(3 to 3, opened(ana))
    }

    @Test
    fun `AC-STK-001-03 a missing day restarts at zero and keeps the best`() {
        val ana = registerUser()
        counted(ana, 4, 3, 2)
        assertEquals(0 to 3, mine(ana))
        assertEquals(1 to 3, opened(ana))
    }

    @Test
    fun `AC-STK-001-05 the day is the profile zone's date by the server's clock, and AC-STK-001-07 a new zone keeps the days`() {
        val ana = registerUser()
        TestDatabase.asOwner("update app.app_user set time_zone = 'Pacific/Kiritimati' where id = '${ana.id}'")
        opened(ana)
        assertEquals(today(ZoneId.of("Pacific/Kiritimati")).toString(), TestDatabase.queryAsOwner("select max(day) from app.streak_day where user_id = '${ana.id}'"))
        TestDatabase.asOwner("update app.app_user set time_zone = 'Pacific/Pago_Pago' where id = '${ana.id}'")
        opened(ana)
        val days = TestDatabase.queryAsOwner("select string_agg(day::text, ',' order by day) from app.streak_day where user_id = '${ana.id}'").split(',')
        assertTrue(today(ZoneId.of("Pacific/Kiritimati")).toString() in days)
        assertTrue(today(ZoneId.of("Pacific/Pago_Pago")).toString() in days)
    }

    @Test
    fun `AC-STK-003-01 an opening answers the day that counted, in the profile's zone, so the app celebrates it once`() {
        val ana = registerUser()
        TestDatabase.asOwner("update app.app_user set time_zone = 'Pacific/Kiritimati' where id = '${ana.id}'")
        repeat(2) { assertEquals(today(ZoneId.of("Pacific/Kiritimati")).toString(), json(call(ana, post("/v1/streak/opened"))).path("day").asText()) }
        assertEquals("1", TestDatabase.queryAsOwner("select count(*) from app.streak_day where user_id = '${ana.id}'"))
    }

    @Test
    fun `AC-STK-001-06 calls made in the background never count`() {
        val ana = registerUser()
        call(ana, get("/v1/changes?since=0&limit=10"))
        call(ana, post("/v1/devices"), mapOf("id" to UUID.randomUUID(), "pushToken" to "t-${UUID.randomUUID()}", "timeZone" to "America/Bogota"))
        command(ana, "UpdatePreferences", mapOf("hideAmounts" to true))
        call(ana, get("/v1/streak"))
        assertEquals("0", TestDatabase.queryAsOwner("select count(*) from app.streak_day where user_id = '${ana.id}'"))
    }

    @Test
    fun `AC-SOC-002-01 the profile shows the current and best personal streak, never the days`() {
        val ana = registerUser()
        val luis = registerUser()
        counted(luis, 50, 49, 48, 1, 0)
        val profile = json(call(ana, get("/v1/users/${luis.id}")))
        assertEquals(2, profile.path("currentStreak").asInt())
        assertEquals(3, profile.path("bestStreak").asInt())
        assertTrue(profile.path("days").isMissingNode)
        assertEquals(404, call(ana, get("/v1/users/${UUID.randomUUID()}")).status)
    }
}
