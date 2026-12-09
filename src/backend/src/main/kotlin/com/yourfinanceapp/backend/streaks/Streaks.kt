package com.yourfinanceapp.backend.streaks

import com.yourfinanceapp.backend.common.db.UserTransaction
import com.yourfinanceapp.backend.common.security.CurrentUser
import com.yourfinanceapp.rules.streak.Streak
import com.yourfinanceapp.rules.streak.Streaks
import jakarta.servlet.http.HttpServletRequest
import java.time.LocalDate
import java.util.UUID
import org.springframework.http.ResponseEntity
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Service
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RestController

/** Streaks, always by the server's clock and computed when read (FR-STK-001, FR-STK-002, BR-STK-003, DEC-158). */
@Service
class StreakReader {
    /** BR-STK-001: today in [userId]'s profile zone, by the server's clock. */
    private fun today(db: JdbcClient, userId: UUID): LocalDate =
        db.sql("select app.streak_today_of(?)").param(userId).query(LocalDate::class.java).single()

    /** DEC-158: a real opening of the app; the day is the profile zone's date now, once per day. */
    fun opened(db: JdbcClient, userId: UUID): Streak {
        db.sql(
            "insert into app.streak_day (user_id, day) select id, (now() at time zone time_zone)::date from app.app_user where id = ? on conflict do nothing",
        ).param(userId).update()
        return personal(db, userId)
    }

    /** BR-STK-001, BR-SOC-002: anyone's current and best personal streak; the days themselves never leave. */
    fun personal(db: JdbcClient, userId: UUID): Streak =
        Streaks.of(db.sql("select app.streak_days_of(?)").param(userId).query(LocalDate::class.java).list(), today(db, userId))

    /** BR-STK-002: the pair's streak of a one-to-one chat the user is in; null when the user does not see it. */
    fun chat(db: JdbcClient, userId: UUID, conversationId: UUID): Streak? {
        val direct = db.sql("select exists (select 1 from app.conversation where id = ? and kind = 'direct')").param(conversationId).query(Boolean::class.java).single()
        if (!direct) return null
        class Day(val author: UUID, val day: LocalDate, val since: LocalDate?)
        val days = db.sql("select author_id, day, friends_since from app.chat_streak_days(?)").param(conversationId)
            .query { rs, _ -> Day(rs.getObject(1, UUID::class.java), rs.getObject(2, LocalDate::class.java), rs.getObject(3, LocalDate::class.java)) }.list()
        val today = db.sql("select (now() at time zone 'America/Bogota')::date").query(LocalDate::class.java).single()
        // Ending the friendship or a block ends it; a new friendship starts from zero.
        val since = days.firstOrNull()?.since ?: return Streak(0, 0)
        val mine = days.filter { it.author == userId }.map { it.day }
        val theirs = days.filter { it.author != userId }.map { it.day }
        return Streaks.of(Streaks.chatDays(mine, theirs.filter { !it.isBefore(since) }, since), today)
    }
}

/** `POST /v1/streak/opened` only from the app in the foreground (DEC-158); `GET` reads; the chat's for its two people. */
@RestController
class StreakController(private val users: UserTransaction, private val streaks: StreakReader) {
    @PostMapping("/v1/streak/opened")
    fun opened(request: HttpServletRequest): ResponseEntity<Any> =
        ResponseEntity.ok(json(users.run(CurrentUser.of(request)) { db -> streaks.opened(db, CurrentUser.of(request)) }))

    @GetMapping("/v1/streak")
    fun mine(request: HttpServletRequest): ResponseEntity<Any> =
        ResponseEntity.ok(json(users.run(CurrentUser.of(request)) { db -> streaks.personal(db, CurrentUser.of(request)) }))

    @GetMapping("/v1/chat/{id}/streak")
    fun chat(@PathVariable id: UUID, request: HttpServletRequest): ResponseEntity<Any> {
        val streak = users.run(CurrentUser.of(request)) { db -> streaks.chat(db, CurrentUser.of(request), id) } ?: return ResponseEntity.notFound().build()
        return ResponseEntity.ok(json(streak))
    }

    private fun json(streak: Streak) = mapOf("current" to streak.current, "best" to streak.best)
}
