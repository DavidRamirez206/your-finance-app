package com.yourfinanceapp.rules.debt

import com.yourfinanceapp.rules.text.TextLimits
import com.yourfinanceapp.rules.text.UserText

/** DEC-174: the note of a new debt starts with its automatic description. */
object DebtNotes {
    /**
     * The automatic description, then the user's own note after a line break; only the description when
     * the user wrote nothing. Null when both do not fit in [max] characters: the user then chooses.
     */
    fun combine(automatic: String, own: String?, max: Int = TextLimits.NOTE): String? {
        val mine = own?.trim().orEmpty()
        val note = if (mine.isEmpty()) automatic.trim() else "${automatic.trim()}\n$mine"
        return note.takeIf { UserText.length(it) <= max }
    }
}
