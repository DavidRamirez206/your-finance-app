package com.yourfinanceapp.rules.auth

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.icon.IconCatalog
import com.yourfinanceapp.rules.text.SafeText
import com.yourfinanceapp.rules.text.TextLimits
import java.time.Duration
import java.time.Instant

/** What a registration with email and password gives (FR-AUT-001). */
data class Registration(
    val firstName: String,
    val lastName: String,
    val email: String,
    val password: String,
    val confirmation: String,
    val country: String?,
    val localCurrency: String?,
)

/** Registration data, email and password (BR-AUT-001 to BR-AUT-004). */
object Credentials {
    const val EMAIL_MAX = 254
    const val PASSWORD_MIN = 8
    const val PASSWORD_MAX = 64
    private val emailFormat = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")
    private val country = Regex("^[A-Z]{2}$")
    private val currency = Regex("^[A-Z]{3}$")

    /** BR-AUT-001, BR-AUT-002: a valid email of at most 254 characters; letter case does not matter. */
    fun checkEmail(email: String): RuleResult<String> {
        val trimmed = email.trim()
        return when {
            trimmed.isEmpty() -> RuleResult.rejected("BR-AUT-001", "email")
            trimmed.length > EMAIL_MAX -> RuleResult.rejected("BR-AUT-002", "email")
            !emailFormat.matches(trimmed) || !SafeText.isSafe(trimmed) || '<' in trimmed || '>' in trimmed -> RuleResult.rejected("BR-AUT-001", "email")
            else -> RuleResult.ok(trimmed)
        }
    }

    /**
     * BR-AUT-004, DEC-102: at least 8 characters with at least one digit, the identity provider's policy;
     * the 64-character maximum applies to the app's own forms.
     */
    fun checkPassword(password: String): RuleResult<String> = when {
        password.length !in PASSWORD_MIN..PASSWORD_MAX -> RuleResult.rejected("BR-AUT-004", "length")
        password.none { it.isDigit() } -> RuleResult.rejected("BR-AUT-004", "digit")
        else -> RuleResult.ok(password)
    }

    /** BR-AUT-002: first and last name of 1–50 characters each. */
    fun checkNames(firstName: String, lastName: String): RuleResult<Pair<String, String>> {
        val first = TextLimits.checkRequired(firstName, TextLimits.PERSON_NAME, "BR-AUT-002")
        if (first is RuleResult.Rejected) return if (TextLimits.isTextRule(first.violation.ruleId)) first else RuleResult.rejected("BR-AUT-002", "firstName")
        val last = TextLimits.checkRequired(lastName, TextLimits.PERSON_NAME, "BR-AUT-002")
        if (last is RuleResult.Rejected) return if (TextLimits.isTextRule(last.violation.ruleId)) last else RuleResult.rejected("BR-AUT-002", "lastName")
        return RuleResult.ok((first as RuleResult.Ok).value to (last as RuleResult.Ok).value)
    }

    /** FR-AUT-001: every field, in the order they are filled; the detail names the field. */
    fun checkRegistration(input: Registration): RuleResult<Registration> {
        val names = checkNames(input.firstName, input.lastName)
        if (names is RuleResult.Rejected) return names
        val email = checkEmail(input.email)
        if (email is RuleResult.Rejected) return email
        val password = checkPassword(input.password)
        if (password is RuleResult.Rejected) return password
        if (input.password != input.confirmation) return RuleResult.rejected("BR-AUT-003", "confirmation")
        val countryCode = input.country?.trim()?.uppercase()?.takeIf(country::matches) ?: return RuleResult.rejected("BR-AUT-001", "country")
        val currencyCode = input.localCurrency?.trim()?.uppercase()?.takeIf(currency::matches) ?: return RuleResult.rejected("BR-AUT-001", "localCurrency")
        val (first, last) = (names as RuleResult.Ok).value
        return RuleResult.ok(input.copy(firstName = first, lastName = last, email = (email as RuleResult.Ok).value, country = countryCode, localCurrency = currencyCode))
    }
}

/** When another verification email may be sent (BR-AUT-005, DEC-097). */
data class ResendCheck(val allowed: Boolean, val retryAt: Instant?)

object VerificationResends {
    val MIN_GAP: Duration = Duration.ofSeconds(60)
    val WINDOW: Duration = Duration.ofHours(1)
    const val MAX_PER_WINDOW = 5

    /** [previous] are the times of the earlier sends from this device. */
    fun check(previous: List<Instant>, now: Instant): ResendCheck {
        val last = previous.maxOrNull()
        if (last != null && Duration.between(last, now) < MIN_GAP) return ResendCheck(false, last.plus(MIN_GAP))
        val recent = previous.filter { Duration.between(it, now) < WINDOW }.sorted()
        if (recent.size >= MAX_PER_WINDOW) return ResendCheck(false, recent[recent.size - MAX_PER_WINDOW].plus(WINDOW))
        return ResendCheck(true, null)
    }
}

/** The profile photo (FR-AUT-014, BR-AUT-011, DEC-099, ADR-0020). */
object ProfilePhotos {
    const val SOURCE_MAX_BYTES = 10L * 1024 * 1024
    const val STORED_MAX_BYTES = 1024 * 1024
    const val SIDE = 512
    private val alwaysDecoded = setOf("image/jpeg", "image/png", "image/webp")
    private const val HEIC_FROM_SDK = 28

    /**
     * BR-AUT-011: the image picked on the device, before it is cropped and reduced. [header] is the start of
     * the file (at least [HEADER_BYTES]); its signature must be an image of the declared type (DEC-132), so a
     * file named as a picture that is something else is refused.
     */
    fun checkSource(mimeType: String?, sizeBytes: Long, androidSdk: Int, header: ByteArray): RuleResult<Unit> {
        val type = mimeType?.lowercase()
        val supported = type in alwaysDecoded || (type in setOf("image/heic", "image/heif") && androidSdk >= HEIC_FROM_SDK)
        val actual = sniff(header)
        return when {
            !supported -> RuleResult.rejected("BR-AUT-011", "format")
            actual == null || family(actual) != family(type!!) -> RuleResult.rejected("BR-AUT-011", "content")
            sizeBytes > SOURCE_MAX_BYTES -> RuleResult.rejected("BR-AUT-011", "size")
            else -> RuleResult.ok(Unit)
        }
    }

    const val HEADER_BYTES = 32

    /** The image type a file's first bytes show, whatever its name or declared type; null when none of ours. */
    fun sniff(header: ByteArray): String? {
        fun u(at: Int) = if (at < header.size) header[at].toInt() and 0xFF else -1
        fun text(at: Int) = if (header.size >= at + 4) String(header, at, 4, Charsets.US_ASCII) else ""
        return when {
            u(0) == 0xFF && u(1) == 0xD8 && u(2) == 0xFF -> "image/jpeg"
            listOf(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A).withIndex().all { (i, b) -> u(i) == b } -> "image/png"
            text(0) == "RIFF" && text(8) == "WEBP" -> "image/webp"
            text(4) == "ftyp" && text(8) in setOf("heic", "heix", "hevc", "hevx", "heim", "heis", "mif1", "msf1") -> "image/heic"
            else -> null
        }
    }

    private fun family(type: String) = if (type == "image/heif") "image/heic" else type

    /**
     * What the server stores: a WebP image of 512 × 512 pixels, at most 1 MB, and nothing after it: the
     * RIFF length covers the whole file, so no other content can travel appended to the picture (DEC-132).
     */
    fun checkStored(bytes: ByteArray): RuleResult<Unit> {
        if (bytes.size > STORED_MAX_BYTES) return RuleResult.rejected("BR-AUT-011", "size")
        val size = webpSize(bytes) ?: return RuleResult.rejected("BR-AUT-011", "format")
        val riff = (bytes[4].toLong() and 0xFF) or ((bytes[5].toLong() and 0xFF) shl 8) or
            ((bytes[6].toLong() and 0xFF) shl 16) or ((bytes[7].toLong() and 0xFF) shl 24)
        if (riff + 8 != bytes.size.toLong()) return RuleResult.rejected("BR-AUT-011", "format")
        return if (size == SIDE to SIDE) RuleResult.ok(Unit) else RuleResult.rejected("BR-AUT-011", "dimensions")
    }

    /**
     * DEC-100: the square of the source image that shows in the circular frame. The side is the shorter
     * side of the image; [left] and [top] come from where the user dragged the photo and are kept inside
     * the image, so the circle never shows empty space.
     */
    fun crop(width: Int, height: Int, left: Int, top: Int): Square {
        require(width > 0 && height > 0)
        val side = minOf(width, height)
        return Square(left.coerceIn(0, width - side), top.coerceIn(0, height - side), side)
    }

    /** By default the middle of the image shows. */
    fun centered(width: Int, height: Int): Square = crop(width, height, (width - minOf(width, height)) / 2, (height - minOf(width, height)) / 2)

    /** Width and height of a WebP image (lossy, lossless or extended), or null when it is not one. */
    fun webpSize(bytes: ByteArray): Pair<Int, Int>? {
        if (bytes.size < 30) return null
        fun text(at: Int) = String(bytes, at, 4, Charsets.US_ASCII)
        fun u(at: Int) = bytes[at].toInt() and 0xFF
        if (text(0) != "RIFF" || text(8) != "WEBP") return null
        return when (text(12)) {
            "VP8X" -> (1 + (u(24) or (u(25) shl 8) or (u(26) shl 16))) to (1 + (u(27) or (u(28) shl 8) or (u(29) shl 16)))
            "VP8 " -> {
                if (u(23) != 0x9D || u(24) != 0x01 || u(25) != 0x2A) return null
                ((u(26) or (u(27) shl 8)) and 0x3FFF) to ((u(28) or (u(29) shl 8)) and 0x3FFF)
            }
            "VP8L" -> {
                if (u(20) != 0x2F) return null
                val bits = u(21) or (u(22) shl 8) or (u(23) shl 16) or (u(24) shl 24)
                (1 + (bits and 0x3FFF)) to (1 + ((bits shr 14) and 0x3FFF))
            }
            else -> null
        }
    }
}

/** A square of an image, in pixels from its top-left corner. */
data class Square(val left: Int, val top: Int, val side: Int)

/** Profile icons, the `avatar_` keys of the icon catalog (FR-AUT-010, ADR-0021). */
object ProfileIcons {
    const val DEFAULT = "avatar_fox"
    const val PREFIX = "avatar_"

    fun isProfileIcon(key: String): Boolean = key in IconCatalog.otherGroups.getValue("profile")
}
