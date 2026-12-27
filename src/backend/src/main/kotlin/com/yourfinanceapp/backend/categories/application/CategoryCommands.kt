package com.yourfinanceapp.backend.categories.application

import com.yourfinanceapp.backend.common.commands.CommandContext
import com.yourfinanceapp.backend.common.commands.CommandHandler
import com.yourfinanceapp.backend.common.commands.CommandRejected
import com.yourfinanceapp.backend.common.commands.orReject
import com.yourfinanceapp.backend.installments.application.InstallmentPlans
import com.yourfinanceapp.backend.transactions.application.TransactionLedger
import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.category.Categories
import com.yourfinanceapp.rules.category.CategoryReferences
import java.util.UUID
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component

/**
 * The category as the user left it; a default one is sent without a name. [type] and [bothTypes] are what it serves
 * for (BR-CAT-011); without a type it stays as it was.
 */
data class CategoryPayload(val id: UUID, val name: String? = null, val nature: String, val icon: String, val type: String? = null, val bothTypes: Boolean = false)

/** A new category, for income and expense when [bothTypes], or a subcategory when [parentId] is set, which serves for the same as its category. */
data class NewCategoryPayload(
    val id: UUID, val parentId: UUID? = null, val type: String? = null, val name: String, val nature: String = "none", val icon: String, val bothTypes: Boolean = false,
)

/** Reading what the category rules need. */
object CategoryReads {
    /**
     * BR-CAT-003: names of the siblings of an entry with [type], or for [both], under [parentId], except
     * [exceptId]: own names as written, default ones in English and in Spanish.
     */
    fun siblingKeys(db: JdbcClient, type: String, both: Boolean, parentId: UUID?, exceptId: UUID?): Set<String> {
        val own = mutableListOf<String>()
        val defaults = mutableListOf<String>()
        db.sql(
            """
            select c.name, dc.name_en, dc.name_es
            from app.category c left join app.default_category dc on dc.key = c.default_key
            where c.id is distinct from ? and (? or c.both_types or c.type = ?::app.category_type) and c.parent_id is not distinct from ?
            """,
        ).params(exceptId, both, type, parentId).query { rs, _ ->
            rs.getString(1)?.let(own::add)
            rs.getString(2)?.let(defaults::add)
            rs.getString(3)?.let(defaults::add)
        }.list()
        return Categories.siblingKeys(own, defaults)
    }

    /** BR-CAT-010: an icon of the app's catalog. */
    fun requireIcon(db: JdbcClient, icon: String) {
        val known = db.sql("select count(*) from app.icon_catalog where key = ?").param(icon).query(Long::class.java).single()
        if (known == 0L) throw CommandRejected("BR-CAT-010")
    }
}

/** FR-CAT-002, FR-CAT-003: a category, or a subcategory that takes the type and visibility of its category. */
@Component
class CreateCategoryHandler(private val ledger: TransactionLedger) : CommandHandler {
    override val type = "CreateCategory"

    private class Parent(val parentId: UUID?, val type: String, val visible: Boolean, val both: Boolean)

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = ledger.payload(context, NewCategoryPayload::class.java)
        val db = context.db
        val parent = payload.parentId?.let { id ->
            db.sql("select parent_id, type, visible, both_types from app.category where id = ?").param(id)
                .query { rs, _ -> Parent(rs.getObject(1, UUID::class.java), rs.getString(2), rs.getBoolean(3), rs.getBoolean(4)) }
                .list().firstOrNull() ?: throw CommandRejected("BR-XCT-008", "not_found")
        }
        val type = parent?.type ?: payload.type?.takeIf { it == "income" || it == "expense" } ?: throw CommandRejected("BR-CAT-008")
        val both = parent?.both ?: payload.bothTypes
        val created = Categories.checkCreate(
            payload.name, payload.nature, payload.icon,
            CategoryReads.siblingKeys(db, type, both, payload.parentId, null),
            parentIsTopLevel = parent == null || parent.parentId == null,
            parentHasSameType = payload.type == null || payload.type == type,
        ).orReject()
        CategoryReads.requireIcon(db, created.icon)
        db.sql(
            "insert into app.category (id, user_id, parent_id, type, both_types, name, nature, icon, visible) values (?, ?, ?, ?::app.category_type, ?, ?, ?, ?, ?)",
        ).params(payload.id, context.userId, payload.parentId, type, both, created.name, created.nature, created.icon, parent?.visible ?: true).update()
        return mapOf("version" to db.sql("select version from app.category where id = ?").param(payload.id).query(Long::class.java).single())
    }
}

/**
 * FR-CAT-004: name, nature and icon of a category the user created, and what it serves for (BR-CAT-011); only the
 * icon of a default one (BR-CAT-007). The change is the user's alone (BR-CAT-009).
 */
@Component
class UpdateCategoryHandler(private val ledger: TransactionLedger, private val plans: InstallmentPlans) : CommandHandler {
    override val type = "UpdateCategory"

    private class Current(val parentId: UUID?, val type: String, val isDefault: Boolean, val nature: String, val both: Boolean)

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = ledger.payload(context, CategoryPayload::class.java)
        val db = context.db
        val current = db.sql("select parent_id, type, default_key is not null, nature, both_types from app.category where id = ? for update")
            .param(payload.id)
            .query { rs, _ -> Current(rs.getObject(1, UUID::class.java), rs.getString(2), rs.getBoolean(3), rs.getString(4), rs.getBoolean(5)) }
            .list().firstOrNull() ?: throw CommandRejected("BR-XCT-008", "not_found")
        val type = payload.type ?: current.type
        val both = if (payload.type == null) current.both else payload.bothTypes
        val moves = type != current.type || both != current.both
        if (type != "income" && type != "expense") throw CommandRejected("BR-CAT-008", "income or expense")
        if (moves && current.parentId != null) throw CommandRejected("BR-CAT-008", "a subcategory has the type of its category")
        val siblings = CategoryReads.siblingKeys(db, type, both, current.parentId, payload.id)
        val change = Categories.checkEdit(current.isDefault, current.nature, payload.name, payload.nature, payload.icon, siblings).orReject()
        CategoryReads.requireIcon(db, change.icon)

        if (moves) Categories.checkServes(type, both, usedIn(db, payload.id)).orReject()

        // Its subcategories serve for the same: the database takes them along.
        db.sql("update app.category set name = ?, nature = ?, icon = ?, type = ?::app.category_type, both_types = ? where id = ?")
            .params(change.name, change.nature, change.icon, type, both, payload.id).update()
        // BR-PLN-014: automatic names made of this category follow it.
        plans.refreshNames(db)
        return mapOf("version" to db.sql("select version from app.category where id = ?").param(payload.id).query(Long::class.java).single())
    }
}

/**
 * BR-CAT-011: the types of the records that have the category [id] or one of its subcategories: deleted transactions
 * too (BR-CAT-004), and the expenses a member pays of a shared plan with it (BR-PLN-015).
 */
private fun usedIn(db: JdbcClient, id: UUID): Set<String> = db.sql(
    """
    with family as (select c.id from app.category c where c.id = :id or c.parent_id = :id)
    select case when t.origin in ('refund', 'cashback') then 'expense' else t.type end from app.transaction t where t.category_id in (select id from family)
    union select p.type from app.planned_payment p where p.category_id in (select id from family)
    union select 'expense' from app.budget_category b where b.category_id in (select id from family)
    union select 'expense' from app.plan_member m where m.category_id in (select id from family)
    """,
).param("id", id).query(String::class.java).list().toSet()

data class CategoryVisibilityPayload(val id: UUID, val visible: Boolean)

data class CategoryIdPayload(val id: UUID)

/**
 * FR-CAT-005, BR-CAT-006: hiding a category hides its subcategories; a subcategory is shown only while
 * its category is. Records, history and statistics keep hidden categories.
 */
@Component
class SetCategoryVisibilityHandler(private val ledger: TransactionLedger) : CommandHandler {
    override val type = "SetCategoryVisibility"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = ledger.payload(context, CategoryVisibilityPayload::class.java)
        val db = context.db
        val parentVisible = db.sql(
            "select p.visible from app.category c left join app.category p on p.id = c.parent_id where c.id = ? for update of c",
        ).param(payload.id).query { rs, _ -> rs.getObject(1) as Boolean? }.list().also { if (it.isEmpty()) throw CommandRejected("BR-XCT-008", "not_found") }.first()
        val visible = Categories.checkVisibility(payload.visible, parentVisible).orReject()
        db.sql("update app.category set visible = ? where id = ?").params(visible, payload.id).update()
        if (!visible) db.sql("update app.category set visible = false where parent_id = ? and visible").param(payload.id).update()
        return mapOf("version" to db.sql("select version from app.category where id = ?").param(payload.id).query(Long::class.java).single())
    }
}

/**
 * FR-CAT-006, BR-CAT-004: refused while a transaction (deleted ones too), planned payment or budget
 * references it, or while it has subcategories; the rejection names what references it and the app
 * suggests hiding it.
 */
@Component
class DeleteCategoryHandler(private val ledger: TransactionLedger) : CommandHandler {
    override val type = "DeleteCategory"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val id = ledger.payload(context, CategoryIdPayload::class.java).id
        val db = context.db
        val isDefault = db.sql("select default_key is not null from app.category where id = ? for update").param(id).query(Boolean::class.java).list().firstOrNull()
            ?: throw CommandRejected("BR-XCT-008", "not_found")
        fun count(sql: String) = db.sql(sql).param(id).query(Long::class.java).single()
        val references = CategoryReferences(
            transactions = count("select count(*) from app.transaction where category_id = ?") + count("select count(*) from app.debt where shared_category_id = ?"),
            plannedPayments = count("select count(*) from app.planned_payment where category_id = ?"),
            budgets = count("select count(*) from app.budget_category where category_id = ?"),
            subcategories = count("select count(*) from app.category where parent_id = ?"),
        )
        val checked = Categories.checkDelete(references, isDefault)
        if (checked is RuleResult.Rejected) {
            val details = linkedMapOf<String, Any?>()
            if (references.subcategories > 0) details["subcategories"] = references.subcategories
            if (references.transactions > 0) details["transactions"] = references.transactions
            if (references.plannedPayments > 0) details["plannedPayments"] = references.plannedPayments
            if (references.budgets > 0) details["budgets"] = references.budgets
            throw CommandRejected(checked.violation.ruleId, checked.violation.detail, details)
        }
        db.sql("delete from app.category where id = ?").param(id).update()
        return emptyMap()
    }
}
