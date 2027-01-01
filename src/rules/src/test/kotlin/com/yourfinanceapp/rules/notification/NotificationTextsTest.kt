package com.yourfinanceapp.rules.notification

import com.yourfinanceapp.rules.ledger.TransactionType
import com.yourfinanceapp.rules.money.NumberFormat
import java.time.LocalDate
import kotlin.test.Test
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
                    NotificationTexts.minimumBalance(reader, "Savings", amount, credit = false, pocketed = true),
                    NotificationTexts.maximumBalance(reader, "Savings", amount),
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
                    NotificationTexts.shareReminder(reader, "Rent", amount),
                    NotificationTexts.warrantyReminder(reader, "Blender", due, due.minusDays(30)),
                    NotificationTexts.warrantyReminder(reader, null, due, due.minusDays(200)),
                    NotificationTexts.goalHalfway(reader, "Car"),
                    NotificationTexts.weeklySummary(reader, amount, spentNothing = false, change = -20, category = "Groceries", due = 3),
                    NotificationTexts.weeklySummary(reader, amount, spentNothing = false, change = 35, category = "Groceries", due = 1),
                    NotificationTexts.weeklySummary(reader, amount, spentNothing = false, change = 0, category = null, due = 0),
                    NotificationTexts.weeklySummary(reader, amount, spentNothing = false, change = null, category = null, due = 0),
                    NotificationTexts.weeklySummary(reader, amount, spentNothing = true, change = -100, category = null, due = 2),
                ) + (0L..13L).flatMap { listOf(NotificationTexts.usageReminder(reader, due.plusDays(it)), NotificationTexts.usageReminder(reader, due.plusDays(it), 5)) } + listOf(-1L, -4L, 0L, 1L, 3L, 7L).flatMap { days ->
                    listOf(TransactionType.EXPENSE, TransactionType.INCOME, TransactionType.TRANSFER).flatMap { type ->
                        listOf("a", "b", "c").map { NotificationTexts.plannedReminder(reader, "Rent", amount, due, type, due.minusDays(days), it) }
                    }
                } + listOf(0L, 1L, 3L, 7L).flatMap { days ->
                    listOf("a", "b").flatMap { debt -> listOf(true, false).map { NotificationTexts.debtReminder(reader, "Ana Pérez", amount, due, lent = it, due.minusDays(days), debt) } }
                } + listOf(-1L, 0L, 1L, 7L).flatMap { days ->
                    listOf("a", "b").map { NotificationTexts.installmentReminder(reader, "Banco Uno", amount, due, due.minusDays(days), it) }
                } + listOf("offered", "accepted", "declined", "declined_kept", "repaid", "confirmed", "rejected", "rejected_kept", "collected", "proposed", "change_accepted", "change_declined").flatMap {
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
    fun `FR-WAR-003 the warranty reminder names the product when there is one, and says once when it ends`() {
        val en = Reader("en", false, NumberFormat.entries.first())
        val es = Reader("es", false, NumberFormat.entries.first())
        val day = LocalDate.parse("2026-06-30")
        assertEquals(NotificationText("The warranty of Blender expires in 30 days", "If something fails, claim it before it ends, until June 30"), NotificationTexts.warrantyReminder(en, "Blender", day, day.minusDays(30)))
        assertEquals(NotificationText("A warranty expires tomorrow", "If something fails, claim it before it ends, until June 30"), NotificationTexts.warrantyReminder(en, null, day, day.minusDays(1)))
        assertEquals(NotificationText("La garantía de Licuadora vence hoy", "Si algo falla, reclama antes de que termine, hasta el 30 de junio"), NotificationTexts.warrantyReminder(es, "Licuadora", day, day))
        assertEquals(NotificationText("Una garantía vence el 30 de junio", "Si algo falla, reclama antes de que termine"), NotificationTexts.warrantyReminder(es, null, day, day.minusDays(90)))
        assertEquals("The warranty of Blender expires on June 30", NotificationTexts.warrantyReminder(en, "Blender", day, day.minusDays(31)).title)
    }

    @Test
    fun `FR-PLN-006 the reminder says how near the payment is, by its type`() {
        val en = Reader("en", false, NumberFormat.entries.first())
        val es = Reader("es", false, NumberFormat.entries.first())
        val due = LocalDate.of(2026, 4, 10)
        fun title(reader: Reader, type: TransactionType, daysBefore: Long) = NotificationTexts.plannedReminder(reader, "Rent", null, due, type, due.minusDays(daysBefore)).title
        assertEquals(listOf("Rent is due today", "Rent is due tomorrow", "Rent is due in 3 days", "Rent is due in a week"), listOf(0L, 1L, 3L, 7L).map { title(en, TransactionType.EXPENSE, it) })
        assertEquals(listOf("Rent vence hoy", "Rent vence mañana", "Rent vence en 3 días", "Rent vence en una semana"), listOf(0L, 1L, 3L, 7L).map { title(es, TransactionType.EXPENSE, it) })
        assertEquals(listOf("Rent is expected today", "Rent is planned tomorrow"), listOf(title(en, TransactionType.INCOME, 0), title(en, TransactionType.TRANSFER, 1)))
        assertEquals(listOf("Rent llega mañana", "Rent es hoy"), listOf(title(es, TransactionType.INCOME, 1), title(es, TransactionType.TRANSFER, 0)))
        // A day that is not near is said with its date, so is one that passed but for yesterday.
        assertEquals("on April 10", en.near(due, due.minusDays(31)))
        assertEquals("el 10 de abril", es.near(due, due.plusDays(2)))
        assertEquals(listOf("yesterday", "ayer"), listOf(en, es).map { it.near(due, due.plusDays(1)) })
        assertEquals("in 30 days", en.near(due, due.minusDays(30)))
    }

    @Test
    fun `AC-PLN-006-09 the day after its date the reminder asks whether it was paid, by its type`() {
        val due = LocalDate.of(2026, 4, 1)
        fun told(language: String, type: TransactionType, daysAfter: Long = 1, hide: Boolean = false): NotificationText {
            val reader = Reader(language, hide, NumberFormat.DOT_COMMA)
            return NotificationTexts.plannedReminder(reader, "Rent", reader.money(80_000_000, "$", "COP"), due, type, due.plusDays(daysAfter), "seed")
        }
        assertEquals(NotificationText("¿Pagaste Rent?", "$ 800.000 · Venció ayer, regístralo si ya lo pagaste"), told("es", TransactionType.EXPENSE))
        assertEquals(NotificationText("¿Te llegó Rent?", "$ 800.000 · Se esperaba ayer, regístralo si ya lo recibiste"), told("es", TransactionType.INCOME))
        assertEquals(NotificationText("¿Hiciste Rent?", "$ 800.000 · Era para ayer, regístrala si ya la hiciste"), told("es", TransactionType.TRANSFER))
        assertEquals(NotificationText("Did you pay Rent?", "$ 800.000 · It was due yesterday, record it if you paid it"), told("en", TransactionType.EXPENSE))
        assertEquals(NotificationText("Did Rent arrive?", "$ 800.000 · It was expected yesterday, record it if you received it"), told("en", TransactionType.INCOME))
        assertEquals(NotificationText("Did you make Rent?", "$ 800.000 · It was due yesterday, record it if you made it"), told("en", TransactionType.TRANSFER))
        // One that was postponed until later says its date (BR-NOT-013), and hidden amounts stay out (BR-SET-002).
        assertEquals("Venció el 1 de abril, regístralo si ya lo pagaste", told("es", TransactionType.EXPENSE, daysAfter = 2, hide = true).body)
    }

    @Test
    fun `AC-NOT-005-03 the reminder names the streak that ends today, and says how to keep it`() {
        val day = LocalDate.of(2026, 3, 10)
        for ((language, connection) in listOf("en" to "connection", "es" to "conexión")) {
            val reader = Reader(language, false, NumberFormat.entries.first())
            val told = (0L..2L).map { NotificationTexts.usageReminder(reader, day.plusDays(it), 5) }
            assertEquals(3, told.distinct().size)
            assertTrue(told.all { "5" in it.title && connection in it.body }, "$told")
            assertEquals(told.first(), NotificationTexts.usageReminder(reader, day.plusDays(3), 5))
        }
    }

    @Test
    fun `AC-NOT-011-01 the summary of the week says what was spent, how it compares, on what and what is coming`() {
        val es = Reader("es", false, NumberFormat.DOT_COMMA)
        val en = Reader("en", false, NumberFormat.COMMA_DOT)
        fun told(reader: Reader, change: Int? = -20, category: String? = "Mercado", due: Int = 3, spent: Long = 25_000_000) =
            NotificationTexts.weeklySummary(reader, reader.money(spent, "$", "COP"), spentNothing = spent == 0L, change, category, due)
        assertEquals(NotificationText("La semana pasada gastaste $ 250.000", "20 % menos que la anterior · Donde más gastaste: Mercado · Esta semana vencen 3 pagos"), told(es))
        assertEquals(NotificationText("Last week you spent $ 250,000", "20% less than the week before · Where you spent the most: Mercado · 3 payments are due this week"), told(en))
        assertEquals("35 % más que la anterior · Donde más gastaste: Mercado · Esta semana vence 1 pago", told(es, change = 35, due = 1).body)
        assertEquals("The same as the week before · Where you spent the most: Mercado", told(en, change = 0, due = 0).body)
    }

    @Test
    fun `AC-NOT-011-02 the summary leaves out what cannot be told`() {
        val es = Reader("es", false, NumberFormat.DOT_COMMA)
        assertEquals(NotificationText("La semana pasada gastaste $ 10.000", "Donde más gastaste: Mercado"), NotificationTexts.weeklySummary(es, es.money(1_000_000, "$", "COP"), false, null, "Mercado", 0))
        assertEquals(NotificationText("Una semana sin gastos", "Esta semana vencen 2 pagos"), NotificationTexts.weeklySummary(es, es.money(0, "$", "COP"), true, -100, null, 2))
        assertEquals(NotificationText("A week without expenses", "See how you are doing in Statistics"), NotificationTexts.weeklySummary(es.copy(language = "en"), null, true, null, null, 0))
    }

    @Test
    fun `AC-NOT-011-03 with hidden amounts the summary tells neither the amount nor the percentage`() {
        val told = NotificationTexts.weeklySummary(Reader("es", true, NumberFormat.DOT_COMMA), null, false, -20, "Mercado", 3)
        assertEquals(NotificationText("Así fue tu semana", "Donde más gastaste: Mercado · Esta semana vencen 3 pagos"), told)
        assertEquals("How your week went", NotificationTexts.weeklySummary(Reader("en", true, NumberFormat.DOT_COMMA), null, false, 5, null, 0).title)
    }

    @Test
    fun `BR-SET-002 the amount of a reminder goes before what to do, and only while amounts are shown`() {
        val due = LocalDate.of(2026, 4, 10)
        val open = Reader("es", false, NumberFormat.DOT_COMMA)
        val hidden = Reader("es", true, NumberFormat.DOT_COMMA)
        fun body(reader: Reader) = NotificationTexts.plannedReminder(reader, "Arriendo", reader.money(120_000_000, "$", "COP"), due, TransactionType.EXPENSE, due).body
        assertTrue(body(open).startsWith("$ 1.200.000 · "), body(open))
        assertEquals(body(open).removePrefix("$ 1.200.000 · "), body(hidden))
        assertEquals("$ 1.200.000 · Confírmala cuando la pagues", NotificationTexts.shareReminder(open, "Arriendo", open.money(120_000_000, "$", "COP")).body)
        assertEquals("Confirm it when you pay it", NotificationTexts.shareReminder(Reader("en", true, NumberFormat.DOT_COMMA), "Rent", null).body)
    }

    @Test
    fun `AC-DBT-022-01 the reminder of a debt says who owes whom, when it is due and what is still owed`() {
        val due = LocalDate.of(2026, 4, 30)
        fun told(language: String, lent: Boolean, daysBefore: Long, seed: String = "a", hide: Boolean = false): NotificationText {
            val reader = Reader(language, hide, NumberFormat.DOT_COMMA)
            return NotificationTexts.debtReminder(reader, "Ana", reader.money(5_000_000, "$", "COP"), due, lent, due.minusDays(daysBefore), seed)
        }
        assertEquals(listOf("Tu deuda con Ana vence hoy", "Tu deuda con Ana vence mañana", "Tu deuda con Ana vence en 3 días", "Tu deuda con Ana vence en una semana"),
            listOf(0L, 1L, 3L, 7L).map { told("es", lent = false, it).title })
        assertEquals(listOf("Ana debe pagarte hoy", "Ana debe pagarte mañana"), listOf(0L, 1L).map { told("es", lent = true, it).title })
        assertEquals(listOf("Your debt with Ana is due tomorrow", "Ana is due to pay you in 3 days"), listOf(told("en", lent = false, 1).title, told("en", lent = true, 3).title))
        // Consecutive days go through the ways of saying it, and one debt is always told the same on one day.
        assertEquals(setOf("$ 50.000 · Ten el dinero listo para el 30 de abril", "$ 50.000 · Vence el 30 de abril, aún estás a tiempo"), setOf("a", "b").map { told("es", lent = false, 1, it).body }.toSet())
        assertEquals(setOf("$ 50.000 · ¿Ya te pagó? Regístralo aquí", "$ 50.000 · Recuérdaselo hoy"), setOf("a", "b").map { told("es", lent = true, 0, it).body }.toSet())
        assertEquals(told("en", lent = true, 1), told("en", lent = true, 1))
        // BR-SET-002: without the amount while amounts are hidden.
        assertEquals(told("es", lent = true, 1).body, "$ 50.000 · " + told("es", lent = true, 1, hide = true).body)
    }

    @Test
    fun `AC-DBT-022-09 an installment of a bank loan says which bank, when and how much, and the day after asks whether it was paid`() {
        val due = LocalDate.of(2026, 4, 30)
        fun told(language: String, today: LocalDate, hide: Boolean = false): NotificationText {
            val reader = Reader(language, hide, NumberFormat.DOT_COMMA)
            return NotificationTexts.installmentReminder(reader, "Banco Uno", reader.money(10_661_851, "$", "COP"), due, today, "a")
        }
        assertEquals(listOf("Tu cuota de Banco Uno vence mañana", "Tu cuota de Banco Uno vence hoy", "¿Pagaste tu cuota de Banco Uno?"), listOf(1L, 0L, -1L).map { told("es", due.minusDays(it)).title })
        assertEquals(listOf("Your Banco Uno installment is due tomorrow", "Did you pay your Banco Uno installment?"), listOf(1L, -1L).map { told("en", due.minusDays(it)).title })
        assertTrue(told("es", due.minusDays(1)).body.startsWith("$ 106.618,51 · "))
        assertEquals("$ 106.618,51 · Venció ayer, regístrala si ya la pagaste", told("es", due.plusDays(1)).body)
        // BR-SET-002: without the amount while amounts are hidden.
        assertEquals("It was due yesterday, record it if you paid it", told("en", due.plusDays(1), hide = true).body)
    }

    @Test
    fun `DEC-312 the reminders that repeat are said in another way each day, and always the same for one day`() {
        val day = LocalDate.of(2026, 4, 1)
        val due = LocalDate.of(2026, 4, 10)
        for (reader in listOf(Reader("en", false, NumberFormat.entries.first()), Reader("es", false, NumberFormat.entries.first()))) {
            val week = (0L..6L).map { NotificationTexts.usageReminder(reader, day.plusDays(it)) }
            assertEquals(7, week.distinct().size)
            assertEquals(week, (0L..6L).map { NotificationTexts.usageReminder(reader, day.plusDays(it)) })
            assertEquals(week.first(), NotificationTexts.usageReminder(reader, day.plusDays(7)))
            for (type in listOf(TransactionType.EXPENSE, TransactionType.INCOME, TransactionType.TRANSFER)) {
                for (days in listOf(0L, 3L)) {
                    val told = ('a'..'z').map { NotificationTexts.plannedReminder(reader, "Rent", null, due, type, due.minusDays(days), it.toString()) }
                    assertTrue(told.distinct().size > 1)
                    assertEquals(told, ('a'..'z').map { NotificationTexts.plannedReminder(reader, "Rent", null, due, type, due.minusDays(days), it.toString()) })
                }
            }
        }
        // Days before 1970 have a negative number and still find their text.
        assertEquals(7, (0L..6L).map { NotificationTexts.usageReminder(Reader("en", false, NumberFormat.entries.first()), LocalDate.of(1960, 1, 1).plusDays(it)) }.distinct().size)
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
