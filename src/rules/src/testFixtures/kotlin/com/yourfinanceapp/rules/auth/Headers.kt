package com.yourfinanceapp.rules.auth

/** First bytes of each picture type, for the content checks of the profile photo. */
object Headers {
    val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) + ByteArray(60)
    val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) + ByteArray(56)
    val heic = ByteArray(4) + "ftypheic".toByteArray() + ByteArray(52)
    val gif = "GIF89a".toByteArray() + ByteArray(58)

    /** An `ftyp` box with its major brand and one compatible brand. */
    fun ftyp(major: String, compatible: String): ByteArray =
        byteArrayOf(0, 0, 0, 20) + "ftyp$major".toByteArray() + ByteArray(4) + compatible.toByteArray() + ByteArray(44)
}
