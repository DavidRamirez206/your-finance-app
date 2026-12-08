package com.yourfinanceapp.rules.category

import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.text.TextKey
import com.yourfinanceapp.rules.text.TextLimits

/** What an edit leaves stored: a default entry keeps no name of its own. */
data class CategoryChange(val name: String?, val nature: String, val icon: String)

/** A new category or subcategory, as it is stored. */
data class NewCategory(val name: String, val nature: String, val icon: String)

/** Creating and editing categories and subcategories (FR-CAT-002, FR-CAT-003, FR-CAT-004). */
object Categories {
    /** BR-CAT-001. */
    val NATURES = setOf("none", "must", "need", "want")

    /**
     * The keys a new or renamed name must not match (BR-CAT-003): the names of the user's own siblings,
     * and both the English and the Spanish name of every default sibling, whatever the current language.
     */
    fun siblingKeys(ownNames: Collection<String>, defaultNames: Collection<String>): Set<String> =
        (ownNames + defaultNames).map(TextKey::of).toSet()

    /**
     * FR-CAT-002, FR-CAT-003: a category, or a subcategory of a top-level category of the same type
     * (BR-CAT-002, BR-CAT-008), with a name of 1 to 30 characters not used by a sibling (BR-CAT-003).
     */
    fun checkCreate(
        name: String,
        nature: String,
        icon: String,
        siblingNameKeys: Set<String>,
        parentIsTopLevel: Boolean = true,
        parentHasSameType: Boolean = true,
    ): RuleResult<NewCategory> {
        if (!parentIsTopLevel) return RuleResult.rejected("BR-CAT-002", "a subcategory cannot have subcategories")
        if (!parentHasSameType) return RuleResult.rejected("BR-CAT-008", "a subcategory has the type of its category")
        if (nature !in NATURES) return RuleResult.rejected("BR-CAT-001", "nature is none, must, need or want")
        val clean = when (val checked = checkName(name, siblingNameKeys)) {
            is RuleResult.Rejected -> return checked
            is RuleResult.Ok -> checked.value
        }
        return RuleResult.ok(NewCategory(clean, nature, icon))
    }

    private fun checkName(name: String, siblingNameKeys: Set<String>): RuleResult<String> {
        val clean = when (val checked = TextLimits.checkRequired(name, TextLimits.NAME, "BR-CAT-003")) {
            is RuleResult.Rejected -> return checked
            is RuleResult.Ok -> checked.value
        }
        if (TextKey.of(clean) in siblingNameKeys) return RuleResult.rejected("BR-CAT-003", "another category at this level has this name")
        return RuleResult.ok(clean)
    }

    /**
     * On a category the user created, name, nature and icon can change; the name is 1 to 30 characters
     * and unique among its siblings, ignoring letter case and accents (BR-CAT-003). On a default one only
     * the icon can: its name always comes from the catalog and its nature is fixed (BR-CAT-007).
     *
     * [name] is null when the edit does not name the category, which is the only form a default entry
     * accepts. [siblingNameKeys] come from [siblingKeys], without the entry being edited.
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
        val clean = when (val checked = checkName(name.orEmpty(), siblingNameKeys)) {
            is RuleResult.Rejected -> return checked
            is RuleResult.Ok -> checked.value
        }
        return RuleResult.ok(CategoryChange(clean, nature, icon))
    }
}
