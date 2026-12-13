package com.yourfinanceapp.backend.warranties

import com.yourfinanceapp.backend.notifications.application.RemindersJob
import com.yourfinanceapp.backend.support.CommandAnswer
import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestUser
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.springframework.beans.factory.annotation.Autowired

/** Warranty reminders (FR-WAR-003, BR-WAR-003, DEC-152), sent by the hourly job at the user's chosen time. */
class WarrantiesIT : IntegrationTest() {
    @Autowired private lateinit var reminders: RemindersJob

    private fun ok(answer: CommandAnswer): CommandAnswer = answer.also { assertEquals("accepted", it.outcome, it.body.toString()) }

    private fun wallet(user: TestUser, at: Instant): UUID = UUID.randomUUID().also { id ->
        ok(command(user, "CreateAccount", mapOf("id" to id, "name" to "Wallet ${id.toString().take(8)}", "description" to "Wallet", "type" to "cash", "currency" to "COP", "color" to "#2E7D32", "initialBalanceMinor" to 900_000_000), recordedAt = at))
    }

    private fun payload(user: TestUser, id: UUID, wallet: UUID, months: Int?, product: String? = null, note: String? = "Blender"): Map<String, Any?> {
        val category = asUser(user) { it.sql("select id from app.category where default_key = 'food_drinks_restaurant'").query(UUID::class.java).single() }
        return mapOf(
            "id" to id, "type" to "expense", "amountMinor" to 30_000_000, "accountId" to wallet, "categoryId" to category, "paymentMethod" to "cash",
            "note" to note, "warrantyMonths" to months, "warrantyProduct" to product,
        )
    }

    /** An expense with a warranty, recorded at [at] (Bogotá is UTC−5). */
    private fun bought(user: TestUser, at: Instant, months: Int, product: String? = null): Pair<UUID, UUID> {
        val wallet = wallet(user, at.minusSeconds(60))
        val id = UUID.randomUUID()
        ok(command(user, "RecordTransaction", payload(user, id, wallet, months, product), recordedAt = at))
        return id to wallet
    }

    private fun inbox(user: TestUser): List<String> =
        asUser(user) { it.sql("select body from app.notification where type = 'warranties' order by created_at").query(String::class.java).list() }

    @Test
    fun `AC-WAR-003-01 a warranty expiring on 30 June is reminded once on 31 May at the chosen time`() {
        val user = registerUser()
        bought(user, Instant.parse("2026-03-30T17:00:00Z"), 3, "Blender Pro")
        reminders.run(Instant.parse("2026-05-30T14:00:00Z"))
        // 08:00 in Bogotá on 31 May: before the time chosen for warranties (09:00).
        reminders.run(Instant.parse("2026-05-31T13:00:00Z"))
        assertEquals(emptyList(), inbox(user))
        reminders.run(Instant.parse("2026-05-31T14:00:00Z"))
        reminders.run(Instant.parse("2026-05-31T15:00:00Z"))
        reminders.run(Instant.parse("2026-06-01T14:00:00Z"))
        assertEquals(listOf("The warranty of Blender Pro expires on June 30"), inbox(user))
    }

    @Test
    fun `AC-WAR-003-02 a short warranty saved after the chosen time waits for the next day`() {
        val user = registerUser()
        // Bought on 25 February with one month: it expires on 25 March. Saved on 10 March at 15:00 Bogotá time.
        val (id, _) = bought(user, Instant.parse("2026-03-10T20:00:00Z"), 1)
        asUser(user) { it.sql("update app.transaction set recorded_at = '2026-02-25T20:00:00Z' where id = ?").param(id).update() }
        reminders.run(Instant.parse("2026-03-10T21:00:00Z"))
        assertEquals(emptyList(), inbox(user))
        reminders.run(Instant.parse("2026-03-11T14:00:00Z"))
        assertEquals(listOf("The warranty of Blender expires on March 25"), inbox(user))
    }

    @Test
    fun `BR-WAR-003 an expired, deleted or turned-off warranty is not reminded, and new months set it up again`() {
        val user = registerUser()
        bought(user, Instant.parse("2025-01-10T17:00:00Z"), 1)
        val (gone, _) = bought(user, Instant.parse("2026-03-01T17:00:00Z"), 1)
        ok(command(user, "DeleteTransaction", mapOf("id" to gone), recordedAt = Instant.parse("2026-03-01T17:05:00Z")))
        reminders.run(Instant.parse("2026-03-20T14:00:00Z"))
        assertEquals(emptyList(), inbox(user))
        // The type off: the reminder is over without a notification.
        val other = registerUser()
        ok(command(other, "UpdateNotificationPreferences", mapOf("preferences" to mapOf("warranties" to false))))
        val (id, wallet) = bought(other, Instant.parse("2026-03-01T17:00:00Z"), 1)
        reminders.run(Instant.parse("2026-03-20T14:00:00Z"))
        assertEquals(emptyList(), inbox(other))
        assertTrue(asUser(other) { it.sql("select warranty_reminder_sent from app.transaction where id = ?").param(id).query(Boolean::class.java).single() })
        // FR-WAR-003: a new period sets the reminder up again; removing the warranty clears it.
        ok(command(other, "EditTransaction", payload(other, id, wallet, 12), recordedAt = Instant.parse("2026-03-01T17:10:00Z")))
        assertEquals(false, asUser(other) { it.sql("select warranty_reminder_sent from app.transaction where id = ?").param(id).query(Boolean::class.java).single() })
        ok(command(other, "EditTransaction", payload(other, id, wallet, null), recordedAt = Instant.parse("2026-03-01T17:11:00Z")))
        assertEquals(null, asUser(other) { it.sql("select warranty_set_at from app.transaction where id = ?").param(id).query(java.sql.Timestamp::class.java).optional().orElse(null) })
    }

    @Test
    fun `DEC-204 the user chooses up to three reminders, each equal to or fewer days than the one before`() {
        val user = registerUser()
        fun rule(days: List<Int>) = command(user, "UpdateNotificationPreferences", mapOf("reminderDays" to mapOf("warranties" to days))).ruleId
        assertEquals("BR-WAR-003", rule(listOf(3, 15)))
        assertEquals("BR-WAR-003", rule(listOf(30, 20, 10, 5)))
        assertEquals("BR-NOT-001", command(user, "UpdateNotificationPreferences", mapOf("reminderDays" to mapOf("planned_payments" to listOf(3)))).ruleId)
        ok(command(user, "UpdateNotificationPreferences", mapOf("reminderDays" to mapOf("warranties" to listOf(30, 15, 3)))))
        // Expires on 30 June: reminded on 31 May, 15 June and 27 June, once each.
        bought(user, Instant.parse("2026-03-30T17:00:00Z"), 3, "Blender Pro")
        listOf("2026-05-31", "2026-06-01", "2026-06-15", "2026-06-16", "2026-06-27", "2026-06-29").forEach { reminders.run(Instant.parse("${it}T14:00:00Z")) }
        assertEquals(3, inbox(user).size)
    }

    @Test
    fun `FR-WAR-003 a warranty without product or note is reminded without a name`() {
        val user = registerUser()
        val wallet = wallet(user, Instant.parse("2026-03-30T16:00:00Z"))
        ok(command(user, "RecordTransaction", payload(user, UUID.randomUUID(), wallet, 3, note = null), recordedAt = Instant.parse("2026-03-30T17:00:00Z")))
        reminders.run(Instant.parse("2026-05-31T14:00:00Z"))
        assertEquals(listOf("A warranty expires on June 30"), inbox(user))
    }
}
