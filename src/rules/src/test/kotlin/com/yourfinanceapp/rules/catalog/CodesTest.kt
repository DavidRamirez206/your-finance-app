package com.yourfinanceapp.rules.catalog

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.RuleViolationException
import com.yourfinanceapp.rules.auth.ProfileIcons
import com.yourfinanceapp.rules.budget.BudgetPeriod
import com.yourfinanceapp.rules.color.TextOnColor
import com.yourfinanceapp.rules.debt.DebtAction
import com.yourfinanceapp.rules.debt.DebtKind
import com.yourfinanceapp.rules.debt.DebtSource
import com.yourfinanceapp.rules.debt.DebtState
import com.yourfinanceapp.rules.debt.DebtStatus
import com.yourfinanceapp.rules.debt.Debts
import com.yourfinanceapp.rules.getOrThrow
import com.yourfinanceapp.rules.goal.Goals
import com.yourfinanceapp.rules.icon.IconCatalog
import com.yourfinanceapp.rules.interest.PlanIds
import com.yourfinanceapp.rules.ledger.AccountType
import com.yourfinanceapp.rules.ledger.PaymentMethod
import com.yourfinanceapp.rules.ledger.TransactionOrigin
import com.yourfinanceapp.rules.ledger.TransactionType
import com.yourfinanceapp.rules.money.NumberFormat
import com.yourfinanceapp.rules.notification.AlertKind
import com.yourfinanceapp.rules.notification.NotificationType
import com.yourfinanceapp.rules.notification.ReminderOffset
import com.yourfinanceapp.rules.settings.AppearanceMode
import com.yourfinanceapp.rules.settings.SeriesColors
import com.yourfinanceapp.rules.settings.Theme
import com.yourfinanceapp.rules.sharing.ShareKind
import com.yourfinanceapp.rules.social.ReportReason
import com.yourfinanceapp.rules.statistics.Nature
import com.yourfinanceapp.rules.statistics.OccurrenceState
import com.yourfinanceapp.rules.tag.TagReferences
import com.yourfinanceapp.rules.time.PeriodOption
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The codes stored in the database and sent between app and server: each one reads back as the value it
 * was written from, and a code nobody wrote is never read as some value.
 */
class CodesTest {
    private fun <E> roundTrip(entries: List<E>, code: (E) -> String, read: (String) -> E?) {
        assertEquals(entries.size, entries.map(code).toSet().size, "codes are unique")
        for (entry in entries) assertEquals(entry, read(code(entry)))
    }

    @Test
    fun `ADR-0008 every stored code reads back as its value`() {
        roundTrip(AppearanceMode.entries, { it.code }, AppearanceMode::fromCode)
        roundTrip(Theme.entries, { it.code }, Theme::fromCode)
        roundTrip(TransactionType.entries, { it.code }, TransactionType::fromCode)
        roundTrip(TransactionOrigin.entries, { it.code }, TransactionOrigin::fromCode)
        roundTrip(AccountType.entries, { it.code }, AccountType::fromCode)
        roundTrip(PaymentMethod.entries, { it.code }, PaymentMethod::fromCode)
        roundTrip(NotificationType.entries, { it.code }, NotificationType::fromCode)
        roundTrip(AlertKind.entries, { it.code }, AlertKind::fromCode)
        roundTrip(ReminderOffset.entries, { it.code }, ReminderOffset::fromCode)
        roundTrip(PeriodOption.entries, { it.code }, PeriodOption::fromCode)
        roundTrip(DebtKind.entries, { it.code }, DebtKind::fromCode)
        roundTrip(DebtSource.entries, { it.code }, DebtSource::fromCode)
        roundTrip(DebtStatus.entries, { it.code }, DebtStatus::fromCode)
        roundTrip(DebtAction.entries, { it.code }, DebtAction::fromCode)
        roundTrip(OccurrenceState.entries, { it.code }, OccurrenceState::fromCode)
        roundTrip(Nature.entries, { it.code }, Nature::fromCode)
        roundTrip(BudgetPeriod.entries, { it.code }, BudgetPeriod::fromCode)
        roundTrip(NumberFormat.entries, { it.code }, NumberFormat::fromCode)
        roundTrip(ShareKind.entries, { it.code }, ShareKind::of)
        roundTrip(ReportReason.entries, { it.code }, ReportReason::fromCode)
    }

    @Test
    fun `ADR-0008 a code nobody wrote is refused, never read as another value`() {
        val readers: List<(String) -> Any?> = listOf(
            AppearanceMode::fromCode, Theme::fromCode, TransactionType::fromCode, TransactionOrigin::fromCode, AccountType::fromCode,
            NotificationType::fromCode, AlertKind::fromCode, ReminderOffset::fromCode, PeriodOption::fromCode, DebtKind::fromCode,
            DebtSource::fromCode, DebtStatus::fromCode, DebtAction::fromCode, OccurrenceState::fromCode, Nature::fromCode, BudgetPeriod::fromCode,
        )
        for (read in readers) {
            assertFailsWith<NoSuchElementException> { read("") }
            assertFailsWith<NoSuchElementException> { read("EXPENSE") }
        }
        assertNull(PaymentMethod.fromCode("cheque"))
        assertNull(ShareKind.of(null))
        assertNull(ShareKind.of("chat"))
        assertNull(ReportReason.fromCode(null))
    }

    @Test
    fun `ADR-0024 plan ids are the same on device and server, and differ by what originates them`() {
        assertEquals(PlanIds.forTransaction("t1"), PlanIds.forTransaction("t1"))
        val ids = listOf(PlanIds.forTransaction("t1"), PlanIds.forTransaction("t2"), PlanIds.forAccount("t1"), PlanIds.payment("t1"))
        assertEquals(4, ids.toSet().size)
        assertTrue(ids.all { java.util.UUID.fromString(it).version() == 3 })
        assertNotEquals(PlanIds.payment(PlanIds.forTransaction("t1")), PlanIds.forTransaction("t1"))
    }

    @Test
    fun `BR-XCT-015 profile icons are a group of the catalog, and every key appears once`() {
        assertTrue(ProfileIcons.isProfileIcon(ProfileIcons.DEFAULT))
        assertFalse(ProfileIcons.isProfileIcon("cat_transport_taxi"))
        assertFalse(ProfileIcons.isProfileIcon("avatar_dragon"))
        val all = IconCatalog.allKeys
        assertEquals(all.size, all.toSet().size)
        assertTrue(ProfileIcons.DEFAULT in all && IconCatalog.categoryIcons.all { it in all })
    }

    @Test
    fun `BR-TAG-002 a tag is in use through any of its three references, and only then`() {
        assertFalse(TagReferences(0, 0, emptyList()).inUse)
        assertTrue(TagReferences(1, 0, emptyList()).inUse)
        assertTrue(TagReferences(0, 1, emptyList()).inUse)
        assertTrue(TagReferences(0, 0, listOf("Food")).inUse)
    }

    @Test
    fun `BR-GOL-001 a goal with only its required parts, and progress needs a target`() {
        val today = LocalDate.of(2026, 3, 10)
        assertTrue(Goals.checkDefinition("Trip", 100_000, today.plusDays(1), today) is RuleResult.Ok)
        assertTrue(Goals.checkDefinition("Trip", 100_000, today, today) is RuleResult.Rejected)
        assertFailsWith<IllegalArgumentException> { Goals.progress(0, 10) }
        assertFailsWith<IllegalArgumentException> { Goals.progress(-1, 10) }
    }

    @Test
    fun `FR-DBT-009 undoing a record never leaves a debt below zero, and undoing to zero closes it`() {
        assertEquals(DebtState(0, DebtStatus.CLOSED), Debts.revertRecord(DebtState(500, DebtStatus.ACTIVE), DebtAction.INCREASE, 500))
        assertEquals(DebtState(700, DebtStatus.ACTIVE), Debts.revertRecord(DebtState(0, DebtStatus.CLOSED), DebtAction.REPAY, 700))
        assertFailsWith<IllegalArgumentException> { Debts.revertRecord(DebtState(100, DebtStatus.ACTIVE), DebtAction.INCREASE, 101) }
    }

    @Test
    fun `BR-SET-010 series colors need a palette, and colors need their code`() {
        assertFailsWith<IllegalArgumentException> { SeriesColors.assign(listOf("a"), 0) }
        assertEquals(mapOf("a" to 0, "b" to 1, "c" to 0), SeriesColors.assign(listOf("a", "b", "c"), 2))
        assertEquals(emptyMap(), SeriesColors.assign(emptyList(), 3))
        assertFailsWith<IllegalArgumentException> { TextOnColor.relativeLuminance("red") }
        assertFailsWith<IllegalArgumentException> { TextOnColor.relativeLuminance("#12345") }
    }

    @Test
    fun `BR-XCT-008 a rejected result read as a value names its rule`() {
        assertEquals(5, RuleResult.ok(5).getOrThrow())
        val thrown = assertFailsWith<RuleViolationException> { RuleResult.rejected("BR-TRX-001", "amount").getOrThrow() }
        assertEquals("BR-TRX-001", thrown.violation.ruleId)
        assertEquals("BR-TRX-001: amount", thrown.message)
    }
}
