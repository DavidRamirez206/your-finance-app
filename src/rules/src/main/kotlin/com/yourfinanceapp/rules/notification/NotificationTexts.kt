package com.yourfinanceapp.rules.notification

import com.yourfinanceapp.rules.ledger.TransactionType
import com.yourfinanceapp.rules.money.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** A notification's texts in the user's language. */
data class NotificationText(val title: String, val body: String)

/**
 * How the user reads notifications: language (ADR-0013), number format, and hide amounts, which keeps
 * every amount out of the texts, the inbox included (BR-SET-002, NFR-PRIV-003).
 */
data class Reader(val language: String, val hideAmounts: Boolean, val numberFormat: NumberFormat) {
    val spanish get() = language == "es"

    /** The amount with its currency symbol, or null when amounts are hidden. */
    fun money(minor: Long, symbol: String, currency: String): String? = if (hideAmounts) null else "$symbol ${numberFormat.amount(minor, currency)}"

    fun date(date: LocalDate): String =
        if (spanish) date.format(DateTimeFormatter.ofPattern("d 'de' MMMM", Locale.forLanguageTag("es"))) else date.format(DateTimeFormatter.ofPattern("MMMM d", Locale.ENGLISH))

    /** How far [date] is from [today], as it is said: "yesterday", "today", "tomorrow", "in 3 days", or its date when it is not near. */
    fun near(date: LocalDate, today: LocalDate): String = when (val days = ChronoUnit.DAYS.between(today, date)) {
        -1L -> if (spanish) "ayer" else "yesterday"
        0L -> if (spanish) "hoy" else "today"
        1L -> if (spanish) "mañana" else "tomorrow"
        7L -> if (spanish) "en una semana" else "in a week"
        in 2..NEAR_DAYS -> if (spanish) "en $days días" else "in $days days"
        else -> if (spanish) "el ${date(date)}" else "on ${date(date)}"
    }

    private companion object {
        const val NEAR_DAYS = 30L
    }
}

/**
 * Texts of every notification, in English and Spanish (ADR-0012 follow-up). The ones that repeat are said in several
 * ways (DEC-312): which one depends only on what is told and its day, so the server and the phone say the same.
 */
object NotificationTexts {
    /** One of [ways], by [seed]: consecutive seeds go through all of them before repeating one. */
    private fun said(seed: Long, ways: List<NotificationText>): NotificationText = ways[Math.floorMod(seed, ways.size.toLong()).toInt()]

    /** BR-ACC-006: [credit] when a credit card watches its available credit, [pocketed] when the account has money in pockets, which does not count. */
    fun minimumBalance(reader: Reader, account: String, watched: String?, credit: Boolean, pocketed: Boolean = false): NotificationText = when {
        reader.spanish && credit -> NotificationText("Crédito disponible bajo", watched?.let { "$account tiene $it de crédito disponible" } ?: "$account llegó a su alerta de crédito disponible")
        reader.spanish -> NotificationText("Saldo mínimo alcanzado", watched?.let { if (pocketed) "$account tiene $it sin contar sus bolsillos" else "El saldo de $account es $it" } ?: "$account llegó a su saldo mínimo")
        credit -> NotificationText("Low available credit", watched?.let { "$account has $it of available credit" } ?: "$account reached its available credit alert")
        else -> NotificationText("Minimum balance reached", watched?.let { if (pocketed) "$account has $it without its pockets" else "The balance of $account is $it" } ?: "$account reached its minimum balance")
    }

    /** BR-ACC-007. */
    fun maximumBalance(reader: Reader, account: String, balance: String?): NotificationText =
        if (reader.spanish) {
            NotificationText("Saldo máximo alcanzado", balance?.let { "El saldo de $account es $it" } ?: "$account llegó a su saldo máximo")
        } else {
            NotificationText("Maximum balance reached", balance?.let { "The balance of $account is $it" } ?: "$account reached its maximum balance")
        }

    /** FR-DBT-008: [lent] when the user lent the money; [amount] is null while amounts are hidden. */
    fun overdueDebt(reader: Reader, person: String, amount: String?, dueDate: LocalDate, lent: Boolean): NotificationText {
        val day = reader.date(dueDate)
        val sum = amount?.let { " $it" } ?: ""
        return if (reader.spanish) {
            NotificationText("Deuda vencida", if (lent) "$person debía pagarte$sum el $day" else "Debías pagarle$sum a $person el $day")
        } else {
            NotificationText("Overdue debt", if (lent) "$person was due to pay you$sum on $day" else "You were due to pay $person$sum on $day")
        }
    }

    /**
     * FR-DBT-022: a debt due on [dueDate], told on [today], that day or before it; [lent] when the user lent the money, and
     * [amount] is null while amounts are hidden. [seed], the debt, and the day change how it is said (DEC-312).
     */
    fun debtReminder(reader: Reader, person: String, amount: String?, dueDate: LocalDate, lent: Boolean, today: LocalDate, seed: String = ""): NotificationText {
        val near = reader.near(dueDate, today)
        val es = reader.spanish
        if (!lent) return NotificationText(if (es) "Tu deuda con $person vence $near" else "Your debt with $person is due $near", toPay(reader, amount, dueDate, today, seed))
        val day = reader.date(dueDate)
        val hints = when {
            dueDate == today -> if (es) listOf("¿Ya te pagó? Regístralo aquí", "Recuérdaselo hoy") else listOf("Already paid you? Record it here", "Remind them today")
            else -> if (es) listOf("Recuérdaselo antes del $day", "Quedó en pagarte el $day") else listOf("Remind them before $day", "They agreed to pay you on $day")
        }
        return NotificationText(if (es) "$person debe pagarte $near" else "$person is due to pay you $near", said(amount, hints, today, seed))
    }

    /**
     * FR-DBT-022: an installment of a loan from [bank] is due on [dueDate], told on [today]; after its date it asks whether it was
     * paid, as a planned payment does (DEC-318). [amount] is null while amounts are hidden; [seed], the installment, and the day
     * change how it is said (DEC-312).
     */
    fun installmentReminder(reader: Reader, bank: String, amount: String?, dueDate: LocalDate, today: LocalDate, seed: String = ""): NotificationText {
        val near = reader.near(dueDate, today)
        val es = reader.spanish
        if (dueDate < today) return NotificationText(
            if (es) "¿Pagaste tu cuota de $bank?" else "Did you pay your $bank installment?",
            listOfNotNull(amount, if (es) "Venció $near, regístrala si ya la pagaste" else "It was due $near, record it if you paid it").joinToString(" · "),
        )
        return NotificationText(if (es) "Tu cuota de $bank vence $near" else "Your $bank installment is due $near", toPay(reader, amount, dueDate, today, seed))
    }

    /** What the user has to pay of a debt on [dueDate], and what to do about it. */
    private fun toPay(reader: Reader, amount: String?, dueDate: LocalDate, today: LocalDate, seed: String): String {
        val day = reader.date(dueDate)
        val es = reader.spanish
        val hints = when {
            dueDate == today -> if (es) listOf("¿Ya la pagaste? Regístralo aquí", "Págala hoy y regístralo aquí") else listOf("Already paid it? Record it here", "Pay it today and record it here")
            else -> if (es) listOf("Ten el dinero listo para el $day", "Vence el $day, aún estás a tiempo") else listOf("Have the money ready for $day", "It is due on $day, there is still time")
        }
        return said(amount, hints, today, seed)
    }

    /** DEC-312: [amount], null while amounts are hidden, and one of [hints]: another each day, and always the same for one day and one [seed]. */
    private fun said(amount: String?, hints: List<String>, today: LocalDate, seed: String): String =
        listOfNotNull(amount, hints[Math.floorMod(today.toEpochDay() + seed.hashCode(), hints.size.toLong()).toInt()]).joinToString(" · ")

    /** FR-WAR-003: a warranty expires on [expiry], told on [today]; [product] is null for an expense without product or note. */
    fun warrantyReminder(reader: Reader, product: String?, expiry: LocalDate, today: LocalDate): NotificationText {
        val near = reader.near(expiry, today)
        val day = reader.date(expiry)
        return if (reader.spanish) {
            val until = if (near.endsWith(day)) "" else ", hasta el $day"
            NotificationText(product?.let { "La garantía de $it vence $near" } ?: "Una garantía vence $near", "Si algo falla, reclama antes de que termine$until")
        } else {
            val until = if (near.endsWith(day)) "" else ", until $day"
            NotificationText(product?.let { "The warranty of $it expires $near" } ?: "A warranty expires $near", "If something fails, claim it before it ends$until")
        }
    }

    /** FR-NOT-006: another member recorded a transaction in a joint account. */
    fun jointAccountTransaction(reader: Reader, member: String, account: String): NotificationText =
        if (reader.spanish) NotificationText("Movimiento en $account", "$member registró un movimiento en $account")
        else NotificationText("Transaction in $account", "$member recorded a transaction in $account")

    /** DEC-254: [member] recorded an income in the joint account [account]; [amount] is null when the reader hides amounts. */
    fun jointAccountIncome(reader: Reader, member: String, amount: String?, account: String): NotificationText =
        if (reader.spanish) NotificationText("Ingreso en $account", if (amount != null) "$member registró un ingreso de $amount en $account" else "$member registró un ingreso en $account")
        else NotificationText("Income in $account", if (amount != null) "$member recorded an income of $amount in $account" else "$member recorded an income in $account")

    /**
     * BR-ACC-019: [member] spent ([spent]) or withdrew money from the joint account [account]; [amount] is
     * null when the reader hides amounts.
     */
    fun jointAccountOutflow(reader: Reader, member: String, amount: String?, account: String, spent: Boolean): NotificationText = when {
        reader.spanish && spent -> NotificationText("Gasto en $account", if (amount != null) "$member gastó $amount de $account" else "$member registró un gasto en $account")
        reader.spanish -> NotificationText("Retiro de $account", if (amount != null) "$member retiró $amount de $account" else "$member retiró dinero de $account")
        spent -> NotificationText("Expense in $account", if (amount != null) "$member spent $amount from $account" else "$member recorded an expense in $account")
        else -> NotificationText("Withdrawal from $account", if (amount != null) "$member withdrew $amount from $account" else "$member withdrew money from $account")
    }

    /** FR-SHR-001: [person] invited the user to [thing], a shared thing of [kind]. */
    fun invitationReceived(reader: Reader, person: String, kind: String, thing: String): NotificationText =
        if (reader.spanish) {
            NotificationText("Invitación", "$person te invitó a ${KIND_ES[kind] ?: "compartir"} $thing")
        } else {
            NotificationText("Invitation", "$person invited you to ${KIND_EN[kind] ?: "share"} $thing")
        }

    /** FR-SHR-002: [person] accepted the invitation to [thing]. */
    fun invitationAccepted(reader: Reader, person: String, thing: String): NotificationText =
        if (reader.spanish) NotificationText("Nuevo miembro", "$person se unió a $thing") else NotificationText("New member", "$person joined $thing")

    /** BR-SHP-004: [person] changed items of the shopping list [list]; grouped per 10 minutes. */
    fun listItemsChanged(reader: Reader, person: String, list: String): NotificationText =
        if (reader.spanish) NotificationText("Lista actualizada", "$person cambió productos de $list")
        else NotificationText("List updated", "$person changed items of $list")

    /**
     * BR-SHP-003, FR-ACC-021: the owner deleted [thing], a shared thing of [kind]; [person] is null when the
     * owner is no longer known.
     */
    fun thingDeleted(reader: Reader, person: String?, kind: String, thing: String): NotificationText {
        val named = if (reader.spanish) "${KIND_ES[kind] ?: ""} $thing".trim() else "${KIND_EN[kind] ?: ""} $thing".trim()
        return when {
            reader.spanish && person != null -> NotificationText("Eliminado", "$person eliminó $named")
            reader.spanish -> NotificationText("Eliminado", "Se eliminó $named")
            person != null -> NotificationText("Deleted", "$person deleted $named")
            else -> NotificationText("Deleted", "$named was deleted".replaceFirstChar { it.uppercase() })
        }
    }

    /** FR-SHR-003, BR-SHP-004: [person] left [thing]. */
    fun memberLeft(reader: Reader, person: String, thing: String): NotificationText =
        if (reader.spanish) NotificationText("Un miembro salió", "$person salió de $thing") else NotificationText("A member left", "$person left $thing")

    /** FR-SHR-003, BR-SHP-004: the owner removed the user from [thing], a shared thing of [kind]. */
    fun accessRemoved(reader: Reader, kind: String, thing: String): NotificationText =
        if (reader.spanish) {
            NotificationText("Ya no eres miembro", "Ya no tienes acceso a ${KIND_ES[kind] ?: ""} $thing".replace("  ", " "))
        } else {
            NotificationText("You are no longer a member", "You no longer have access to ${KIND_EN[kind] ?: ""} $thing".replace("  ", " "))
        }

    /** FR-GRP-006: [payer] asks the reader for their share of an expense in [group]; [amount] is null when amounts are hidden. */
    fun splitProposed(reader: Reader, payer: String, amount: String?, group: String?): NotificationText = when {
        reader.spanish && amount != null -> NotificationText(inGroup("Gasto dividido", " en ", group), "$payer te pide $amount de un gasto compartido")
        reader.spanish -> NotificationText(inGroup("Gasto dividido", " en ", group), "$payer te pide tu parte de un gasto compartido")
        amount != null -> NotificationText(inGroup("Split expense", " in ", group), "$payer asks you for $amount of a shared expense")
        else -> NotificationText(inGroup("Split expense", " in ", group), "$payer asks you for your share of a shared expense")
    }

    /** DEC-209: a split with friends outside any group names no group. */
    private fun inGroup(title: String, joiner: String, group: String?) = if (group == null) title else "$title$joiner$group"

    /** FR-GRP-006: [member] accepted or declined their share of the reader's split in [group]. */
    fun splitAnswered(reader: Reader, member: String, accepted: Boolean, group: String?): NotificationText = when {
        reader.spanish && accepted -> NotificationText(inGroup("Parte aceptada", " en ", group), "$member aceptó su parte del gasto")
        reader.spanish -> NotificationText(inGroup("Parte rechazada", " en ", group), "$member rechazó su parte del gasto")
        accepted -> NotificationText(inGroup("Share accepted", " in ", group), "$member accepted their share of the expense")
        else -> NotificationText(inGroup("Share declined", " in ", group), "$member declined their share of the expense")
    }

    /** DEC-138: [payer] cancelled the split that asked the reader for a share in [group]. */
    fun splitCancelled(reader: Reader, payer: String, group: String?): NotificationText =
        if (reader.spanish) NotificationText(inGroup("División cancelada", " en ", group), "$payer canceló la división del gasto; ya no debes tu parte")
        else NotificationText(inGroup("Split cancelled", " in ", group), "$payer cancelled the split of the expense; you no longer owe your share")

    /** DEC-139: [member] is no longer in [group], so the share the reader asked them for was cancelled. */
    fun shareCancelled(reader: Reader, member: String, group: String): NotificationText =
        if (reader.spanish) NotificationText("Parte cancelada en $group", "$member ya no está en el grupo; la parte que le pediste se canceló")
        else NotificationText("Share cancelled in $group", "$member is no longer in the group; the share you asked them for was cancelled")

    /** FR-GOL-006: the goal [goal] reached its target. */
    fun goalReached(reader: Reader, goal: String): NotificationText =
        if (reader.spanish) NotificationText("Meta alcanzada", "Alcanzaste tu meta $goal") else NotificationText("Goal reached", "You reached your goal $goal")

    /** BR-GOL-010: the goal [goal] has half of its target. */
    fun goalHalfway(reader: Reader, goal: String): NotificationText =
        if (reader.spanish) NotificationText("Vas por la mitad", "Ya tienes la mitad de tu meta $goal") else NotificationText("Halfway there", "You already have half of your goal $goal")

    /**
     * FR-DBT-010 to FR-DBT-013: what [person] did in a linked debt with the reader; [amount] is null when the
     * reader hides amounts or there is none.
     */
    fun linkedDebt(reader: Reader, person: String, what: String, amount: String?): NotificationText {
        val sum = amount?.let { " ($it)" }.orEmpty()
        return if (reader.spanish) {
            when (what) {
                "offered" -> NotificationText("Deuda para aceptar", "$person te prestó dinero$sum. Acéptalo o recházalo")
                "accepted" -> NotificationText("Deuda aceptada", "$person aceptó la deuda$sum")
                "declined" -> NotificationText("Deuda rechazada", "$person rechazó la deuda; se eliminó con su movimiento")
                "declined_kept" -> NotificationText("Deuda rechazada", "$person rechazó la deuda; la conservas como deuda normal, sin vínculo")
                "repaid" -> NotificationText("Abono para confirmar", "$person registró un abono$sum. Confírmalo o recházalo")
                "collected" -> NotificationText("Abono para confirmar", "$person registró que le pagaste$sum. Confírmalo o recházalo")
                "confirmed" -> NotificationText("Abono confirmado", "$person confirmó el abono$sum")
                "rejected" -> NotificationText("Abono rechazado", "$person rechazó el abono; se eliminó su movimiento")
                "rejected_kept" -> NotificationText("Abono rechazado", "$person rechazó el abono; quedó como un movimiento tuyo sin categoría. Corrígelo")
                "proposed" -> NotificationText("Cambio propuesto", "$person propone un cambio en la deuda")
                "change_accepted" -> NotificationText("Cambio aceptado", "$person aceptó el cambio de la deuda")
                else -> NotificationText("Cambio rechazado", "$person rechazó el cambio de la deuda")
            }
        } else {
            when (what) {
                "offered" -> NotificationText("Debt to accept", "$person lent you money$sum. Accept or decline it")
                "accepted" -> NotificationText("Debt accepted", "$person accepted the debt$sum")
                "declined" -> NotificationText("Debt declined", "$person declined the debt; it was deleted with its movement")
                "declined_kept" -> NotificationText("Debt declined", "$person declined the debt; you keep it as an ordinary debt, unlinked")
                "repaid" -> NotificationText("Repayment to confirm", "$person recorded a repayment$sum. Confirm or reject it")
                "collected" -> NotificationText("Repayment to confirm", "$person recorded that you paid them$sum. Confirm or reject it")
                "confirmed" -> NotificationText("Repayment confirmed", "$person confirmed the repayment$sum")
                "rejected" -> NotificationText("Repayment rejected", "$person rejected the repayment; its movement was deleted")
                "rejected_kept" -> NotificationText("Repayment rejected", "$person rejected the repayment; it stayed as a transaction of yours without a category. Correct it")
                "proposed" -> NotificationText("Change proposed", "$person proposes a change to the debt")
                "change_accepted" -> NotificationText("Change accepted", "$person accepted the change to the debt")
                else -> NotificationText("Change declined", "$person declined the change to the debt")
            }
        }
    }

    /** BR-GOL-006: [owner] changed the shared goal [goal]. */
    fun sharedGoalChanged(reader: Reader, owner: String, goal: String): NotificationText =
        if (reader.spanish) NotificationText("Meta compartida actualizada", "$owner cambió la meta $goal")
        else NotificationText("Shared goal updated", "$owner changed the goal $goal")

    /** BR-PLN-017: the owner created, changed or deleted the shared fixed expense [plan]. */
    fun sharedPlanChanged(reader: Reader, owner: String, plan: String): NotificationText =
        if (reader.spanish) NotificationText("Gasto fijo compartido actualizado", "$owner cambió el gasto fijo $plan")
        else NotificationText("Shared fixed expense updated", "$owner changed the fixed expense $plan")

    /**
     * DEC-148: [plan] passed to [owner], or to the reader when [owner] is null; [chooseCategory] when the
     * reader is the new owner and must choose its category.
     */
    fun sharedPlanHandedOver(reader: Reader, plan: String, owner: String?, chooseCategory: Boolean): NotificationText {
        val spanish = reader.spanish
        val body = when {
            owner != null -> if (spanish) "El gasto fijo $plan ahora es de $owner" else "The fixed expense $plan is now $owner's"
            chooseCategory -> if (spanish) "El gasto fijo $plan ahora es tuyo. Elige su categoría" else "The fixed expense $plan is now yours. Choose its category"
            else -> if (spanish) "El gasto fijo $plan ahora es tuyo" else "The fixed expense $plan is now yours"
        }
        return NotificationText(if (spanish) "Gasto fijo compartido con nuevo dueño" else "Shared fixed expense with a new owner", body)
    }

    /** FR-PLN-010, DEC-144: the reader's share of [plan], which is reminded on the day it is due; [amount] is null while amounts are hidden. */
    fun shareReminder(reader: Reader, plan: String, amount: String?): NotificationText =
        if (reader.spanish) NotificationText("Tu parte de $plan vence hoy", listOfNotNull(amount, "Confírmala cuando la pagues").joinToString(" · "))
        else NotificationText("Your share of $plan is due today", listOfNotNull(amount, "Confirm it when you pay it").joinToString(" · "))

    /** FR-BUD-006, FR-BUD-007: the budget [budget] is exceeded, or will be at the current pace. */
    fun budgetAlert(reader: Reader, budget: String, exceeded: Boolean): NotificationText = when {
        reader.spanish && exceeded -> NotificationText("Presupuesto superado", "Superaste el presupuesto $budget")
        reader.spanish -> NotificationText("Presupuesto en riesgo", "Al ritmo actual, superarás el presupuesto $budget")
        exceeded -> NotificationText("Budget exceeded", "You exceeded the budget $budget")
        else -> NotificationText("Budget at risk", "At this pace, you will exceed the budget $budget")
    }

    /** FR-GRP-005, BR-BUD-007, BR-BUD-008: the group budget [budget] of [group] is exceeded or at risk. */
    fun groupBudgetAlert(reader: Reader, budget: String, group: String, exceeded: Boolean): NotificationText = when {
        reader.spanish && exceeded -> NotificationText("Presupuesto superado", "El presupuesto $budget del grupo $group se superó")
        reader.spanish -> NotificationText("Presupuesto en riesgo", "Al ritmo actual, el presupuesto $budget del grupo $group se superará")
        exceeded -> NotificationText("Budget exceeded", "The budget $budget of the group $group was exceeded")
        else -> NotificationText("Budget at risk", "At this pace, the budget $budget of the group $group will be exceeded")
    }

    private val KIND_EN = mapOf(
        "list" to "the shopping list", "group" to "the group", "account" to "the joint account",
        "goal" to "the shared goal", "shared_plan" to "the shared fixed expense", "challenge" to "the savings challenge",
    )
    private val KIND_ES = mapOf(
        "list" to "la lista de compras", "group" to "el grupo", "account" to "la cuenta conjunta",
        "goal" to "la meta compartida", "shared_plan" to "el gasto fijo compartido", "challenge" to "el reto de ahorro",
    )

    /**
     * FR-GOL-011: the challenge [challenge] ended. The reader [won] (sharing the first place when [shared]), or
     * [winner] won; null when the winner is not someone the reader knows, or the first place is shared.
     */
    fun challengeClosed(reader: Reader, challenge: String, won: Boolean, shared: Boolean, winner: String?): NotificationText = when {
        reader.spanish && won && shared -> NotificationText("Reto terminado", "Compartes el primer lugar del reto $challenge")
        reader.spanish && won -> NotificationText("Reto terminado", "Ganaste el reto $challenge")
        reader.spanish && winner != null -> NotificationText("Reto terminado", "$winner ganó el reto $challenge")
        reader.spanish -> NotificationText("Reto terminado", "Terminó el reto $challenge")
        won && shared -> NotificationText("Challenge ended", "You share first place in the challenge $challenge")
        won -> NotificationText("Challenge ended", "You won the challenge $challenge")
        winner != null -> NotificationText("Challenge ended", "$winner won the challenge $challenge")
        else -> NotificationText("Challenge ended", "The challenge $challenge ended")
    }

    /** FR-GOL-010: the creator cancelled the challenge [challenge]. */
    fun challengeCancelled(reader: Reader, challenge: String): NotificationText =
        if (reader.spanish) NotificationText("Reto cancelado", "Se canceló el reto $challenge") else NotificationText("Challenge cancelled", "The challenge $challenge was cancelled")

    /** BR-SOC-003: a friend request arrived from [person]. */
    fun friendRequestReceived(reader: Reader, person: String): NotificationText =
        if (reader.spanish) NotificationText("Solicitud de amistad", "$person quiere ser tu amigo") else NotificationText("Friend request", "$person wants to be your friend")

    /** BR-SOC-003: [person] accepted the user's friend request. */
    fun friendRequestAccepted(reader: Reader, person: String): NotificationText =
        if (reader.spanish) NotificationText("Nuevo amigo", "$person aceptó tu solicitud de amistad") else NotificationText("New friend", "$person accepted your friend request")

    /**
     * FR-NOT-005: nothing was recorded on [day]; each day it is said in another way (DEC-312). A [streak] that ends that
     * day unless it counts is named instead ([UsageReminder.streakAtRisk], DEC-318).
     */
    fun usageReminder(reader: Reader, day: LocalDate, streak: Int? = null): NotificationText = said(
        day.toEpochDay(),
        if (streak != null) streakAtRisk(reader, streak) else if (reader.spanish) {
            listOf(
                NotificationText("Registra tu día", "Hoy no has registrado ningún movimiento"),
                NotificationText("¿En qué se fue el dinero hoy?", "Anota tus gastos, te toma un minuto"),
                NotificationText("Tu día sigue en blanco", "Registra lo que gastaste o recibiste hoy"),
                NotificationText("¿Compraste algo hoy?", "Anótalo ahora, mañana cuesta más acordarse"),
                NotificationText("Cierra tu día", "Lo que anotas hoy no te sorprende a fin de mes"),
                NotificationText("¿Un café, un bus, un almuerzo?", "Los gastos pequeños también cuentan, anótalos"),
                NotificationText("Tus cuentas al día", "Registra lo de hoy y tu saldo será el real"),
            )
        } else {
            listOf(
                NotificationText("Record your day", "You have not recorded any transaction today"),
                NotificationText("Where did the money go today?", "Write down your expenses, it takes a minute"),
                NotificationText("Your day is still blank", "Record what you spent or received today"),
                NotificationText("Did you buy anything today?", "Write it down now, tomorrow it is harder to remember"),
                NotificationText("Close your day", "What you record today will not surprise you this month"),
                NotificationText("A coffee, a bus, a lunch?", "Small expenses count too, write them down"),
                NotificationText("Your accounts up to date", "Record today and your balance will be the real one"),
            )
        },
    )

    /** DEC-158: only entering the app with a connection keeps a streak. */
    private fun streakAtRisk(reader: Reader, days: Int): List<NotificationText> =
        if (reader.spanish) {
            listOf(
                NotificationText("Tu racha de $days días termina hoy", "Entra con conexión antes de medianoche y anota lo de hoy"),
                NotificationText("No pierdas tus $days días seguidos", "Abre la app con conexión y registra tu día"),
                NotificationText("$days días seguidos, ¿sumamos otro?", "Tu racha sigue si entras hoy con conexión"),
            )
        } else {
            listOf(
                NotificationText("Your $days-day streak ends today", "Open the app with a connection before midnight and record today"),
                NotificationText("Do not lose your $days days in a row", "Open the app with a connection and record your day"),
                NotificationText("$days days in a row, one more?", "Your streak goes on if you come in today with a connection"),
            )
        }

    /**
     * FR-NOT-011, BR-NOT-012: how the week that ended went. [spent] is null while amounts are hidden, and [spentNothing]
     * when there were only incomes; [change] is how much more, or less when negative, was spent than the week before, in
     * percent; [category] has the most expenses; [due] payments are due in the week that starts.
     */
    fun weeklySummary(reader: Reader, spent: String?, spentNothing: Boolean, change: Int?, category: String?, due: Int): NotificationText {
        val es = reader.spanish
        val title = when {
            spentNothing -> if (es) "Una semana sin gastos" else "A week without expenses"
            spent == null -> if (es) "Así fue tu semana" else "How your week went"
            else -> if (es) "La semana pasada gastaste $spent" else "Last week you spent $spent"
        }
        val compared = change?.takeUnless { reader.hideAmounts || spentNothing }?.let {
            when {
                it == 0 -> if (es) "Igual que la anterior" else "The same as the week before"
                it > 0 -> if (es) "$it % más que la anterior" else "$it% more than the week before"
                else -> if (es) "${-it} % menos que la anterior" else "${-it}% less than the week before"
            }
        }
        val most = category?.let { if (es) "Donde más gastaste: $it" else "Where you spent the most: $it" }
        val coming = when (due) {
            0 -> null
            1 -> if (es) "Esta semana vence 1 pago" else "1 payment is due this week"
            else -> if (es) "Esta semana vencen $due pagos" else "$due payments are due this week"
        }
        val body = listOfNotNull(compared, most, coming).joinToString(" · ")
        return NotificationText(title, body.ifEmpty { if (es) "Mira cómo vas en Estadísticas" else "See how you are doing in Statistics" })
    }

    /** DEC-318: [name] was for [dueDate], before [today], and nobody said whether it was paid. */
    private fun lateReminder(reader: Reader, name: String, amount: String?, dueDate: LocalDate, type: TransactionType, today: LocalDate): NotificationText {
        val near = reader.near(dueDate, today)
        val es = reader.spanish
        val (title, hint) = when (type) {
            TransactionType.INCOME ->
                if (es) "¿Te llegó $name?" to "Se esperaba $near, regístralo si ya lo recibiste" else "Did $name arrive?" to "It was expected $near, record it if you received it"
            TransactionType.TRANSFER ->
                if (es) "¿Hiciste $name?" to "Era para $near, regístrala si ya la hiciste" else "Did you make $name?" to "It was due $near, record it if you made it"
            else ->
                if (es) "¿Pagaste $name?" to "Venció $near, regístralo si ya lo pagaste" else "Did you pay $name?" to "It was due $near, record it if you paid it"
        }
        return NotificationText(title, listOfNotNull(amount, hint).joinToString(" · "))
    }

    /**
     * FR-PLN-006: a payment is due, or a planned income or transfer is expected, on [dueDate], told on [today]; [amount]
     * is null while amounts are hidden. [seed] tells apart the reminders of one day, which are said in other ways (DEC-312).
     * After its date it asks whether it was paid (DEC-318).
     */
    fun plannedReminder(reader: Reader, name: String, amount: String?, dueDate: LocalDate, type: TransactionType, today: LocalDate, seed: String = ""): NotificationText {
        if (dueDate < today) return lateReminder(reader, name, amount, dueDate, type, today)
        val near = reader.near(dueDate, today)
        val day = reader.date(dueDate)
        val dueToday = dueDate == today
        val es = reader.spanish
        val title = when (type) {
            TransactionType.INCOME -> if (es) "$name llega $near" else "$name is expected $near"
            TransactionType.TRANSFER -> if (es) "$name es $near" else "$name is planned $near"
            else -> if (es) "$name vence $near" else "$name is due $near"
        }
        val hints = when (type) {
            TransactionType.INCOME -> when {
                dueToday && es -> listOf("¿Ya te llegó? Regístralo aquí", "Regístralo cuando llegue")
                dueToday -> listOf("Did it arrive? Record it here", "Record it when it arrives")
                es -> listOf("Previsto para el $day", "Cuenta con él desde el $day")
                else -> listOf("Expected on $day", "Count on it from $day")
            }
            TransactionType.TRANSFER -> when {
                dueToday && es -> listOf("Hazla hoy y regístrala aquí", "¿Ya la hiciste? Regístrala aquí")
                dueToday -> listOf("Make it today and record it here", "Already made it? Record it here")
                es -> listOf("Prevista para el $day", "Ten el dinero listo para el $day")
                else -> listOf("Planned for $day", "Have the money ready for $day")
            }
            else -> when {
                dueToday && es -> listOf("¿Ya lo pagaste? Regístralo aquí", "Que no se te pase hoy", "Págalo hoy y regístralo aquí")
                dueToday -> listOf("Already paid it? Record it here", "Do not let it slip today", "Pay it today and record it here")
                es -> listOf("Ten el dinero listo para el $day", "Vence el $day, aún estás a tiempo", "Se paga el $day")
                else -> listOf("Have the money ready for $day", "It is due on $day, there is still time", "It is paid on $day")
            }
        }
        return NotificationText(title, said(amount, hints, today, seed))
    }
}
