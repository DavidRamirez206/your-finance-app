package com.yourfinanceapp.rules.text

import com.yourfinanceapp.rules.RuleResult
import java.text.BreakIterator
import java.text.Normalizer

/** Comparison key for names: trimmed, lowercase, without accents (BR-ACC-001, BR-CAT-003, BR-TAG-001). */
object TextKey {
    private val marks = Regex("\\p{M}+")

    fun of(text: String): String =
        Normalizer.normalize(text.trim(), Normalizer.Form.NFD).replace(marks, "").lowercase()

    fun sameName(a: String, b: String): Boolean = of(a) == of(b)
}

/**
 * What kind of text a field holds (BR-XCT-020, DEC-133).
 * - [NAME]: one line, shown to the user and often to others (names, titles, product names). No line breaks,
 *   no invisible characters outside an emoji sequence.
 * - [NOTE]: free text (notes, descriptions, report texts, chat): line breaks and tabs are allowed.
 */
enum class TextKind { NAME, NOTE }

/**
 * BR-XCT-004 and BR-XCT-019 (DEC-133): a text is normalized to NFC and trimmed, then checked; its length is
 * counted in Unicode code points, as PostgreSQL's `char_length` counts, so the device and the server agree.
 * The value returned is the one to store.
 */
object TextLimits {
    const val NAME = 30
    const val PERSON_NAME = 50
    const val NOTE = 500
    const val QUERY = 100

    /** A chat message (BR-CHT-001): 1 to 1,000 code points. */
    const val MESSAGE = 1000

    fun checkRequired(text: String, max: Int, ruleId: String, kind: TextKind = TextKind.NAME): RuleResult<String> {
        val clean = UserText.clean(text)
        val form = TextForm.check(clean, kind)
        return when {
            UserText.isBlank(clean) -> RuleResult.rejected(ruleId, "required")
            !SafeText.isSafe(clean) -> RuleResult.rejected(SafeText.RULE, "markup")
            form is RuleResult.Rejected -> form
            UserText.length(clean) > max -> RuleResult.rejected(ruleId, "at most $max characters")
            else -> RuleResult.ok(clean)
        }
    }

    fun checkOptional(text: String?, max: Int, ruleId: String, kind: TextKind = TextKind.NOTE): RuleResult<String?> {
        val clean = UserText.clean(text.orEmpty())
        if (UserText.isBlank(clean)) return RuleResult.ok(null)
        val form = TextForm.check(clean, kind)
        return when {
            !SafeText.isSafe(clean) -> RuleResult.rejected(SafeText.RULE, "markup")
            form is RuleResult.Rejected -> form
            UserText.length(clean) > max -> RuleResult.rejected(ruleId, "at most $max characters")
            else -> RuleResult.ok(clean)
        }
    }

    /** Whether [ruleId] is one of the rules every text answers with itself, not with its field's rule. */
    fun isTextRule(ruleId: String): Boolean = ruleId == SafeText.RULE || ruleId == TextForm.RULE
}

/** BR-XCT-019 (DEC-133): how texts are normalized, measured and cut, the same on the device and the server. */
object UserText {
    /** NFC, then trimmed. "é" typed as one character or as "e" + U+0301 is stored the same way. */
    fun clean(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFC).trim()

    /** Length in code points: 👨‍👩‍👧 counts 5, as in PostgreSQL. */
    fun length(text: String): Int = text.codePointCount(0, text.length)

    /** Empty, or only spaces and invisible characters. */
    fun isBlank(text: String): Boolean = text.codePoints().allMatch { Character.isWhitespace(it) || Character.isSpaceChar(it) || it in TextForm.INVISIBLE }

    /**
     * At most [maxCodePoints] code points of [text], never cutting a character, an emoji sequence or a
     * letter with its accents: the cut ends at the last whole grapheme that fits. [ellipsis] is added
     * when something was left out (and counts within the maximum).
     */
    fun cut(text: String, maxCodePoints: Int, ellipsis: String = ""): String {
        if (length(text) <= maxCodePoints) return text
        val room = maxCodePoints - length(ellipsis)
        if (room <= 0) return ""
        val graphemes = BreakIterator.getCharacterInstance()
        graphemes.setText(text)
        var end = 0
        var next = graphemes.next()
        while (next != BreakIterator.DONE && text.codePointCount(0, next) <= room) {
            end = next
            next = graphemes.next()
        }
        return text.substring(0, end).trimEnd() + ellipsis
    }
}

/**
 * BR-XCT-020 (DEC-133): the characters a text may contain, checked code point by code point (never by
 * UTF-16 unit, so emoji outside the basic plane are whole characters). An explicit list, never whole
 * Unicode categories, so emoji sequences that use format characters keep working.
 * - Every kind: C0 controls (U+0000–U+001F, line break and tab allowed in notes), U+007F, C1 controls
 *   (U+0080–U+009F) and the direction overrides U+202A–U+202E and U+2066–U+2069 are refused.
 * - Names: a line break or tab is refused, as are U+200B, U+2060, U+FEFF and U+00AD; U+200D (joiner) and
 *   U+FE0F (emoji presentation) only inside an emoji sequence; tag characters U+E0020–U+E007F only in a
 *   flag sequence that starts with U+1F3F4 and ends with U+E007F.
 */
object TextForm {
    const val RULE = "BR-XCT-020"
    private const val ZWJ = 0x200D
    private const val VS16 = 0xFE0F
    private const val KEYCAP = 0x20E3
    private const val BLACK_FLAG = 0x1F3F4
    private const val CANCEL_TAG = 0xE007F

    /** Invisible characters a name may not carry (also blank for [UserText.isBlank]). */
    val INVISIBLE = setOf(0x200B, 0x2060, 0xFEFF, 0x00AD)

    fun check(text: String, kind: TextKind): RuleResult<Unit> {
        val points = text.codePoints().toArray()
        for ((i, c) in points.withIndex()) {
            val lineBreak = c == '\n'.code || c == '\t'.code || c == '\r'.code
            if (lineBreak && kind == TextKind.NAME) return RuleResult.rejected(RULE, "line_break")
            if (c == '\r'.code) continue
            if (!lineBreak && isControl(c)) return RuleResult.rejected(SafeText.RULE, "markup")
            if (c in 0x202A..0x202E || c in 0x2066..0x2069) return RuleResult.rejected(SafeText.RULE, "markup")
            if (kind == TextKind.NAME && !allowedInName(points, i)) return RuleResult.rejected(RULE, "invisible")
        }
        return RuleResult.ok(Unit)
    }

    private fun isControl(c: Int) = c in 0x00..0x1F || c == 0x7F || c in 0x80..0x9F

    private fun allowedInName(points: IntArray, i: Int): Boolean {
        val c = points[i]
        return when {
            c in INVISIBLE -> false
            c == VS16 -> i > 0 && (Emoji.isPictographic(points[i - 1]) || Emoji.isKeycapBase(points[i - 1]))
            c == ZWJ -> {
                val before = (i - 1 downTo 0).firstOrNull { !Emoji.isExtender(points[it]) }?.let { points[it] }
                before != null && Emoji.isPictographic(before) && i + 1 < points.size && Emoji.isPictographic(points[i + 1])
            }
            c in 0xE0020..0xE007F -> {
                val start = (i downTo 0).firstOrNull { points[it] !in 0xE0020..0xE007F }
                val end = (i until points.size).firstOrNull { points[it] == CANCEL_TAG }
                start != null && points[start] == BLACK_FLAG && end != null
            }
            c == KEYCAP -> i > 0 && (points[i - 1] == VS16 || Emoji.isKeycapBase(points[i - 1]))
            else -> true
        }
    }
}

/** Enough of Unicode's emoji data to tell a real emoji sequence from a hidden character. */
object Emoji {
    fun isPictographic(c: Int): Boolean =
        c in 0x1F000..0x1FAFF || c in 0x2600..0x27BF || c in 0x2300..0x23FF || c in 0x2B00..0x2BFF ||
            c in 0x2190..0x21FF || c in 0x25A0..0x25FF || c in 0x2900..0x297F || c in 0x3030..0x303D ||
            c == 0x00A9 || c == 0x00AE || c == 0x203C || c == 0x2049 || c == 0x2122 || c == 0x2139 ||
            c == 0x24C2 || c == 0x3297 || c == 0x3299

    fun isKeycapBase(c: Int): Boolean = c in '0'.code..'9'.code || c == '#'.code || c == '*'.code

    /** Characters that extend the emoji before them: presentation selector, skin tones. */
    fun isExtender(c: Int): Boolean = c == 0xFE0F || c in 0x1F3FB..0x1F3FF
}

/**
 * BR-XCT-018 (DEC-132, DEC-133): a text the user writes never carries code. Refused, never changed:
 * - markup: `<` followed by a letter, `</` or `<?` followed by a letter, `<!` followed by a letter, `-` or
 *   `[` (an HTML or XML tag, comment, declaration or CDATA); "<3", "</3", "a < b", "x->y" and "<<" pass;
 * - script addresses: `javascript:`, `vbscript:` or `data:text/html`, also with spaces, letter case or
 *   full-width letters in between (checked on an NFKC copy that is never stored);
 * - numeric character references (`&#60;`, `&#x3c;`), the usual way to hide the above;
 * - the control and direction characters of [TextForm].
 */
object SafeText {
    const val RULE = "BR-XCT-018"

    private val tag = Regex("<[A-Za-z]|</[A-Za-z]|<\\?[A-Za-z]|<![A-Za-z\\-\\[]")
    private val reference = Regex("&#[xX]?[0-9A-Fa-f]+;?")
    private val schemes = listOf("javascript:", "vbscript:", "data:text/html")

    fun isSafe(text: String): Boolean {
        if (TextForm.check(text, TextKind.NOTE) is RuleResult.Rejected) return false
        if (tag.containsMatchIn(text)) return false
        val folded = Normalizer.normalize(text, Normalizer.Form.NFKC)
        if (reference.containsMatchIn(folded)) return false
        val squeezed = folded.codePoints().filter { !Character.isWhitespace(it) && !Character.isISOControl(it) }
            .collect(::StringBuilder, StringBuilder::appendCodePoint, StringBuilder::append).toString().lowercase()
        return schemes.none { it in squeezed }
    }

    /** [RuleResult] form of [isSafe], for texts checked outside [TextLimits]. */
    fun check(text: String?): RuleResult<Unit> =
        if (text == null || isSafe(text)) RuleResult.ok(Unit) else RuleResult.rejected(RULE, "markup")
}

/** Usernames (FR-AUT-007, FR-AUT-008, BR-AUT-007). */
object Usernames {
    private val valid = Regex("^[a-z0-9._]{3,30}$")

    fun isValid(username: String): Boolean = valid.matches(username)

    /** Checks a username the user typed; uniqueness ignores letter case. */
    fun check(candidate: String, isTaken: (String) -> Boolean): RuleResult<String> {
        val lower = candidate.trim().lowercase()
        return when {
            !isValid(lower) -> RuleResult.rejected("BR-AUT-007", "3–30 lowercase letters, digits, dots or underscores")
            isTaken(lower) -> RuleResult.rejected("BR-AUT-007", "username already taken")
            else -> RuleResult.ok(lower)
        }
    }

    /** "Ana" + "Pérez" → "ana.perez"; if taken, "ana.perez2", "ana.perez3"… (AC-AUT-007-01, AC-AUT-007-02). */
    fun generate(firstName: String, lastName: String, isTaken: (String) -> Boolean): String {
        fun part(text: String) = TextKey.of(text).replace(Regex("[^a-z0-9]+"), "")
        var base = listOf(part(firstName), part(lastName)).filter { it.isNotEmpty() }.joinToString(".")
        if (base.length < 3) base = (base + "user").take(30)
        base = base.take(28)
        if (!isTaken(base)) return base
        var n = 2
        while (true) {
            val candidate = base.take(30 - n.toString().length) + n
            if (!isTaken(candidate)) return candidate
            n++
        }
    }
}
