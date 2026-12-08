package com.yourfinanceapp.backend.notifications

import com.yourfinanceapp.backend.notifications.application.NotificationText
import com.yourfinanceapp.backend.notifications.application.NotificationTexts
import com.yourfinanceapp.backend.notifications.application.Reader
import com.yourfinanceapp.rules.money.NumberFormat
import org.junit.jupiter.api.Test
import java.time.LocalDate
import kotlin.test.assertTrue

/** BR-XCT-017: notifications speak the user's language, never in codes. */
class NotificationTextsTest {
    private val unreadable = listOf(
        Regex("[0-9a-f]{8}-[0-9a-f]{4}-"),        // identifiers
        Regex("\\b(BR|FR|AC|DEC|NFR)-[A-Z]{3}"),  // rule and requirement codes
        Regex("\\b(null|true|false)\\b"),           // values left unfilled
        Regex("[{}<>_]|\\$\\{|\\$[a-z]"),        // placeholders and technical names
        Regex("Exception|error\\.", RegexOption.IGNORE_CASE),
    )

    private fun everyText(): List<NotificationText> {
        val due = LocalDate.of(2026, 12, 15)
        return listOf("en", "es").flatMap { language ->
            listOf(false, true).flatMap { hide ->
                val reader = Reader(language, hide, NumberFormat.entries.first())
                val amount = reader.money(5_000_000, "$")
                listOf(
                    NotificationTexts.minimumBalance(reader, "Wallet", amount, credit = false),
                    NotificationTexts.minimumBalance(reader, "Visa", amount, credit = true),
                    NotificationTexts.maximumBalance(reader, "Savings", amount),
                    NotificationTexts.usageReminder(reader),
                    NotificationTexts.plannedReminder(reader, "Rent", amount, due, income = false),
                    NotificationTexts.plannedReminder(reader, "Salary", amount, due, income = true),
                    NotificationTexts.overdueDebt(reader, "Luis Gómez", amount, due, lent = true),
                    NotificationTexts.overdueDebt(reader, "Ana Pérez", amount, due, lent = false),
                )
            }
        }
    }

    @Test
    fun `AC-XCT-011-03 no codes in any message`() {
        for (text in everyText()) {
            for (part in listOf(text.title, text.body)) {
                assertTrue(part.isNotBlank())
                for (pattern in unreadable) assertTrue(pattern.find(part) == null, "\"$part\" matches $pattern")
            }
        }
    }
}
