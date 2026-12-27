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
        // DEC-176: a default category or subcategory is never edited; it can still be hidden.
        if (isDefault) return RuleResult.rejected("BR-CAT-009", "default")
        val clean = when (val checked = checkName(name.orEmpty(), siblingNameKeys)) {
            is RuleResult.Rejected -> return checked
            is RuleResult.Ok -> checked.value
        }
        return RuleResult.ok(CategoryChange(clean, nature, icon))
    }

    /** BR-CAT-005: size and window of the most frequent list. */
    const val MOST_FREQUENT_SIZE = 5
    const val MOST_FREQUENT_DAYS = 90L

    /**
     * BR-CAT-004: refused while a transaction (deleted ones too), planned payment or budget references it,
     * or while it has subcategories; the detail suggests hiding it instead.
     */
    fun checkDelete(references: CategoryReferences, isDefault: Boolean = false): RuleResult<Unit> = when {
        // DEC-176: a default category or subcategory is never deleted.
        isDefault -> RuleResult.rejected("BR-CAT-009", "default")
        references.subcategories > 0 -> RuleResult.rejected("BR-CAT-004", "has_subcategories")
        !references.none -> RuleResult.rejected("BR-CAT-004", "in_use")
        else -> RuleResult.ok(Unit)
    }

    /**
     * BR-CAT-006: showing a subcategory of a hidden category is not possible; hiding a category hides its
     * subcategories (the caller applies it to them).
     */
    fun checkVisibility(visible: Boolean, parentVisible: Boolean?): RuleResult<Boolean> =
        if (visible && parentVisible == false) RuleResult.rejected("BR-CAT-006", "parent_hidden") else RuleResult.ok(visible)

    /**
     * BR-CAT-005: up to 5 visible categories or subcategories of [type] most used in [uses] since
     * [today] minus 89 days; ties by most recent use. [uses] holds the category and local date of each
     * transaction that is not deleted.
     */
    fun mostFrequent(uses: Collection<CategoryUse>, offered: Set<String>, today: java.time.LocalDate): List<String> {
        val since = today.minusDays(MOST_FREQUENT_DAYS - 1)
        return uses.filter { it.categoryId in offered && !it.date.isBefore(since) && !it.date.isAfter(today) }
            .groupBy { it.categoryId }
            .map { (id, list) -> Triple(id, list.size, list.maxOf { it.date }) }
            .sortedWith(compareByDescending<Triple<String, Int, java.time.LocalDate>> { it.second }.thenByDescending { it.third })
            .take(MOST_FREQUENT_SIZE)
            .map { it.first }
    }

    /** BR-CAT-006, BR-CAT-008: offered for a new record of [type] when it serves for it and is visible, with a visible parent. */
    fun offered(type: String, visible: Boolean, parentVisible: Boolean?, categoryType: String, both: Boolean = false): Boolean =
        serves(type, categoryType, both) && visible && parentVisible != false

    /** BR-CAT-011: whether a category of [categoryType], or one for [both], serves a record of [type]. */
    fun serves(type: String, categoryType: String, both: Boolean): Boolean = both || categoryType == type

    /** BR-CAT-011: the type a category has in a record of [type]: that one when it is for [both], its own otherwise. */
    fun typeIn(type: String, categoryType: String, both: Boolean): String = if (both) type else categoryType

    /**
     * BR-CAT-011: what a category serves for changes at any time, unless a record that has it, or one of its
     * subcategories, would be left out; [usedIn] holds the types of those records, a budget being an expense one.
     */
    fun checkServes(type: String, both: Boolean, usedIn: Set<String>): RuleResult<Unit> =
        if (usedIn.all { serves(it, type, both) }) RuleResult.ok(Unit) else RuleResult.rejected("BR-CAT-011", "used_in_other_type")
}

/** What references a category (BR-CAT-004). */
data class CategoryReferences(val transactions: Long = 0, val plannedPayments: Long = 0, val budgets: Long = 0, val subcategories: Long = 0) {
    val none: Boolean get() = transactions == 0L && plannedPayments == 0L && budgets == 0L
}

/** One use of a category by a transaction (BR-CAT-005). */
data class CategoryUse(val categoryId: String, val date: java.time.LocalDate)

