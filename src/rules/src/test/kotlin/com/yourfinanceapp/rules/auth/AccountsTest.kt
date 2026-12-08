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
    fun `AC-AUT-014-03 too large`() {
        assertEquals("BR-AUT-011" to "size", rejected(ProfilePhotos.checkSource(12L * 1024 * 1024, 34, Headers.jpeg)))
        assertEquals("image/jpeg", assertIs<RuleResult.Ok<String>>(ProfilePhotos.checkSource(10L * 1024 * 1024, 34, Headers.jpeg)).value)
    }

    @Test
    fun `AC-AUT-014-07 the content decides the type, never the name or the declared type`() {
        // A script, an SVG or an HTML page renamed to .jpg.
        for (fake in listOf("<script>alert(1)</script>", "<?xml version=\"1.0\"?><svg/>", "<!DOCTYPE html><html>", "")) {
            assertEquals("BR-AUT-011" to "content", rejected(ProfilePhotos.checkSource(1000, 34, fake.toByteArray())))
        }
        assertEquals("BR-AUT-011" to "content", rejected(ProfilePhotos.checkSource(1000, 34, Headers.gif)))
        assertEquals("image/png", assertIs<RuleResult.Ok<String>>(ProfilePhotos.checkSource(1000, 26, Headers.png)).value)
        assertEquals("image/webp", assertIs<RuleResult.Ok<String>>(ProfilePhotos.checkSource(WebpSamples.stored().size.toLong(), 34, WebpSamples.stored())).value)
    }

    @Test
    fun `AC-AUT-014-08 HEIC by its brands, from Android 9, and AVIF refused`() {
        assertEquals("image/heic", ProfilePhotos.sniff(Headers.heic))
        assertEquals("image/heic", ProfilePhotos.sniff(Headers.ftyp("mif1", "heic")))
        assertEquals("image/avif", ProfilePhotos.sniff(Headers.ftyp("mif1", "avif")))
        assertEquals("image/avif", ProfilePhotos.sniff(Headers.ftyp("avif", "mif1")))
        assertEquals(null, ProfilePhotos.sniff(Headers.ftyp("isom", "mp41")))
        assertIs<RuleResult.Ok<*>>(ProfilePhotos.checkSource(1000, 28, Headers.heic))
        assertEquals("BR-AUT-011" to "unsupported_device", rejected(ProfilePhotos.checkSource(1000, 27, Headers.heic)))
        assertEquals("BR-AUT-011" to "format", rejected(ProfilePhotos.checkSource(1000, 34, Headers.ftyp("mif1", "avif"))))
    }

    @Test
    fun `AC-AUT-014-09 a WebP whose RIFF length is not its size is refused, on the device and on the server`() {
        val photo = WebpSamples.stored()
        assertEquals("BR-AUT-011" to "content", rejected(ProfilePhotos.checkSource(photo.size + 10L, 34, photo)))
        val lying = photo.copyOf().also { it[4] = (it[4] + 2).toByte() }
        assertEquals("BR-AUT-011" to "format", rejected(ProfilePhotos.checkStored(lying)))
        assertEquals("BR-AUT-011" to "format", rejected(ProfilePhotos.checkStored(photo + "<script>alert(1)</script>".toByteArray())))
        // Chunks that do not fill the file (a length that runs past the end).
        val broken = WebpSamples.riff(WebpSamples.chunk("VP8X", ByteArray(10)).also { it[4] = 40 })
        assertEquals("BR-AUT-011" to "format", rejected(ProfilePhotos.checkStored(broken)))
        assertEquals(null, ProfilePhotos.chunks(WebpSamples.riff()))
    }

    @Test
    fun `AC-AUT-014-10 a giant image is refused before decoding, and big photos are decoded reduced`() {
        assertEquals("BR-AUT-011" to "pixels", rejected(ProfilePhotos.checkPixels(30_000, 30_000)))
        assertIs<RuleResult.Ok<*>>(ProfilePhotos.checkPixels(16_320, 12_240)) // a 200 MP phone photo
        assertEquals("BR-AUT-011" to "pixels", rejected(ProfilePhotos.checkPixels(16_321, 12_255)))
        assertEquals("BR-AUT-011" to "content", rejected(ProfilePhotos.checkPixels(0, 10)))
        assertEquals("BR-AUT-011" to "content", rejected(ProfilePhotos.checkPixels(10, -1)))
        assertEquals(1, ProfilePhotos.sampleSize(1000, 800))
        assertEquals(2, ProfilePhotos.sampleSize(2048, 1024))
        assertEquals(16, ProfilePhotos.sampleSize(16_320, 12_240))
        assertEquals(1, ProfilePhotos.sampleSize(300, 300))
    }

    @Test
    fun `AC-AUT-014-11 the server stores only a still 512 by 512 WebP without metadata`() {
        assertIs<RuleResult.Ok<*>>(ProfilePhotos.checkStored(WebpSamples.stored()))
        assertIs<RuleResult.Ok<*>>(ProfilePhotos.checkStored(WebpSamples.vp8x(512, 512, flags = 0x10)))
        assertEquals("BR-AUT-011" to "dimensions", rejected(ProfilePhotos.checkStored(WebpSamples.vp8x(640, 512))))
        assertEquals(512 to 512, ProfilePhotos.webpSize(WebpSamples.vp8l(512, 512)))
        assertEquals(512 to 512, ProfilePhotos.webpSize(WebpSamples.vp8(512, 512)))
        assertEquals("BR-AUT-011" to "format", rejected(ProfilePhotos.checkStored(ByteArray(100))))
        assertEquals("BR-AUT-011" to "size", rejected(ProfilePhotos.checkStored(WebpSamples.stored() + ByteArray(1024 * 1024))))
        assertEquals("BR-AUT-011" to "animated", rejected(ProfilePhotos.checkStored(WebpSamples.vp8x(512, 512, flags = 0x02))))
        assertEquals("BR-AUT-011" to "animated", rejected(ProfilePhotos.checkStored(WebpSamples.vp8x(512, 512, 0, WebpSamples.chunk("ANIM", ByteArray(6))))))
        assertEquals("BR-AUT-011" to "metadata", rejected(ProfilePhotos.checkStored(WebpSamples.vp8x(512, 512, flags = 0x08))))
        assertEquals("BR-AUT-011" to "metadata", rejected(ProfilePhotos.checkStored(WebpSamples.vp8x(512, 512, flags = 0x04))))
        assertEquals("BR-AUT-011" to "metadata", rejected(ProfilePhotos.checkStored(WebpSamples.vp8x(512, 512, 0, WebpSamples.chunk("EXIF", "GPS 4.6N".toByteArray())))))
        assertEquals("BR-AUT-011" to "metadata", rejected(ProfilePhotos.checkStored(WebpSamples.vp8x(512, 512, 0, WebpSamples.chunk("XMP ", "<x/>".toByteArray())))))
    }
}
