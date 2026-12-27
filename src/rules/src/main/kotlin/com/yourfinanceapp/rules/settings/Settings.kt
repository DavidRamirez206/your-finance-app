package com.yourfinanceapp.rules.settings

import com.yourfinanceapp.rules.RuleResult
import java.time.Duration
import java.time.Instant

/** Light, dark or automatic, which follows the device (FR-SET-001, BR-SET-009). */
enum class AppearanceMode(val code: String) {
    LIGHT("light"), DARK("dark"), AUTOMATIC("automatic");

    companion object {
        fun fromCode(code: String): AppearanceMode = entries.first { it.code == code }
    }
}

/** Neutral or feminine theme (FR-SET-002). */
enum class Theme(val code: String) {
    NEUTRAL("neutral"), FEMININE("feminine");

    val feminine: Boolean get() = this == FEMININE

    companion object {
        fun fromCode(code: String): Theme = entries.first { it.code == code }
    }
}

/**
 * DEC-161: the colors of the feminine icons in dark mode, silhouette + decoration, chosen in settings.
 * A new user starts on [ORCHID_LAVENDER].
 */
enum class DarkIconColors(val code: String) {
    ROSE_HONEY("rose_honey"), LILAC_HEAVEN("lilac_heaven"), ORCHID_LAVENDER("orchid_lavender");

    companion object {
        val DEFAULT = ORCHID_LAVENDER
        fun fromCode(code: String?): DarkIconColors = entries.firstOrNull { it.code == code } ?: DEFAULT
    }
}

/** Appearance preferences (FR-SET-001, FR-SET-002, BR-SET-009, BR-AUT-010). */
object Appearance {
    /** A new user starts on automatic (BR-SET-009) with the neutral theme (FR-SET-002). */
    val DEFAULT_MODE = AppearanceMode.AUTOMATIC
    val DEFAULT_THEME = Theme.NEUTRAL

    /** BR-SET-009: automatic uses the device's current mode; light and dark ignore it. */
    fun isDark(mode: AppearanceMode, deviceDark: Boolean): Boolean = when (mode) {
        AppearanceMode.LIGHT -> false
        AppearanceMode.DARK -> true
        AppearanceMode.AUTOMATIC -> deviceDark
    }

    /** FR-SET-002: without a session the app uses the neutral theme. */
    fun theme(signedIn: Boolean, chosen: Theme): Theme = if (signedIn) chosen else Theme.NEUTRAL
}

/** Month start day (FR-SET-005, BR-SET-004). */
object MonthStart {
    const val DEFAULT = 1

    fun check(day: Int): RuleResult<Int> = if (day in 1..31) RuleResult.ok(day) else RuleResult.rejected("BR-SET-004", "1 to 31")
}

/** App lock (FR-SET-006, BR-SET-005). */
/** DEC-170: how long the app may stay in the background before the lock asks again. */
enum class LockAfter(val code: String, val duration: Duration) {
    IMMEDIATELY("immediately", Duration.ZERO),
    ONE_MINUTE("one_minute", Duration.ofMinutes(1)),
    FIVE_MINUTES("five_minutes", Duration.ofMinutes(5));

    companion object {
        val DEFAULT = ONE_MINUTE
        fun fromCode(code: String?): LockAfter = entries.firstOrNull { it.code == code } ?: DEFAULT
    }
}

object AppLock {
    /** The app locks again after this long in the background, unless the user chose another time (DEC-170). */
    val LOCK_AFTER: Duration = LockAfter.DEFAULT.duration

    /** DEC-221: the digits of a new PIN. */
    const val PIN_LENGTH = 4

    /** The longest PIN set before DEC-221; those of 5 and 6 digits keep opening the app until they change. */
    const val PIN_LONGEST = 6
    private val digits = Regex("^[0-9]{$PIN_LENGTH}$")

    /** BR-SET-005: 4 digits, typed twice. */
    fun checkPin(pin: String, confirmation: String): RuleResult<String> = when {
        !digits.matches(pin) -> RuleResult.rejected("BR-SET-005", "4 digits")
        pin != confirmation -> RuleResult.rejected("BR-SET-005", "mismatch")
        else -> RuleResult.ok(pin)
    }

    /** BR-SET-012: the wait after [wrongInARow] wrong PINs one after another: none, 30 seconds or 5 minutes. */
    fun waitAfter(wrongInARow: Int): Duration = when {
        wrongInARow < 5 -> Duration.ZERO
        wrongInARow < 10 -> Duration.ofSeconds(30)
        else -> Duration.ofMinutes(5)
    }

    /**
     * BR-SET-012: what is left of that wait at [now], counted from the last wrong PIN. A clock moved back
     * does not shorten it: the whole wait is left.
     */
    fun waitLeft(wrongInARow: Int, lastWrong: Instant?, now: Instant): Duration {
        val wait = waitAfter(wrongInARow)
        if (lastWrong == null || now.isBefore(lastWrong)) return wait
        return wait.minus(Duration.between(lastWrong, now)).takeUnless { it.isNegative } ?: Duration.ZERO
    }

    /**
     * BR-SET-005, DEC-170: with the lock on, the app asks at start ([backgroundSince] null) and when it was
     * in the background for the chosen time or more; "immediately" asks after any time in the background.
     */
    fun isRequired(enabled: Boolean, backgroundSince: Instant?, now: Instant, after: LockAfter = LockAfter.DEFAULT): Boolean =
        enabled && (backgroundSince == null || Duration.between(backgroundSince, now) >= after.duration)

    /** BR-SET-005: the fingerprint is offered only where the device supports it. */
    fun offersFingerprint(deviceSupports: Boolean): Boolean = deviceSupports
}

/** Emails and messages and whether the opt-out stops them (FR-SET-008, BR-SET-006). */
enum class EmailKind(val optional: Boolean) {
    VERIFICATION(false), PASSWORD_RECOVERY(false), EMAIL_CHANGE(false), SECURITY(false),
    REMINDER(true), SUMMARY(true), NEWS(true), PROMOTION(true),
}

object EmailPolicy {
    /** BR-SET-006: the opt-out stops optional emails only. Push notifications are not emails. */
    fun shouldSend(kind: EmailKind, optOut: Boolean): Boolean = !(optOut && kind.optional)
}

/** Deletions need a fresh sign-in (BR-SET-008, DEC-094, ADR-0025). */
object RecentSignIn {
    val MAX_AGE: Duration = Duration.ofMinutes(5)

    /** The sign-in at [signedInAt] is recent enough at [now]; a sign-in in the future is not trusted. */
    fun isRecent(signedInAt: Instant?, now: Instant): Boolean {
        if (signedInAt == null) return false
        val age = Duration.between(signedInAt, now)
        return !age.isNegative && age <= MAX_AGE
    }
}

/**
 * Chart series colors (BR-SET-010): each series takes the color of its position among all the series of
 * the chart, so hiding some of them changes no other color. Colors repeat after [paletteSize].
 */
object SeriesColors {
    fun assign(allSeries: List<String>, paletteSize: Int): Map<String, Int> {
        require(paletteSize > 0)
        return allSeries.withIndex().associate { (index, key) -> key to index % paletteSize }
    }
}
