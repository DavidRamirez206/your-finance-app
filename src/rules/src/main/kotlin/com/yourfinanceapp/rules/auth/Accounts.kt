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

    /** DEC-134: larger images are refused before they are decoded; 200 MP still takes a phone's largest photo. */
    const val MAX_SOURCE_PIXELS = 200_000_000L

    /** Bytes read from the start of the picked file to know what it is. */
    const val HEADER_BYTES = 64

    private const val HEIC_FROM_SDK = 28
    private val heicBrands = setOf("heic", "heix", "hevc", "hevx", "heim", "heis", "mif1", "msf1")
    private val avifBrands = setOf("avif", "avis")

    /**
     * BR-AUT-011 (DEC-132, DEC-134): the image picked on the device, before it is decoded. What it is comes
     * from its content ([header], the first [HEADER_BYTES] bytes), never from the type or the extension the
     * picker gives: JPEG, PNG, WebP, or HEIC from Android 9. AVIF and anything else is refused.
     */
    fun checkSource(sizeBytes: Long, androidSdk: Int, header: ByteArray): RuleResult<String> {
        val actual = sniff(header) ?: return RuleResult.rejected("BR-AUT-011", "content")
        return when {
            actual == "image/avif" -> RuleResult.rejected("BR-AUT-011", "format")
            actual == "image/heic" && androidSdk < HEIC_FROM_SDK -> RuleResult.rejected("BR-AUT-011", "unsupported_device")
            actual == "image/webp" && riffLength(header)?.let { it + 8 != sizeBytes } != false -> RuleResult.rejected("BR-AUT-011", "content")
            sizeBytes > SOURCE_MAX_BYTES -> RuleResult.rejected("BR-AUT-011", "size")
            else -> RuleResult.ok(actual)
        }
    }

    /** DEC-134: the pixels an image declares, read before decoding it, so a small file cannot claim a giant image. */
    fun checkPixels(width: Int, height: Int): RuleResult<Unit> = when {
        width <= 0 || height <= 0 -> RuleResult.rejected("BR-AUT-011", "content")
        width.toLong() * height > MAX_SOURCE_PIXELS -> RuleResult.rejected("BR-AUT-011", "pixels")
        else -> RuleResult.ok(Unit)
    }

    /**
     * How much to reduce while decoding: the largest power of two that still leaves the shorter side at
     * least [SIDE], so the photo is never decoded at full size and never upscaled because of it.
     */
    fun sampleSize(width: Int, height: Int): Int {
        val shorter = minOf(width, height)
        var sample = 1
        while (shorter / (sample * 2) >= SIDE) sample *= 2
        return sample
    }

    /** The image type a file's first bytes show, whatever its name or declared type; null when none of ours. */
    fun sniff(header: ByteArray): String? {
        fun u(at: Int) = if (at < header.size) header[at].toInt() and 0xFF else -1
        fun text(at: Int) = if (header.size >= at + 4) String(header, at, 4, Charsets.US_ASCII) else ""
        return when {
            u(0) == 0xFF && u(1) == 0xD8 && u(2) == 0xFF -> "image/jpeg"
            listOf(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A).withIndex().all { (i, b) -> u(i) == b } -> "image/png"
            text(0) == "RIFF" && text(8) == "WEBP" -> "image/webp"
            text(4) == "ftyp" -> {
                // HEIC has no fixed first bytes: an `ftyp` box with its brands. `mif1` is shared with AVIF,
                // so any AVIF brand among the compatible ones makes it AVIF.
                val boxEnd = minOf(be32(header, 0).toInt().coerceAtLeast(16), header.size)
                val brands = listOf(text(8)) + (16 until boxEnd step 4).map { text(it) }
                when {
                    brands.any { it in avifBrands } -> "image/avif"
                    brands.any { it in heicBrands } -> "image/heic"
                    else -> null
                }
            }
            else -> null
        }
    }

    /**
     * What the server stores (BR-AUT-011, DEC-132, DEC-134): a still WebP image of 512 × 512 pixels, at most
     * 1 MB, without metadata. Read from its header and chunks, never decoded:
     * - the RIFF length covers the whole file and the chunks fill it exactly, so nothing travels appended;
     * - no animation (`ANIM`, `ANMF` or the VP8X animation flag);
     * - no EXIF or XMP (location, phone model, date), neither as chunks nor as VP8X flags.
     */
    fun checkStored(bytes: ByteArray): RuleResult<Unit> {
        if (bytes.size > STORED_MAX_BYTES) return RuleResult.rejected("BR-AUT-011", "size")
        val size = webpSize(bytes) ?: return RuleResult.rejected("BR-AUT-011", "format")
        if (riffLength(bytes) != bytes.size.toLong() - 8) return RuleResult.rejected("BR-AUT-011", "format")
        val chunks = chunks(bytes) ?: return RuleResult.rejected("BR-AUT-011", "format")
        if (chunks.any { it == "ANIM" || it == "ANMF" }) return RuleResult.rejected("BR-AUT-011", "animated")
        if (chunks.any { it == "EXIF" || it == "XMP " }) return RuleResult.rejected("BR-AUT-011", "metadata")
        if (chunks.first() == "VP8X") {
            val flags = bytes[20].toInt()
            if (flags and 0x02 != 0) return RuleResult.rejected("BR-AUT-011", "animated")
            if (flags and 0x0C != 0) return RuleResult.rejected("BR-AUT-011", "metadata")
        }
        return if (size == SIDE to SIDE) RuleResult.ok(Unit) else RuleResult.rejected("BR-AUT-011", "dimensions")
    }

    /** The chunk names of a WebP file, or null when the chunks do not fill the file exactly. */
    fun chunks(bytes: ByteArray): List<String>? {
        val names = mutableListOf<String>()
        var at = 12
        while (at + 8 <= bytes.size) {
            names += String(bytes, at, 4, Charsets.US_ASCII)
            val length = le32(bytes, at + 4)
            at += 8 + (length + (length and 1)).toInt().also { if (it < 0) return null }
            if (at.toLong() > bytes.size) return null
        }
        return names.takeIf { at == bytes.size && it.isNotEmpty() }
    }

    private fun riffLength(bytes: ByteArray): Long? = if (bytes.size >= 8) le32(bytes, 4) else null

    private fun le32(b: ByteArray, at: Int): Long =
        (b[at].toLong() and 0xFF) or ((b[at + 1].toLong() and 0xFF) shl 8) or ((b[at + 2].toLong() and 0xFF) shl 16) or ((b[at + 3].toLong() and 0xFF) shl 24)

    private fun be32(b: ByteArray, at: Int): Long =
        if (b.size < at + 4) 0 else ((b[at].toLong() and 0xFF) shl 24) or ((b[at + 1].toLong() and 0xFF) shl 16) or ((b[at + 2].toLong() and 0xFF) shl 8) or (b[at + 3].toLong() and 0xFF)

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
