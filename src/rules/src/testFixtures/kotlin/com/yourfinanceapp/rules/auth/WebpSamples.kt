package com.yourfinanceapp.rules.auth

/**
 * WebP files built chunk by chunk, enough for the checks that read headers and chunks (never decoded):
 * shared by the tests of the rules, the backend and the app.
 */
object WebpSamples {
    fun le32(v: Int) = byteArrayOf((v and 0xFF).toByte(), (v shr 8 and 0xFF).toByte(), (v shr 16 and 0xFF).toByte(), (v shr 24 and 0xFF).toByte())

    private fun le24(v: Int) = byteArrayOf((v and 0xFF).toByte(), (v shr 8 and 0xFF).toByte(), (v shr 16 and 0xFF).toByte())

    /** One chunk, padded to an even length as the format requires. */
    fun chunk(name: String, payload: ByteArray): ByteArray =
        name.toByteArray(Charsets.US_ASCII) + le32(payload.size) + payload + (if (payload.size % 2 == 1) byteArrayOf(0) else byteArrayOf())

    /** A RIFF file whose length field covers exactly [chunks]. */
    fun riff(vararg chunks: ByteArray): ByteArray {
        val body = chunks.fold("WEBP".toByteArray()) { acc, c -> acc + c }
        return "RIFF".toByteArray() + le32(body.size) + body
    }

    private val image = chunk("VP8L", byteArrayOf(0x2F, 0, 0, 0, 0, 0))

    /** Extended format; [flags]: 0x02 animation, 0x04 XMP, 0x08 EXIF, 0x10 alpha. */
    fun vp8x(width: Int, height: Int, flags: Int = 0, vararg extra: ByteArray): ByteArray =
        riff(chunk("VP8X", byteArrayOf(flags.toByte(), 0, 0, 0) + le24(width - 1) + le24(height - 1)), image, *extra)

    fun vp8(width: Int, height: Int): ByteArray =
        riff(chunk("VP8 ", byteArrayOf(0, 0, 0, 0x9D.toByte(), 0x01, 0x2A) + byteArrayOf((width and 0xFF).toByte(), (width shr 8).toByte(), (height and 0xFF).toByte(), (height shr 8).toByte())))

    fun vp8l(width: Int, height: Int): ByteArray {
        val bits = (width - 1) or ((height - 1) shl 14)
        return riff(chunk("VP8L", byteArrayOf(0x2F) + le32(bits) + ByteArray(8)))
    }

    /** A 512 × 512 photo as the app sends it. */
    fun stored(): ByteArray = vp8x(ProfilePhotos.SIDE, ProfilePhotos.SIDE)
}
