package com.yourfinanceapp.rules.text

/**
 * BR-XCT-012 (DEC-089): a result matches when one of its searched texts contains the query as typed, its
 * words together and in that order, ignoring letter case and accents. Consecutive spaces count as one and
 * leading and trailing spaces are ignored. An empty query matches everything; results keep the given order.
 */
object Search {
    private val spaces = Regex("\\s+")

    /** The query as it is compared: at most 100 characters (BR-XCT-004), case and accents removed. */
    fun key(text: String): String = TextKey.of(text).replace(spaces, " ")

    fun matches(query: String, texts: List<String?>): Boolean {
        val wanted = key(query.take(TextLimits.QUERY))
        return wanted.isEmpty() || texts.any { it != null && key(it).contains(wanted) }
    }

    fun <T> filter(items: List<T>, query: String, texts: (T) -> List<String?>): List<T> =
        items.filter { matches(query, texts(it)) }
}
