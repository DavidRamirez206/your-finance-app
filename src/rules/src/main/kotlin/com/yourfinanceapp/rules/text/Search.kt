package com.yourfinanceapp.rules.text

/**
 * BR-XCT-012 (DEC-092): the query is split into fragments at spaces, ignoring repeated spaces and empty
 * fragments. A result matches when every fragment is a substring of at least one of its searched fields,
 * in any order, each in any field, ignoring letter case and accents (the `*_key` form, [TextKey]). One
 * character already searches; a query without fragments matches everything; results keep the given order.
 *
 * The app applies the same fragments in its database, as `like '%fragment%'` over the `*_key` columns
 * joined with `and`; [matches] is the reference both sides are tested against.
 */
object Search {
    private val spaces = Regex("\\s+")

    /** The fragments of [query]: at most 100 characters are read (BR-XCT-004), case and accents removed. */
    fun fragments(query: String): List<String> =
        TextKey.of(UserText.cut(query, TextLimits.QUERY)).split(spaces).filter { it.isNotEmpty() }

    /** Whether every fragment of [query] is in some field of [fields]; null fields are skipped. */
    fun matches(query: String, fields: List<String?>): Boolean {
        val wanted = fragments(query)
        if (wanted.isEmpty()) return true
        val keys = fields.mapNotNull { it?.let(TextKey::of) }
        return wanted.all { fragment -> keys.any { it.contains(fragment) } }
    }

    fun <T> filter(items: List<T>, query: String, fields: (T) -> List<String?>): List<T> {
        val wanted = fragments(query)
        if (wanted.isEmpty()) return items
        return items.filter { item ->
            val keys = fields(item).mapNotNull { it?.let(TextKey::of) }
            wanted.all { fragment -> keys.any { it.contains(fragment) } }
        }
    }
}
