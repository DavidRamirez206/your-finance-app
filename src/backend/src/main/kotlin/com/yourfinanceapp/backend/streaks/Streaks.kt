package com.yourfinanceapp.backend.streaks

import com.yourfinanceapp.backend.common.db.UserTransaction
import com.yourfinanceapp.backend.common.security.CurrentUser
import com.yourfinanceapp.rules.notification.UsageReminder
import com.yourfinanceapp.rules.streak.Streak
import com.yourfinanceapp.rules.streak.Streaks
import jakarta.servlet.http.HttpServletRequest
import java.time.LocalDate
import java.util.UUID
import org.springframework.http.ResponseEntity
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Service
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RestController

/** A streak after an opening of the app, and the [day] that counted with it (DEC-317). */
data class Opening(val streak: Streak, val day: LocalDate)

/** Streaks, always by the server's clock and computed when read (FR-STK-001, BR-STK-003, DEC-158). */
@Service
class StreakReader {
    /** BR-STK-001: today in [userId]'s profile zone, by the server's clock. */
    private fun today(db: JdbcClient, userId: UUID): LocalDate =
        db.sql("select app.streak_today_of(?)").param(userId).query(LocalDate::class.java).single()

    /** DEC-158: a real opening of the app; the day is the profile zone's date now, once per day. */
    fun opened(db: JdbcClient, userId: UUID): Opening {
        db.sql(
            "insert into app.streak_day (user_id, day) select id, (now() at time zone time_zone)::date from app.app_user where id = ? on conflict do nothing",
        ).param(userId).update()
        return Opening(personal(db, userId), today(db, userId))
    }

    /** BR-NOT-011: the days of the streak of [userId] that ends on [day] unless they open the app; null when none does. */
    fun atRisk(db: JdbcClient, userId: UUID, day: LocalDate): Int? {
        val days = db.sql("select app.streak_days_of(?)").param(userId).query(LocalDate::class.java).list()
        return UsageReminder.streakAtRisk(Streaks.of(days, day).current, days.maxOrNull(), day)
    }

    /** BR-STK-001, BR-SOC-002: anyone's current and best personal streak; the days themselves never leave. */
    fun personal(db: JdbcClient, userId: UUID): Streak =
        Streaks.of(db.sql("select app.streak_days_of(?)").param(userId).query(LocalDate::class.java).list(), today(db, userId))
}

/** `POST /v1/streak/opened` only from the app in the foreground (DEC-158); `GET` reads. */
@RestController
class StreakController(private val users: UserTransaction, private val streaks: StreakReader) {
    @PostMapping("/v1/streak/opened")
    fun opened(request: HttpServletRequest): ResponseEntity<Any> =
        users.run(CurrentUser.of(request)) { db -> streaks.opened(db, CurrentUser.of(request)) }.let { ResponseEntity.ok(json(it.streak) + ("day" to it.day.toString())) }

    @GetMapping("/v1/streak")
    fun mine(request: HttpServletRequest): ResponseEntity<Any> =
        ResponseEntity.ok(json(users.run(CurrentUser.of(request)) { db -> streaks.personal(db, CurrentUser.of(request)) }))

    private fun json(streak: Streak) = mapOf("current" to streak.current, "best" to streak.best)
}
