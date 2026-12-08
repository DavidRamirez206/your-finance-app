package com.yourfinanceapp.rules.auth

import com.yourfinanceapp.rules.RuleResult
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class AccountsTest {
    private fun reg(
        first: String = "Ana", last: String = "Pérez", email: String = "ana@example.com", password: String = "Secret123",
        confirmation: String = password, country: String? = "CO", currency: String? = "COP",
    ) = Registration(first, last, email, password, confirmation, country, currency)

    private fun rejected(result: RuleResult<*>) = assertIs<RuleResult.Rejected>(result).violation.let { it.ruleId to it.detail }

    @Test
    fun `AC-AUT-001-01 register`() {
        val ok = assertIs<RuleResult.Ok<Registration>>(Credentials.checkRegistration(reg(email = " Ana@Example.com ", country = "co"))).value
        assertEquals("Ana@Example.com" to "CO", ok.email to ok.country)
    }

    @Test
    fun `AC-AUT-001-02 country required`() {
        assertEquals("BR-AUT-001" to "country", rejected(Credentials.checkRegistration(reg(country = null))))
        assertEquals("BR-AUT-001" to "localCurrency", rejected(Credentials.checkRegistration(reg(currency = ""))))
        assertEquals("BR-AUT-001" to "email", rejected(Credentials.checkRegistration(reg(email = "ana.example.com"))))
        assertEquals("BR-AUT-002" to "email", rejected(Credentials.checkEmail("a".repeat(250) + "@x.co")))
    }

    @Test
    fun `AC-AUT-001-03 name length`() {
        assertEquals("BR-AUT-002" to "firstName", rejected(Credentials.checkRegistration(reg(first = "A".repeat(51)))))
        assertIs<RuleResult.Ok<*>>(Credentials.checkRegistration(reg(first = "A".repeat(50))))
    }

    @Test
    fun `AC-AUT-001-04 passwords differ`() {
        assertEquals("BR-AUT-003" to "confirmation", rejected(Credentials.checkRegistration(reg(password = "Secret123", confirmation = "Secret124"))))
    }

    @Test
    fun `AC-AUT-001-05 weak password`() {
        assertEquals("BR-AUT-004" to "digit", rejected(Credentials.checkPassword("abcdefgh")))
        assertIs<RuleResult.Ok<*>>(Credentials.checkPassword("abcdefg1"))
        // DEC-102: no letter is required.
        assertIs<RuleResult.Ok<*>>(Credentials.checkPassword("12345678"))
        assertEquals("BR-AUT-004" to "length", rejected(Credentials.checkPassword("a1".repeat(33))))
    }

    @Test
    fun `AC-AUT-005-02 policy applies`() {
        assertEquals("BR-AUT-004" to "length", rejected(Credentials.checkPassword("short1")))
        assertIs<RuleResult.Ok<*>>(Credentials.checkPassword("NewPass2026"))
    }

    @Test
    fun `AC-AUT-008-03 name length`() {
        assertEquals("BR-AUT-002" to "lastName", rejected(Credentials.checkNames("Ana", "  ")))
    }

    @Test
    fun `AC-AUT-003-01 60 seconds`() {
        val ten = Instant.parse("2026-03-10T15:00:00Z")
        val check = VerificationResends.check(listOf(ten), ten.plusSeconds(30))
        assertEquals(false, check.allowed)
        assertEquals(ten.plusSeconds(60), check.retryAt)
        assertEquals(true, VerificationResends.check(listOf(ten), ten.plusSeconds(60)).allowed)
    }

    @Test
    fun `AC-AUT-003-02 five per hour`() {
        val ten = Instant.parse("2026-03-10T15:00:00Z")
        val sends = (0..4).map { ten.plusSeconds(it * 750L) } // 10:00 to 10:50
        val sixth = VerificationResends.check(sends, ten.plusSeconds(55 * 60))
        assertEquals(false, sixth.allowed)
        assertEquals(ten.plusSeconds(3600), sixth.retryAt)
        assertEquals(true, VerificationResends.check(sends, ten.plusSeconds(3600)).allowed)
        assertNull(VerificationResends.check(emptyList(), ten).retryAt)
    }

    @Test
    fun `AC-AUT-014-03 too large`() {
        assertEquals("BR-AUT-011" to "size", rejected(ProfilePhotos.checkSource("image/jpeg", 12L * 1024 * 1024, 34, Headers.jpeg)))
        assertIs<RuleResult.Ok<*>>(ProfilePhotos.checkSource("image/jpeg", 10L * 1024 * 1024, 34, Headers.jpeg))
    }

    @Test
    fun `BR-AUT-011 formats and HEIC from Android 9`() {
        assertIs<RuleResult.Ok<*>>(ProfilePhotos.checkSource("image/heic", 1000, 28, Headers.heic))
        assertEquals("BR-AUT-011" to "format", rejected(ProfilePhotos.checkSource("image/heic", 1000, 27, Headers.heic)))
        assertEquals("BR-AUT-011" to "format", rejected(ProfilePhotos.checkSource("image/gif", 1000, 34, Headers.gif)))
        assertIs<RuleResult.Ok<*>>(ProfilePhotos.checkSource("image/png", 1000, 26, Headers.png))
    }

    @Test
    fun `DEC-100 the photo is placed by dragging it in the circle`() {
        // A landscape photo of 4000 × 3000: the circle shows a square of 3000, centered at first.
        assertEquals(Square(500, 0, 3000), ProfilePhotos.centered(4000, 3000))
        // Dragged to the right edge, and beyond it: the square stops at the border.
        assertEquals(Square(1000, 0, 3000), ProfilePhotos.crop(4000, 3000, left = 1000, top = 0))
        assertEquals(Square(1000, 0, 3000), ProfilePhotos.crop(4000, 3000, left = 1800, top = 40))
        assertEquals(Square(0, 0, 3000), ProfilePhotos.crop(4000, 3000, left = -200, top = -5))
        // A portrait photo moves up and down only.
        assertEquals(Square(0, 700, 1080), ProfilePhotos.crop(1080, 1920, left = 300, top = 700))
    }

    @Test
    fun `BR-AUT-011 the stored photo is a WebP of 512 by 512`() {
        assertIs<RuleResult.Ok<*>>(ProfilePhotos.checkStored(WebpSamples.vp8x(512, 512)))
        assertEquals("BR-AUT-011" to "dimensions", rejected(ProfilePhotos.checkStored(WebpSamples.vp8x(640, 512))))
        assertEquals(512 to 512, ProfilePhotos.webpSize(WebpSamples.vp8l(512, 512)))
        assertEquals(512 to 512, ProfilePhotos.webpSize(WebpSamples.vp8(512, 512)))
        assertEquals("BR-AUT-011" to "format", rejected(ProfilePhotos.checkStored(ByteArray(100))))
        assertEquals("BR-AUT-011" to "size", rejected(ProfilePhotos.checkStored(WebpSamples.vp8x(512, 512) + ByteArray(1024 * 1024))))
    }

    @Test
    fun `DEC-132 nothing travels appended to the stored photo`() {
        val script = "<script>alert(1)</script>".toByteArray()
        assertEquals("BR-AUT-011" to "format", rejected(ProfilePhotos.checkStored(WebpSamples.vp8x(512, 512) + script)))
    }

    @Test
    fun `DEC-132 the content of the picked file must be an image of the declared type`() {
        // A script, an SVG or an HTML page named as a picture.
        for (fake in listOf("<script>alert(1)</script>", "<?xml version=\"1.0\"?><svg/>", "<!DOCTYPE html><html>")) {
            assertEquals("BR-AUT-011" to "content", rejected(ProfilePhotos.checkSource("image/jpeg", 1000, 34, fake.toByteArray())))
        }
        // A real PNG declared as JPEG, and a HEIC declared as HEIF (the same family).
        assertEquals("BR-AUT-011" to "content", rejected(ProfilePhotos.checkSource("image/jpeg", 1000, 34, Headers.png)))
        assertIs<RuleResult.Ok<*>>(ProfilePhotos.checkSource("image/heif", 1000, 34, Headers.heic))
        assertIs<RuleResult.Ok<*>>(ProfilePhotos.checkSource("image/webp", 1000, 34, WebpSamples.vp8x(10, 10)))
        assertEquals("BR-AUT-011" to "content", rejected(ProfilePhotos.checkSource("image/png", 1000, 34, ByteArray(0))))
    }
}

/** First bytes of each accepted picture type. */
object Headers {
    val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) + ByteArray(28)
    val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) + ByteArray(24)
    val heic = ByteArray(4) + "ftypheic".toByteArray() + ByteArray(20)
    val gif = "GIF89a".toByteArray() + ByteArray(26)
}

/** Headers of WebP images, enough to read their size. */
object WebpSamples {
    /** The RIFF length covers everything after its own field, as in a real file. */
    private fun riff(chunk: String, body: ByteArray): ByteArray {
        val rest = "WEBP".toByteArray() + chunk.toByteArray() + ByteArray(4) + body
        return "RIFF".toByteArray() + le32(rest.size) + rest
    }

    private fun le32(v: Int) = byteArrayOf((v and 0xFF).toByte(), (v shr 8 and 0xFF).toByte(), (v shr 16 and 0xFF).toByte(), (v shr 24 and 0xFF).toByte())

    private fun le24(v: Int) = byteArrayOf((v and 0xFF).toByte(), (v shr 8 and 0xFF).toByte(), (v shr 16 and 0xFF).toByte())

    fun vp8x(width: Int, height: Int) = riff("VP8X", ByteArray(4) + le24(width - 1) + le24(height - 1) + ByteArray(8))

    fun vp8(width: Int, height: Int) = riff(
        "VP8 ",
        ByteArray(3) + byteArrayOf(0x9D.toByte(), 0x01, 0x2A) +
            byteArrayOf((width and 0xFF).toByte(), (width shr 8).toByte(), (height and 0xFF).toByte(), (height shr 8).toByte()) + ByteArray(8),
    )

    fun vp8l(width: Int, height: Int): ByteArray {
        val bits = (width - 1) or ((height - 1) shl 14)
        return riff("VP8L", byteArrayOf(0x2F, (bits and 0xFF).toByte(), (bits shr 8 and 0xFF).toByte(), (bits shr 16 and 0xFF).toByte(), (bits shr 24 and 0xFF).toByte()) + ByteArray(8))
    }
}
