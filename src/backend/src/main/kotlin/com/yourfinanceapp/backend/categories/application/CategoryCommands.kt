package com.yourfinanceapp.backend.categories.application

import com.yourfinanceapp.backend.common.commands.CommandContext
import com.yourfinanceapp.backend.common.commands.CommandHandler
import com.yourfinanceapp.backend.common.commands.CommandRejected
import com.yourfinanceapp.backend.common.commands.orReject
import com.yourfinanceapp.backend.installments.application.InstallmentPlans
import com.yourfinanceapp.backend.transactions.application.TransactionLedger
import com.yourfinanceapp.rules.category.Categories
import java.util.UUID
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component

/** The category as the user left it; a default one is sent without a name. */
data class CategoryPayload(val id: UUID, val name: String? = null, val nature: String, val icon: String)

/** A new category, or a subcategory when [parentId] is set; its type is that of the parent. */
data class NewCategoryPayload(val id: UUID, val parentId: UUID? = null, val type: String? = null, val name: String, val nature: String = "none", val icon: String)

/** Reading what the category rules need. */
object CategoryReads {
    /**
     * BR-CAT-003: names of the siblings of an entry with [type] under [parentId], except [exceptId]: own
     * names as written, default ones in English and in Spanish.
     */
    fun siblingKeys(db: JdbcClient, type: String, parentId: UUID?, exceptId: UUID?): Set<String> {
        val own = mutableListOf<String>()
        val defaults = mutableListOf<String>()
        db.sql(
            """
            select c.name, dc.name_en, dc.name_es
            from app.category c left join app.default_category dc on dc.key = c.default_key
            where c.id is distinct from ? and c.type = ?::app.category_type and c.parent_id is not distinct from ?
            """,
        ).params(exceptId, type, parentId).query { rs, _ ->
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

    private class Parent(val parentId: UUID?, val type: String, val visible: Boolean)

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = ledger.payload(context, NewCategoryPayload::class.java)
        val db = context.db
        val parent = payload.parentId?.let { id ->
            db.sql("select parent_id, type, visible from app.category where id = ?").param(id)
                .query { rs, _ -> Parent(rs.getObject(1, UUID::class.java), rs.getString(2), rs.getBoolean(3)) }
                .list().firstOrNull() ?: throw CommandRejected("BR-XCT-008", "not_found")
        }
        val type = parent?.type ?: payload.type?.takeIf { it == "income" || it == "expense" } ?: throw CommandRejected("BR-CAT-008")
        val created = Categories.checkCreate(
            payload.name, payload.nature, payload.icon,
            CategoryReads.siblingKeys(db, type, payload.parentId, null),
            parentIsTopLevel = parent == null || parent.parentId == null,
            parentHasSameType = payload.type == null || payload.type == type,
        ).orReject()
        CategoryReads.requireIcon(db, created.icon)
        db.sql(
            "insert into app.category (id, user_id, parent_id, type, name, nature, icon, visible) values (?, ?, ?, ?::app.category_type, ?, ?, ?, ?)",
        ).params(payload.id, context.userId, payload.parentId, type, created.name, created.nature, created.icon, parent?.visible ?: true).update()
        return mapOf("version" to db.sql("select version from app.category where id = ?").param(payload.id).query(Long::class.java).single())
    }
}

/**
 * FR-CAT-004: name, nature and icon of a category the user created; only the icon of a default one
 * (BR-CAT-007). The change is the user's alone (BR-CAT-009).
 */
@Component
class UpdateCategoryHandler(private val ledger: TransactionLedger, private val plans: InstallmentPlans) : CommandHandler {
    override val type = "UpdateCategory"

    private class Current(val parentId: UUID?, val type: String, val isDefault: Boolean, val nature: String)

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = ledger.payload(context, CategoryPayload::class.java)
        val db = context.db
        val current = db.sql("select parent_id, type, default_key is not null, nature from app.category where id = ? for update")
            .param(payload.id)
            .query { rs, _ -> Current(rs.getObject(1, UUID::class.java), rs.getString(2), rs.getBoolean(3), rs.getString(4)) }
            .list().firstOrNull() ?: throw CommandRejected("BR-XCT-008", "not_found")
        val siblings = CategoryReads.siblingKeys(db, current.type, current.parentId, payload.id)
        val change = Categories.checkEdit(current.isDefault, current.nature, payload.name, payload.nature, payload.icon, siblings).orReject()
        CategoryReads.requireIcon(db, change.icon)

        db.sql("update app.category set name = ?, nature = ?, icon = ? where id = ?").params(change.name, change.nature, change.icon, payload.id).update()
        // BR-PLN-014: automatic names made of this category follow it.
        plans.refreshNames(db)
        return mapOf("version" to db.sql("select version from app.category where id = ?").param(payload.id).query(Long::class.java).single())
    }
}
