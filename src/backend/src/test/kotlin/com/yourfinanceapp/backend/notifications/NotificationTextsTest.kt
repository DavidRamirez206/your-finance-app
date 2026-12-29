package com.yourfinanceapp.backend.notifications

import com.yourfinanceapp.backend.notifications.application.NotificationText
import com.yourfinanceapp.backend.notifications.application.NotificationTexts
import com.yourfinanceapp.backend.notifications.application.Reader
import com.yourfinanceapp.rules.money.NumberFormat
import org.junit.jupiter.api.Test
import java.time.LocalDate
import kotlin.test.assertEquals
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
                val amount = reader.money(5_000_000, "$", "USD")
                listOf(
                    NotificationTexts.minimumBalance(reader, "Wallet", amount, credit = false),
                    NotificationTexts.minimumBalance(reader, "Visa", amount, credit = true),
                    NotificationTexts.maximumBalance(reader, "Savings", amount),
                    NotificationTexts.usageReminder(reader),
                    NotificationTexts.plannedReminder(reader, "Rent", amount, due, com.yourfinanceapp.rules.ledger.TransactionType.EXPENSE),
                    NotificationTexts.plannedReminder(reader, "Salary", amount, due, com.yourfinanceapp.rules.ledger.TransactionType.INCOME),
                    NotificationTexts.plannedReminder(reader, "Savings", amount, due, com.yourfinanceapp.rules.ledger.TransactionType.TRANSFER),
                    NotificationTexts.overdueDebt(reader, "Luis Gómez", amount, due, lent = true),
                    NotificationTexts.overdueDebt(reader, "Ana Pérez", amount, due, lent = false),
                    NotificationTexts.jointAccountTransaction(reader, "Luis", "Home"),
                    NotificationTexts.invitationAccepted(reader, "Luis", "Party"),
                    NotificationTexts.friendRequestReceived(reader, "Luis"),
                    NotificationTexts.friendRequestAccepted(reader, "Luis"),
                    NotificationTexts.jointAccountIncome(reader, "Luis", amount, "Home"),
                    NotificationTexts.jointAccountOutflow(reader, "Luis", amount, "Home", spent = true),
                    NotificationTexts.jointAccountOutflow(reader, "Luis", amount, "Home", spent = false),
                    NotificationTexts.listItemsChanged(reader, "Luis", "Party"),
                    NotificationTexts.memberLeft(reader, "Luis", "Party"),
                    NotificationTexts.splitProposed(reader, "Ana", amount, "Home"),
                    NotificationTexts.splitAnswered(reader, "Luis", accepted = true, "Home"),
                    NotificationTexts.splitAnswered(reader, "Luis", accepted = false, "Home"),
                    NotificationTexts.splitCancelled(reader, "Ana", "Home"),
                    NotificationTexts.shareCancelled(reader, "Luis", "Home"),
                    NotificationTexts.goalReached(reader, "Car"),
                    NotificationTexts.challengeClosed(reader, "December", won = true, shared = true, winner = null),
                    NotificationTexts.challengeClosed(reader, "December", won = true, shared = false, winner = null),
                    NotificationTexts.challengeClosed(reader, "December", won = false, shared = false, winner = "Luis"),
                    NotificationTexts.challengeClosed(reader, "December", won = false, shared = true, winner = null),
                    NotificationTexts.challengeCancelled(reader, "December"),
                    NotificationTexts.sharedGoalChanged(reader, "Ana", "Trip"),
                    NotificationTexts.sharedPlanChanged(reader, "Ana", "Rent"),
                    NotificationTexts.sharedPlanHandedOver(reader, "Rent", "Luis", false),
                    NotificationTexts.sharedPlanHandedOver(reader, "Rent", null, true),
                    NotificationTexts.sharedPlanHandedOver(reader, "Rent", null, false),
                    NotificationTexts.shareReminder(reader, "Rent", amount, due),
                ) + listOf("offered", "accepted", "declined", "declined_kept", "repaid", "confirmed", "rejected", "rejected_kept", "collected", "proposed", "change_accepted", "change_declined").flatMap {
                    listOf(NotificationTexts.linkedDebt(reader, "Luis", it, amount), NotificationTexts.linkedDebt(reader, "Luis", it, null))
                } + listOf(
                    NotificationTexts.budgetAlert(reader, "Food", exceeded = true),
                    NotificationTexts.budgetAlert(reader, "Food", exceeded = false),
                    NotificationTexts.groupBudgetAlert(reader, "Food", "Home", exceeded = true),
                    NotificationTexts.groupBudgetAlert(reader, "Food", "Home", exceeded = false),
                ) + listOf("list", "group", "account", "goal", "shared_plan", "challenge", "unknown").flatMap {
                    listOf(
                        NotificationTexts.invitationReceived(reader, "Luis", it, "Party"),
                        NotificationTexts.thingDeleted(reader, "Ana", it, "Party"),
                        NotificationTexts.thingDeleted(reader, null, it, "Party"),
                        NotificationTexts.accessRemoved(reader, it, "Party"),
                    )
                }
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

    @Test
    fun `FR-SHR-001 an invitation names the kind of thing in the reader's language, and a kind it does not know as sharing`() {
        val en = Reader("en", false, NumberFormat.entries.first())
        val es = Reader("es", false, NumberFormat.entries.first())
        assertEquals("Luis invited you to the shopping list Party", NotificationTexts.invitationReceived(en, "Luis", "list", "Party").body)
        assertEquals("Luis te invitó a la cuenta conjunta Casa", NotificationTexts.invitationReceived(es, "Luis", "account", "Casa").body)
        assertEquals("Luis invited you to share Party", NotificationTexts.invitationReceived(en, "Luis", "trip", "Party").body)
        assertEquals("Luis te invitó a compartir Casa", NotificationTexts.invitationReceived(es, "Luis", "trip", "Casa").body)
        assertEquals("Nuevo amigo", NotificationTexts.friendRequestAccepted(es, "Luis").title)
        assertEquals("Movimiento en Casa", NotificationTexts.jointAccountTransaction(es, "Luis", "Casa").title)
    }

    @Test
    fun `FR-GRP-006 split and group budget texts name the people, the group and the amount unless hidden`() {
        val en = Reader("en", false, NumberFormat.entries.first())
        val es = Reader("es", false, NumberFormat.entries.first())
        val hidden = Reader("es", true, NumberFormat.entries.first())
        assertEquals("Ana asks you for $ 50.00 of a shared expense", NotificationTexts.splitProposed(en, "Ana", en.money(5_000, "$", "USD"), "Home").body)
        assertEquals("Ana te pide tu parte de un gasto compartido", NotificationTexts.splitProposed(hidden, "Ana", hidden.money(5_000, "$", "USD"), "Casa").body)
        assertEquals("Parte aceptada en Casa", NotificationTexts.splitAnswered(es, "Luis", true, "Casa").title)
        assertEquals("Share declined in Home", NotificationTexts.splitAnswered(en, "Luis", false, "Home").title)
        assertEquals("División cancelada en Casa", NotificationTexts.splitCancelled(es, "Ana", "Casa").title)
        assertEquals("Parte cancelada en Casa", NotificationTexts.shareCancelled(es, "Luis", "Casa").title)
        assertEquals("Alcanzaste tu meta Carro", NotificationTexts.goalReached(es, "Carro").body)
        assertEquals("You exceeded the budget Food", NotificationTexts.budgetAlert(en, "Food", true).body)
        assertEquals("Presupuesto en riesgo", NotificationTexts.budgetAlert(es, "Comida", false).title)
        assertEquals("Share cancelled in Home", NotificationTexts.shareCancelled(en, "Luis", "Home").title)
        assertEquals("El presupuesto Comida del grupo Casa se superó", NotificationTexts.groupBudgetAlert(es, "Comida", "Casa", true).body)
        assertEquals("Budget at risk", NotificationTexts.groupBudgetAlert(en, "Food", "Home", false).title)
    }

    @Test
    fun `BR-SHP-003 deletions and departures name the kind of thing`() {
        val en = Reader("en", false, NumberFormat.entries.first())
        val es = Reader("es", false, NumberFormat.entries.first())
        assertEquals("Ana deleted the joint account House", NotificationTexts.thingDeleted(en, "Ana", "account", "House").body)
        assertEquals("The shopping list Party was deleted", NotificationTexts.thingDeleted(en, null, "list", "Party").body)
        assertEquals("Se eliminó el grupo Casa", NotificationTexts.thingDeleted(es, null, "group", "Casa").body)
        assertEquals("Ana eliminó Casa", NotificationTexts.thingDeleted(es, "Ana", "other", "Casa").body)
        assertEquals("Ya no tienes acceso a Casa", NotificationTexts.accessRemoved(es, "other", "Casa").body)
        assertEquals("You no longer have access to the group Home", NotificationTexts.accessRemoved(en, "group", "Home").body)
        assertEquals("Luis registró un ingreso de $ 1.00 en Casa", NotificationTexts.jointAccountIncome(es, "Luis", es.money(100, "$", "USD"), "Casa").body)
        assertEquals("Luis recorded an income in Home", NotificationTexts.jointAccountIncome(en, "Luis", null, "Home").body)
        assertEquals("Luis gastó $ 1.00 de Casa", NotificationTexts.jointAccountOutflow(es, "Luis", es.money(100, "$", "USD"), "Casa", spent = true).body)
        assertEquals("Luis withdrew money from Home", NotificationTexts.jointAccountOutflow(en, "Luis", null, "Home", spent = false).body)
        assertEquals("Luis registró un gasto en Casa", NotificationTexts.jointAccountOutflow(es, "Luis", null, "Casa", spent = true).body)
        assertEquals("Luis retiró $ 1.00 de Casa", NotificationTexts.jointAccountOutflow(es, "Luis", es.money(100, "$", "USD"), "Casa", spent = false).body)
        assertEquals("Luis spent $ 1.00 from Home", NotificationTexts.jointAccountOutflow(en, "Luis", en.money(100, "$", "USD"), "Home", spent = true).body)
        assertEquals("Luis recorded an expense in Home", NotificationTexts.jointAccountOutflow(en, "Luis", null, "Home", spent = true).body)
        assertEquals("Luis retiró dinero de Casa", NotificationTexts.jointAccountOutflow(es, "Luis", null, "Casa", spent = false).body)
        assertEquals("Luis withdrew $ 1.00 from Home", NotificationTexts.jointAccountOutflow(en, "Luis", en.money(100, "$", "USD"), "Home", spent = false).body)
    }

    @Test
    fun `FR-WAR-003 the warranty reminder names the product when there is one`() {
        val en = Reader("en", false, NumberFormat.entries.first())
        val es = Reader("es", false, NumberFormat.entries.first())
        val day = java.time.LocalDate.parse("2026-06-30")
        assertEquals("The warranty of Blender expires on June 30", NotificationTexts.warrantyReminder(en, "Blender", day).body)
        assertEquals("A warranty expires on June 30", NotificationTexts.warrantyReminder(en, null, day).body)
        assertEquals("Garantía por vencer", NotificationTexts.warrantyReminder(es, "Licuadora", day).title)
        assertTrue(NotificationTexts.warrantyReminder(es, "Licuadora", day).body.startsWith("La garantía de Licuadora vence el "))
        assertTrue(NotificationTexts.warrantyReminder(es, null, day).body.startsWith("Una garantía vence el "))
    }

    @Test
    fun `AC-GOL-011-02 the end of a challenge says who won, to each one what concerns them`() {
        fun told(language: String, won: Boolean, shared: Boolean, winner: String?) =
            NotificationTexts.challengeClosed(Reader(language, false, NumberFormat.entries.first()), "December", won, shared, winner).body
        assertEquals(
            listOf("You share first place in the challenge December", "You won the challenge December", "Luis won the challenge December", "The challenge December ended"),
            listOf(told("en", true, true, null), told("en", true, false, null), told("en", false, false, "Luis"), told("en", false, true, null)),
        )
        assertEquals(
            listOf("Compartes el primer lugar del reto December", "Ganaste el reto December", "Luis ganó el reto December", "Terminó el reto December"),
            listOf(told("es", true, true, null), told("es", true, false, null), told("es", false, false, "Luis"), told("es", false, true, null)),
        )
    }
}
