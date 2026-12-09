package com.yourfinanceapp.rules.account

import java.time.LocalDate

/** One day of the balance chart; [balanceMinor] is null on a day before the account existed (FR-ACC-008 A1). */
data class ChartPoint(val date: LocalDate, val balanceMinor: Long?)

/** The balance chart of an account: its daily points and the dates labelled on it (BR-ACC-017). */
data class BalanceChart(val points: List<ChartPoint>, val labels: List<LocalDate>)

/** A movement of an account on a day of the device's time zone. */
data class DayMovement(val date: LocalDate, val deltaMinor: Long)

/**
 * BR-ACC-017: the end-of-day balance of each day from today − 30 to today, in the device's time zone,
 * labelled at today − 30, today − 20, today − 10 and today. Each day's balance is today's balance without
 * the movements of later days.
 */
object AccountChart {
    const val DAYS = 30
    private val LABELS = listOf(30L, 20L, 10L, 0L)

    fun of(today: LocalDate, createdOn: LocalDate?, balanceNowMinor: Long, movements: List<DayMovement>): BalanceChart {
        val points = (DAYS downTo 0).map { back ->
            val day = today.minusDays(back.toLong())
            val balance = if (createdOn != null && day < createdOn) null else balanceNowMinor - movements.filter { it.date > day }.sumOf { it.deltaMinor }
            ChartPoint(day, balance)
        }
        return BalanceChart(points, LABELS.map { today.minusDays(it) })
    }
}
