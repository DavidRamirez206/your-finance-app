package com.yourfinanceapp.rules.text

/**
 * BR-XCT-012: the query is split into words by spaces; a result matches when any of its texts contains
 * any of the words, ignoring letter case and accents; results matching more words come first. An empty
 * query matches everything, in the given order.
 */
object Search {
    fun words(query: String): List<String> =
        TextKey.of(query.take(TextLimits.QUERY)).split(' ').filter { it.isNotEmpty() }.distinct()

    /** How many words of [query] appear in [texts]; 0 means no match. */
    fun score(query: String, texts: List<String?>): Int {
        val keys = texts.filterNotNull().map(TextKey::of)
        return words(query).count { word -> keys.any { it.contains(word) } }
    }

    fun <T> filter(items: List<T>, query: String, texts: (T) -> List<String?>): List<T> {
        if (words(query).isEmpty()) return items
        return items.map { it to score(query, texts(it)) }
            .filter { it.second > 0 }
            .sortedByDescending { it.second } // stable: equal scores keep the given order
            .map { it.first }
    }
}
