package com.yourfinanceapp.rules.settings

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.icon.IconCatalog
import com.yourfinanceapp.rules.money.NumberFormat
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class SettingsTest {
    @Test
    fun `DEC-161 dark icon colors default to orchid and lavender, unknown codes fall back`() {
        assertEquals(DarkIconColors.ORCHID_LAVENDER, DarkIconColors.DEFAULT)
        assertEquals(DarkIconColors.LILAC_HEAVEN, DarkIconColors.fromCode("lilac_heaven"))
        assertEquals(DarkIconColors.DEFAULT, DarkIconColors.fromCode("coral"))
        assertEquals(DarkIconColors.DEFAULT, DarkIconColors.fromCode(null))
    }

    private val now = Instant.parse("2026-03-10T15:00:00Z")

    @Test
    fun `AC-SET-001-03 default follows the device`() {
        assertEquals(AppearanceMode.AUTOMATIC, Appearance.DEFAULT_MODE)
        assertTrue(Appearance.isDark(Appearance.DEFAULT_MODE, deviceDark = true))
    }

    @Test
    fun `AC-SET-001-05 fixed choice ignores the device`() {
        assertFalse(Appearance.isDark(AppearanceMode.LIGHT, deviceDark = true))
        assertTrue(Appearance.isDark(AppearanceMode.DARK, deviceDark = false))
    }

    @Test
    fun `AC-SET-002-01 default`() {
        assertEquals(Theme.NEUTRAL, Appearance.DEFAULT_THEME)
    }

    @Test
    fun `AC-SET-002-02 logged out`() {
        assertEquals(Theme.NEUTRAL, Appearance.theme(signedIn = false, chosen = Theme.FEMININE))
        assertEquals(Theme.FEMININE, Appearance.theme(signedIn = true, chosen = Theme.FEMININE))
    }

    @Test
    fun `AC-SET-002-04 icons change with the theme`() {
        val stored = "cat_food_groceries".takeIf { IconCatalog.isCategoryIcon(it) } ?: IconCatalog.categoryIcons.first()
        assertEquals("${stored}_feminine", IconCatalog.resourceName(stored, Theme.FEMININE.feminine))
        assertEquals(stored, IconCatalog.resourceName(stored, Theme.NEUTRAL.feminine))
    }

    @Test
    fun `AC-SET-002-06 color follows the category`() {
        val all = listOf("Food", "Home", "Transport", "Health", "Leisure")
        val colors = SeriesColors.assign(all, paletteSize = 12)
        assertEquals(2, colors["Transport"])
        // Hiding "Food" in the chart changes no color: colors come from the whole list.
        assertEquals(listOf(1, 2, 3, 4), all.drop(1).map { colors.getValue(it) })
    }

    @Test
    fun `AC-SET-004-01 Colombian default`() {
        assertEquals("1.500.000,00", NumberFormat.defaultFor("CO").format(150_000_000))
    }

    @Test
    fun `AC-SET-004-02 parsing follows`() {
        val amount = NumberFormat.COMMA_DOT.parse("1,500.5")!!
        assertEquals("1,500.50", NumberFormat.COMMA_DOT.format(amount.movePointRight(2).longValueExact()))
    }

    @Test
    fun `BR-SET-004 month start day`() {
        assertIs<RuleResult.Ok<*>>(MonthStart.check(31))
        assertIs<RuleResult.Rejected>(MonthStart.check(0))
        assertIs<RuleResult.Rejected>(MonthStart.check(32))
    }

    @Test
    fun `AC-SET-006-01 PIN length`() {
        assertIs<RuleResult.Rejected>(AppLock.checkPin("123", "123"))
        assertIs<RuleResult.Ok<*>>(AppLock.checkPin("1234", "1234"))
        assertIs<RuleResult.Rejected>(AppLock.checkPin("12345", "12345"))
        assertIs<RuleResult.Rejected>(AppLock.checkPin("12a4", "12a4"))
        assertEquals("mismatch", (AppLock.checkPin("1234", "1235") as RuleResult.Rejected).violation.detail)
    }

    @Test
    fun `AC-SET-006-02 background timeout`() {
        assertTrue(AppLock.isRequired(true, now.minusSeconds(61), now))
        assertFalse(AppLock.isRequired(true, now.minusSeconds(30), now))
        // At start, always; with the lock off, never.
        assertTrue(AppLock.isRequired(true, null, now))
        assertFalse(AppLock.isRequired(false, null, now))
    }

    @Test
    fun `AC-SET-006-07 wrong PINs make the next one wait`() {
        assertEquals(Duration.ZERO, AppLock.waitAfter(4))
        assertEquals(Duration.ofSeconds(30), AppLock.waitAfter(5))
        assertEquals(Duration.ofSeconds(30), AppLock.waitAfter(9))
        assertEquals(Duration.ofMinutes(5), AppLock.waitAfter(10))
        assertEquals(Duration.ofSeconds(20), AppLock.waitLeft(5, now.minusSeconds(10), now))
        assertEquals(Duration.ZERO, AppLock.waitLeft(5, now.minusSeconds(31), now))
        // The clock of the phone moved back does not shorten the wait.
        assertEquals(Duration.ofSeconds(30), AppLock.waitLeft(5, now.plusSeconds(3600), now))
        assertEquals(Duration.ofSeconds(30), AppLock.waitLeft(5, null, now))
    }

    @Test
    fun `AC-SET-006-03 no fingerprint hardware`() {
        assertFalse(AppLock.offersFingerprint(deviceSupports = false))
        assertTrue(AppLock.offersFingerprint(deviceSupports = true))
    }

    @Test
    fun `AC-SET-008-01 transactional still sent`() {
        assertTrue(EmailPolicy.shouldSend(EmailKind.PASSWORD_RECOVERY, optOut = true))
        assertTrue(EmailPolicy.shouldSend(EmailKind.VERIFICATION, optOut = true))
    }

    @Test
    fun `AC-SET-008-02 optional stopped`() {
        assertFalse(EmailPolicy.shouldSend(EmailKind.SUMMARY, optOut = true))
        assertTrue(EmailPolicy.shouldSend(EmailKind.SUMMARY, optOut = false))
    }

    @Test
    fun `BR-SET-008 sign-in at most 5 minutes old`() {
        assertTrue(RecentSignIn.isRecent(now.minusSeconds(300), now))
        assertFalse(RecentSignIn.isRecent(now.minusSeconds(301), now))
        assertFalse(RecentSignIn.isRecent(null, now))
        assertFalse(RecentSignIn.isRecent(now.plusSeconds(60), now))
    }

    @Test
    fun `AC-SET-006-05 the chosen time decides when the lock asks again`() {
        val now = java.time.Instant.parse("2026-12-10T12:00:00Z")
        assertTrue(AppLock.isRequired(true, now.minusSeconds(1), now, LockAfter.IMMEDIATELY))
        assertTrue(AppLock.isRequired(true, now.minusSeconds(301), now, LockAfter.FIVE_MINUTES))
        assertFalse(AppLock.isRequired(true, now.minusSeconds(299), now, LockAfter.FIVE_MINUTES))
        assertEquals(LockAfter.ONE_MINUTE, LockAfter.fromCode(null))
        assertEquals(LockAfter.FIVE_MINUTES, LockAfter.fromCode("five_minutes"))
    }
}
