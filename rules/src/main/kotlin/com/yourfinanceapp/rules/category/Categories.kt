package com.yourfinanceapp.rules.category

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.text.TextKey
import com.yourfinanceapp.rules.text.TextLimits

/** What an edit leaves stored: a default entry keeps no name of its own. */
data class CategoryChange(val name: String?, val nature: String, val icon: String)

/** Editing categories and subcategories (FR-CAT-004). */
object Categories {
    /** BR-CAT-001. */
    val NATURES = setOf("none", "must", "need", "want")

    /**
     * On a category the user created, name, nature and icon can change; the name is 1 to 30 characters
     * and unique among its siblings, ignoring letter case and accents (BR-CAT-003). On a default one only
     * the icon can: its name always comes from the catalog and its nature is fixed (BR-CAT-007).
     *
     * [name] is null when the edit does not name the category, which is the only form a default entry
     * accepts. [siblingNameKeys] are the keys ([TextKey]) of the other entries with the same parent and type.
     */
    fun checkEdit(
        isDefault: Boolean,
        currentNature: String,
        name: String?,
        nature: String,
        icon: String,
        siblingNameKeys: Set<String>,
    ): RuleResult<CategoryChange> {
        if (nature !in NATURES) return RuleResult.rejected("BR-CAT-001", "nature is none, must, need or want")
        if (isDefault) {
            if (name != null) return RuleResult.rejected("BR-CAT-007", "a default category cannot be renamed")
            if (nature != currentNature) return RuleResult.rejected("BR-CAT-007", "the nature of a default category is fixed")
            return RuleResult.ok(CategoryChange(null, currentNature, icon))
        }
        val clean = when (val checked = TextLimits.checkRequired(name.orEmpty(), TextLimits.NAME, "BR-CAT-003")) {
            is RuleResult.Rejected -> return checked
            is RuleResult.Ok -> checked.value
        }
        if (TextKey.of(clean) in siblingNameKeys) return RuleResult.rejected("BR-CAT-003", "another category at this level has this name")
        return RuleResult.ok(CategoryChange(clean, nature, icon))
    }
}
