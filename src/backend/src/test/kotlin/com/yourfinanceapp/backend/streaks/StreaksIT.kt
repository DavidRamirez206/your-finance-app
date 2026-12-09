package com.yourfinanceapp.backend.streaks

import com.yourfinanceapp.backend.chat.ChatSupport
import com.yourfinanceapp.backend.support.TestDatabase
import com.yourfinanceapp.backend.support.TestUser
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put

/** Personal and chat streaks, by the server's clock and computed when read (FR-STK-001, FR-STK-002, DEC-158). */
class StreaksIT : ChatSupport() {
    private val bogota = ZoneId.of("America/Bogota")
    private fun today(zone: ZoneId = bogota): LocalDate = LocalDate.now(zone)

    private fun opened(user: TestUser) = json(call(user, post("/v1/streak/opened"))).let { it.path("current").asInt() to it.path("best").asInt() }

    private fun mine(user: TestUser) = json(call(user, get("/v1/streak"))).let { it.path("current").asInt() to it.path("best").asInt() }

    private fun counted(user: TestUser, vararg daysAgo: Long) =
        daysAgo.forEach { TestDatabase.asOwner("insert into app.streak_day (user_id, day) values ('${user.id}', '${today().minusDays(it)}') on conflict do nothing") }

    private fun chatStreak(user: TestUser, chat: UUID) = json(call(user, get("/v1/chat/$chat/streak"))).let { it.path("current").asInt() to it.path("best").asInt() }

    /** A message that arrived [daysAgo] days ago, Bogotá noon. */
    private fun wrote(user: TestUser, chat: UUID, daysAgo: Long): UUID = sent(user, chat, "day -$daysAgo").also { id ->
        TestDatabase.asOwner("update app.chat_message set received_at = ('${today().minusDays(daysAgo)} 12:00'::timestamp at time zone 'America/Bogota') where id = '$id'")
    }

    private fun friendsSince(a: TestUser, b: TestUser, daysAgo: Long) = TestDatabase.asOwner(
        "update app.friendship set created_at = ('${today().minusDays(daysAgo)} 00:00'::timestamp at time zone 'America/Bogota') where '${a.id}' in (user_low, user_high) and '${b.id}' in (user_low, user_high)",
    )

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

    @Test
    fun `AC-STK-002-01 both wrote, AC-STK-002-02 one did not, AC-STK-002-04 group chats do not count`() {
        val ana = chatter()
        val luis = chatter()
        befriend(ana, luis)
        friendsSince(ana, luis, 10)
        val chat = direct(ana, luis)
        wrote(ana, chat, 2); wrote(luis, chat, 2)
        wrote(ana, chat, 1); wrote(luis, chat, 1)
        assertEquals(2 to 2, chatStreak(ana, chat))
        assertEquals(2 to 2, chatStreak(luis, chat))
        wrote(ana, chat, 0)
        assertEquals(2 to 2, chatStreak(ana, chat))
        val trip = groupId(ana, "Trip", luis)
        sent(luis, trip, "group only")
        assertEquals(2 to 2, chatStreak(ana, chat))
        // A group chat has no streak to read.
        assertEquals(404, call(ana, get("/v1/chat/$trip/streak")).status)
    }

    @Test
    fun `AC-STK-002-03 only the two see it`() {
        val ana = chatter()
        val luis = chatter()
        val marta = chatter()
        befriend(ana, luis)
        val chat = direct(ana, luis)
        assertEquals(404, call(marta, get("/v1/chat/$chat/streak")).status)
        assertTrue(json(call(marta, get("/v1/users/${ana.id}"))).path("chatStreak").isMissingNode)
    }

    @Test
    fun `AC-STK-002-05 the streak ends with the friendship or a block, AC-STK-002-07 a new friendship starts from zero`() {
        val ana = chatter()
        val luis = chatter()
        befriend(ana, luis)
        friendsSince(ana, luis, 10)
        val chat = direct(ana, luis)
        (5 downTo 1).forEach { wrote(ana, chat, it.toLong()); wrote(luis, chat, it.toLong()) }
        assertEquals(5 to 5, chatStreak(ana, chat))
        assertEquals(204, call(luis, delete("/v1/friends/${ana.id}")).status)
        assertEquals(0 to 0, chatStreak(ana, chat))
        befriend(ana, luis)
        sent(ana, chat, "again")
        sent(luis, chat, "again")
        assertEquals(1 to 1, chatStreak(ana, chat))
        assertEquals(204, call(ana, put("/v1/blocks/${luis.id}")).status)
        assertEquals(0 to 0, chatStreak(luis, chat))
    }

    @Test
    fun `AC-STK-002-06 a deleted message still counts and an edit does not, AC-STK-002-08 the day is the day it arrived`() {
        val ana = chatter()
        val luis = chatter()
        befriend(ana, luis)
        friendsSince(ana, luis, 10)
        val chat = direct(ana, luis)
        val old = wrote(ana, chat, 1)
        wrote(luis, chat, 1)
        // Today Luis's only message is deleted and Ana only edits yesterday's.
        val today = sent(luis, chat, "today")
        assertEquals(200, remove(luis, today).status)
        TestDatabase.asOwner("update app.chat_message set received_at = now() - interval '1 day' where id = '$old'")
        TestDatabase.asOwner("update app.chat_message set edited = true, body = 'edited' where id = '$old'")
        assertEquals(1 to 1, chatStreak(ana, chat))
        // A message written offline and stored now counts for today.
        sent(ana, chat, "from the queue")
        assertEquals(2 to 2, chatStreak(ana, chat))
    }
}
