package com.yourfinanceapp.rules.auth

import com.yourfinanceapp.rules.RuleResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull

/** Registration and the profile photo, at the edges: each field refused on its own, each malformed file. */
class AccountEdgesTest {
    private fun reason(result: RuleResult<*>) = assertIs<RuleResult.Rejected>(result).violation.let { it.ruleId to it.detail }

    private val valid = Registration("Ana", "Pérez", "ana@example.com", "secret123", "secret123", "co", "cop")

    @Test
    fun `BR-AUT-001 BR-AUT-002 registration names the first field that is wrong`() {
        val ok = assertIs<RuleResult.Ok<Registration>>(Credentials.checkRegistration(valid.copy(firstName = " Ana ", email = " ana@example.com "))).value
        assertEquals(listOf("Ana", "ana@example.com", "CO", "COP"), listOf(ok.firstName, ok.email, ok.country, ok.localCurrency))
        fun refused(input: Registration) = reason(Credentials.checkRegistration(input))
        assertEquals("BR-AUT-002" to "firstName", refused(valid.copy(firstName = " ")))
        assertEquals("BR-AUT-002" to "firstName", refused(valid.copy(firstName = "a".repeat(51))))
        assertEquals("BR-AUT-002" to "lastName", refused(valid.copy(lastName = "")))
        assertEquals("BR-XCT-018" to "markup", refused(valid.copy(firstName = "<b>Ana")))
        assertEquals("BR-XCT-020" to "line_break", refused(valid.copy(lastName = "Pé\nrez")))
        assertEquals("BR-AUT-001" to "email", refused(valid.copy(email = "  ")))
        assertEquals("BR-AUT-004" to "length", refused(valid.copy(password = "short1", confirmation = "short1")))
        assertEquals("BR-AUT-004" to "digit", refused(valid.copy(password = "nodigitshere", confirmation = "nodigitshere")))
        assertEquals("BR-AUT-003" to "confirmation", refused(valid.copy(confirmation = "secret124")))
        for (country in listOf(null, "", "C", "COL", "c1")) assertEquals("BR-AUT-001" to "country", refused(valid.copy(country = country)), "$country")
        for (currency in listOf(null, "", "CO", "PESO", "c0p")) assertEquals("BR-AUT-001" to "localCurrency", refused(valid.copy(localCurrency = currency)), "$currency")
    }

    @Test
    fun `BR-AUT-001 BR-AUT-004 emails and passwords at their limits`() {
        val longest = "a".repeat(254 - "@example.com".length) + "@example.com"
        assertEquals(longest, assertIs<RuleResult.Ok<String>>(Credentials.checkEmail(longest)).value)
        assertEquals("BR-AUT-002" to "email", reason(Credentials.checkEmail("a$longest")))
        for (email in listOf("ana", "ana@example", "ana @example.com", "ana@@example.com", "<ana>@example.com", "ana@exa>mple.com", "javascript:x@example.com")) {
            assertEquals("BR-AUT-001" to "email", reason(Credentials.checkEmail(email)), email)
        }
        assertIs<RuleResult.Ok<*>>(Credentials.checkPassword("a".repeat(7) + "1"))
        assertIs<RuleResult.Ok<*>>(Credentials.checkPassword("a".repeat(63) + "1"))
        assertEquals("BR-AUT-004" to "length", reason(Credentials.checkPassword("a".repeat(6) + "1")))
        assertEquals("BR-AUT-004" to "length", reason(Credentials.checkPassword("a".repeat(64) + "1")))
    }

    @Test
    fun `AC-AUT-014-08 what a file is comes from its first bytes, also when they are cut short`() {
        assertEquals("image/jpeg", ProfilePhotos.sniff(Headers.jpeg))
        assertEquals("image/png", ProfilePhotos.sniff(Headers.png))
        assertEquals("image/webp", ProfilePhotos.sniff(WebpSamples.stored()))
        assertEquals("image/heic", ProfilePhotos.sniff(Headers.heic))
        assertEquals("image/heic", ProfilePhotos.sniff(Headers.ftyp("isom", "heix")))
        assertEquals("image/avif", ProfilePhotos.sniff(Headers.ftyp("mif1", "avif")))
        assertEquals("image/avif", ProfilePhotos.sniff(Headers.ftyp("avis", "mif1")))
        assertNull(ProfilePhotos.sniff(Headers.ftyp("isom", "mp42")))
        assertNull(ProfilePhotos.sniff(Headers.gif))
        assertNull(ProfilePhotos.sniff(ByteArray(0)))
        // Half a signature is not a signature.
        assertNull(ProfilePhotos.sniff(byteArrayOf(0xFF.toByte())))
        assertNull(ProfilePhotos.sniff(byteArrayOf(0xFF.toByte(), 0xD8.toByte())))
        assertNull(ProfilePhotos.sniff(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x00)))
        assertNull(ProfilePhotos.sniff(byteArrayOf(0xFF.toByte(), 0x00, 0xFF.toByte())))
        assertNull(ProfilePhotos.sniff(Headers.png.copyOf(7)))
        assertNull(ProfilePhotos.sniff("RIFF".toByteArray() + ByteArray(4) + "WAVE".toByteArray()))
        assertNull(ProfilePhotos.sniff("RIFF".toByteArray() + ByteArray(4)))
        assertNull(ProfilePhotos.sniff("JUNK".toByteArray() + ByteArray(4) + "WEBP".toByteArray()))
        // An ftyp box that says it is shorter or longer than the bytes there are.
        assertEquals("image/heic", ProfilePhotos.sniff(ByteArray(4) + "ftypheic".toByteArray()))
        assertEquals("image/heic", ProfilePhotos.sniff(byteArrayOf(0, 0, 4, 0) + "ftypisom".toByteArray() + ByteArray(4) + "heic".toByteArray()))
    }

    @Test
    fun `AC-AUT-014-09 the picked file - size, device and a WebP that lies about its length`() {
        val webp = WebpSamples.stored()
        assertEquals("image/webp", assertIs<RuleResult.Ok<String>>(ProfilePhotos.checkSource(webp.size.toLong(), 34, webp.copyOf(ProfilePhotos.HEADER_BYTES))).value)
        assertEquals("BR-AUT-011" to "content", reason(ProfilePhotos.checkSource(webp.size + 1L, 34, webp)))
        assertEquals("BR-AUT-011" to "content", reason(ProfilePhotos.checkSource(webp.size - 1L, 34, webp)))
        assertEquals("BR-AUT-011" to "content", reason(ProfilePhotos.checkSource(10, 34, Headers.gif)))
        assertEquals("BR-AUT-011" to "format", reason(ProfilePhotos.checkSource(10, 34, Headers.ftyp("avif", "mif1"))))
        assertEquals("BR-AUT-011" to "unsupported_device", reason(ProfilePhotos.checkSource(10, 27, Headers.heic)))
        assertEquals("image/heic", assertIs<RuleResult.Ok<String>>(ProfilePhotos.checkSource(10, 28, Headers.heic)).value)
        assertIs<RuleResult.Ok<*>>(ProfilePhotos.checkSource(ProfilePhotos.SOURCE_MAX_BYTES, 34, Headers.jpeg))
        assertEquals("BR-AUT-011" to "size", reason(ProfilePhotos.checkSource(ProfilePhotos.SOURCE_MAX_BYTES + 1, 34, Headers.png)))
        // An old device and a JPEG: the device only matters for HEIC.
        assertIs<RuleResult.Ok<*>>(ProfilePhotos.checkSource(10, 21, Headers.jpeg))
    }

    @Test
    fun `AC-AUT-014-10 declared pixels and how much to reduce while decoding`() {
        assertIs<RuleResult.Ok<*>>(ProfilePhotos.checkPixels(20_000, 10_000))
        assertEquals("BR-AUT-011" to "pixels", reason(ProfilePhotos.checkPixels(20_000, 10_001)))
        assertEquals("BR-AUT-011" to "pixels", reason(ProfilePhotos.checkPixels(Int.MAX_VALUE, Int.MAX_VALUE)))
        for ((w, h) in listOf(0 to 10, 10 to 0, -1 to 10, 10 to -1)) assertEquals("BR-AUT-011" to "content", reason(ProfilePhotos.checkPixels(w, h)))
        assertEquals(1, ProfilePhotos.sampleSize(512, 512))
        assertEquals(1, ProfilePhotos.sampleSize(1023, 4000))
        assertEquals(2, ProfilePhotos.sampleSize(1024, 4000))
        assertEquals(8, ProfilePhotos.sampleSize(4096, 8000))
        assertEquals(1, ProfilePhotos.sampleSize(100, 100))
    }

    @Test
    fun `AC-AUT-014-11 what is stored - each way a file is not a still 512 by 512 WebP without metadata`() {
        fun stored(bytes: ByteArray) = ProfilePhotos.checkStored(bytes)
        assertIs<RuleResult.Ok<*>>(stored(WebpSamples.stored()))
        assertIs<RuleResult.Ok<*>>(stored(WebpSamples.vp8(512, 512)))
        assertIs<RuleResult.Ok<*>>(stored(WebpSamples.vp8l(512, 512)))
        assertIs<RuleResult.Ok<*>>(stored(WebpSamples.vp8x(512, 512, 0x10)))
        assertEquals("BR-AUT-011" to "dimensions", reason(stored(WebpSamples.vp8(512, 511))))
        assertEquals("BR-AUT-011" to "dimensions", reason(stored(WebpSamples.vp8l(513, 512))))
        assertEquals("BR-AUT-011" to "size", reason(stored(ByteArray(ProfilePhotos.STORED_MAX_BYTES + 1))))
        assertEquals("BR-AUT-011" to "format", reason(stored(ByteArray(0))))
        assertEquals("BR-AUT-011" to "format", reason(stored(ByteArray(29))))
        assertEquals("BR-AUT-011" to "format", reason(stored(Headers.jpeg)))
        assertEquals("BR-AUT-011" to "format", reason(stored("RIFF".toByteArray() + ByteArray(4) + "WAVE".toByteArray() + ByteArray(40))))
        // Unknown first chunk, and lossy or lossless data without their start codes.
        assertEquals("BR-AUT-011" to "format", reason(stored(WebpSamples.riff(WebpSamples.chunk("ALPH", ByteArray(20))))))
        val lossy = WebpSamples.vp8(512, 512)
        for (at in 23..25) assertEquals("BR-AUT-011" to "format", reason(stored(lossy.clone().also { it[at] = 0 })), "byte $at")
        assertEquals("BR-AUT-011" to "format", reason(stored(WebpSamples.vp8l(512, 512).also { it[20] = 0 })))
        // Bytes after the image, a length that does not match and a chunk that runs past the end.
        assertEquals("BR-AUT-011" to "format", reason(stored(WebpSamples.stored() + ByteArray(2))))
        assertEquals("BR-AUT-011" to "format", reason(stored(WebpSamples.stored().also { it[4] = (it[4] + 2).toByte() })))
        val overrun = WebpSamples.stored().let { it + "JUNK".toByteArray() + WebpSamples.le32(100) }.also { it[4] = (it[4] + 8).toByte() }
        assertEquals("BR-AUT-011" to "format", reason(stored(overrun)))
        val negative = WebpSamples.stored().let { it + "JUNK".toByteArray() + WebpSamples.le32(-8) }.also { it[4] = (it[4] + 8).toByte() }
        assertEquals("BR-AUT-011" to "format", reason(stored(negative)))
        val trailing = WebpSamples.stored().let { it + ByteArray(4) }.also { it[4] = (it[4] + 4).toByte() }
        assertEquals("BR-AUT-011" to "format", reason(stored(trailing)))
        // Animation and metadata, as chunks and as flags.
        assertEquals("BR-AUT-011" to "animated", reason(stored(WebpSamples.vp8x(512, 512, 0, WebpSamples.chunk("ANIM", ByteArray(6))))))
        assertEquals("BR-AUT-011" to "animated", reason(stored(WebpSamples.vp8x(512, 512, 0, WebpSamples.chunk("ANMF", ByteArray(16))))))
        assertEquals("BR-AUT-011" to "animated", reason(stored(WebpSamples.vp8x(512, 512, 0x02))))
        assertEquals("BR-AUT-011" to "metadata", reason(stored(WebpSamples.vp8x(512, 512, 0, WebpSamples.chunk("EXIF", ByteArray(5))))))
        assertEquals("BR-AUT-011" to "metadata", reason(stored(WebpSamples.vp8x(512, 512, 0, WebpSamples.chunk("XMP ", ByteArray(4))))))
        assertEquals("BR-AUT-011" to "metadata", reason(stored(WebpSamples.vp8x(512, 512, 0x04))))
        assertEquals("BR-AUT-011" to "metadata", reason(stored(WebpSamples.vp8x(512, 512, 0x08))))
        assertNull(ProfilePhotos.chunks("RIFF".toByteArray() + ByteArray(4) + "WEBP".toByteArray()))
    }

    @Test
    fun `DEC-100 the square that shows stays inside the image`() {
        assertEquals(Square(100, 0, 200), ProfilePhotos.centered(400, 200))
        assertEquals(Square(0, 50, 200), ProfilePhotos.centered(200, 300))
        assertEquals(Square(0, 0, 200), ProfilePhotos.crop(400, 200, -50, -50))
        assertEquals(Square(200, 0, 200), ProfilePhotos.crop(400, 200, 999, 999))
        assertEquals(Square(0, 100, 200), ProfilePhotos.crop(200, 300, 10, 500))
        assertFailsWith<IllegalArgumentException> { ProfilePhotos.crop(0, 10, 0, 0) }
        assertFailsWith<IllegalArgumentException> { ProfilePhotos.crop(10, 0, 0, 0) }
    }
}
