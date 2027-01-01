package com.yourfinanceapp.backend.notifications.application

import com.yourfinanceapp.backend.common.commands.CommandRejected
import com.yourfinanceapp.backend.common.commands.orReject
import com.yourfinanceapp.rules.notification.ReminderTimes
import java.time.LocalTime
import java.time.format.DateTimeParseException

/** DEC-311, DEC-331: the own time of the reminders of a planned payment or a debt, `HH:mm`; empty, the one of their type, which is null here. */
fun ownTime(text: String): LocalTime? {
    if (text.isEmpty()) return null
    val time = try {
        LocalTime.parse(text)
    } catch (e: DateTimeParseException) {
        throw CommandRejected("BR-NOT-005", "not a time")
    }
    return ReminderTimes.check(time).orReject()
}
