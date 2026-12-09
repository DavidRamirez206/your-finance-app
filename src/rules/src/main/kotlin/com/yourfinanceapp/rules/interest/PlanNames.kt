package com.yourfinanceapp.rules.interest

import com.yourfinanceapp.rules.text.UserText

/** BR-PLN-014: the name of the planned payment an installment plan produces. */
object PlanNames {
    const val MAX_LENGTH = 30
    const val SEPARATOR = " · "

    /**
     * "<account> · <detail>", where [detail] is the note of the purchase or, without one, the name of its
     * category; the account name alone for loans and mortgages or when there is no detail. The detail is
     * cut so the whole name has at most 30 characters, and left out when nothing of it would fit.
     */
    fun of(accountName: String, detail: String? = null): String {
        // Cut by whole characters and emoji (BR-XCT-019), counted in code points.
        val account = UserText.cut(accountName.trim(), MAX_LENGTH)
        val room = MAX_LENGTH - UserText.length(account) - SEPARATOR.length
        val cut = UserText.cut(detail?.trim().orEmpty(), maxOf(room, 0)).trim()
        return if (cut.isEmpty()) account else account + SEPARATOR + cut
    }
}
