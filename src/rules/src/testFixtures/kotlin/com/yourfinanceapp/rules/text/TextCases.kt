package com.yourfinanceapp.rules.text

/**
 * The texts of DEC-133, shared by the tests of the rules, the backend and the app, so all three are
 * checked against the same cases.
 */
object TextCases {
    const val FAMILY = "👨‍👩‍👧" // 👨‍👩‍👧
    const val TECHNOLOGIST = "👩‍💻" // 👩‍💻
    const val RAINBOW_FLAG = "🏳️‍🌈" // 🏳️‍🌈
    const val RED_HEART = "❤️" // ❤️
    const val KEYCAP_ONE = "1️⃣" // 1️⃣
    const val THUMBS_UP_MEDIUM = "👍🏽" // 👍🏽
    const val COLOMBIA = "🇨🇴" // 🇨🇴
    const val SCOTLAND = "🏴󠁧󠁢󠁳󠁣󠁴󠁿" // 🏴󠁧󠁢󠁳󠁣󠁴󠁿
    const val CAFE_NFC = "café"
    const val CAFE_NFD = "café"

    val emoji = listOf(FAMILY, TECHNOLOGIST, RAINBOW_FLAG, RED_HEART, KEYCAP_ONE, THUMBS_UP_MEDIUM, COLOMBIA, SCOTLAND)

    /** Accepted as names and as notes. */
    val acceptedNames = listOf("<3", "</3", "a < b", "x->y", "<<", "Rent & bills", "data: 5 GB", CAFE_NFC, CAFE_NFD) + emoji +
        emoji.map { "Family $it" }

    /** Accepted in notes and chat, refused in names (BR-XCT-020 line_break). */
    const val TWO_LINES = "First line\nsecond line"

    /** Refused everywhere as code (BR-XCT-018 markup). */
    val code = listOf(
        "<b>hola</b>", "<script>", "java\tscript:alert(1)", "ｊａｖａｓｃｒｉｐｔ:alert(1)",
        "&#60;b&#62;", "abc‮gpj.exe", "nul\u0000l", "bell\u0007", "c1\u0085",
    )

    /** Refused in names (BR-XCT-020 invisible): look like other names. */
    val invisibleInName = listOf("Comida​", "Co⁠mida", "﻿Comida", "Co­mida", "A‍B", "A️", "Flag󠁧")

    /** Blank names: only spaces or invisible characters. */
    val blankNames = listOf("   ", "  ", " ​ ")

    /** [count] code points made of emoji and letters, ending in a joined emoji. */
    fun ofCodePoints(count: Int): String {
        val unit = "ab$FAMILY" // 2 + 5 code points
        val builder = StringBuilder()
        while (builder.codePointCount(0, builder.length) + 7 <= count) builder.append(unit)
        while (builder.codePointCount(0, builder.length) < count) builder.append('x')
        return builder.toString()
    }
}
