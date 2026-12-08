package com.yourfinanceapp.rules.text

import com.yourfinanceapp.rules.RuleResult
import java.text.Normalizer

/** Comparison key for names: trimmed, lowercase, without accents (BR-ACC-001, BR-CAT-003, BR-TAG-001). */
object TextKey {
    private val marks = Regex("\\p{M}+")

    fun of(text: String): String =
        Normalizer.normalize(text.trim(), Normalizer.Form.NFD).replace(marks, "").lowercase()

    fun sameName(a: String, b: String): Boolean = of(a) == of(b)
}

/** Text limits of BR-XCT-004: leading and trailing spaces are removed before validating. */
object TextLimits {
    const val NAME = 30
    const val PERSON_NAME = 50
    const val NOTE = 500
    const val QUERY = 100

    fun checkRequired(text: String, max: Int, ruleId: String): RuleResult<String> {
        val trimmed = text.trim()
        return when {
            trimmed.isEmpty() -> RuleResult.rejected(ruleId, "required")
            !SafeText.isSafe(trimmed) -> RuleResult.rejected(SafeText.RULE, "markup")
            trimmed.length > max -> RuleResult.rejected(ruleId, "at most $max characters")
            else -> RuleResult.ok(trimmed)
        }
    }

    fun checkOptional(text: String?, max: Int, ruleId: String): RuleResult<String?> {
        val trimmed = text?.trim().orEmpty()
        return when {
            trimmed.isEmpty() -> RuleResult.ok(null)
            !SafeText.isSafe(trimmed) -> RuleResult.rejected(SafeText.RULE, "markup")
            trimmed.length > max -> RuleResult.rejected(ruleId, "at most $max characters")
            else -> RuleResult.ok(trimmed)
        }
    }
}

/**
 * BR-XCT-018 (DEC-132): a text the user writes never carries code. Refused, never silently changed:
 * - markup: `<` followed by a letter, `/`, `!` or `?` (an HTML or XML tag, a comment, a declaration);
 * - script addresses: `javascript:`, `vbscript:` or `data:text/html`, also with spaces or letter case in between;
 * - numeric character references (`&#60;`, `&#x3c;`), the usual way to hide the above;
 * - control characters other than line break and tab, and the direction overrides that disguise text.
 * A `<` on its own ("a < b") is allowed.
 */
object SafeText {
    const val RULE = "BR-XCT-018"

    private val tag = Regex("<[A-Za-z/!?]")
    private val reference = Regex("&#[xX]?[0-9A-Fa-f]+;?")
    private val schemes = listOf("javascript:", "vbscript:", "data:text/html")

    fun isSafe(text: String): Boolean {
        if (text.any { forbidden(it) }) return false
        if (tag.containsMatchIn(text) || reference.containsMatchIn(text)) return false
        val squeezed = text.filterNot { it.isWhitespace() }.lowercase()
        return schemes.none { it in squeezed }
    }

    /** [RuleResult] form of [isSafe], for texts checked outside [TextLimits]. */
    fun check(text: String?): RuleResult<Unit> =
        if (text == null || isSafe(text)) RuleResult.ok(Unit) else RuleResult.rejected(RULE, "markup")

    private fun forbidden(c: Char): Boolean =
        (c < ' ' && c != '\n' && c != '\t') || c == '\u007F' || c in '\u202A'..'\u202E' || c in '\u2066'..'\u2069'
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
