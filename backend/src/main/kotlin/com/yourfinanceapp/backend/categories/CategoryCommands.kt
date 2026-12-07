package com.yourfinanceapp.backend.categories

import com.yourfinanceapp.backend.commands.CommandContext
import com.yourfinanceapp.backend.commands.CommandHandler
import com.yourfinanceapp.backend.commands.CommandRejected
import com.yourfinanceapp.backend.commands.orReject
import com.yourfinanceapp.backend.installments.InstallmentPlans
import com.yourfinanceapp.backend.transactions.application.TransactionLedger
import com.yourfinanceapp.rules.category.Categories
import com.yourfinanceapp.rules.text.TextKey
import org.springframework.stereotype.Component
import java.util.UUID

/** The category as the user left it; a default one is sent without a name. */
data class CategoryPayload(val id: UUID, val name: String? = null, val nature: String, val icon: String)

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
        // Siblings by the name the user sees: their own, or the catalog's in the user's language.
        val siblings = db.sql(
            """
            select coalesce(c.name, case (select language from app.app_user where id = app.current_user_id()) when 'es' then dc.name_es else dc.name_en end)
            from app.category c left join app.default_category dc on dc.key = c.default_key
            where c.id <> ? and c.type = ? and c.parent_id is not distinct from ?
            """,
        ).params(payload.id, current.type, current.parentId).query(String::class.java).list().map { TextKey.of(it) }.toSet()
        val change = Categories.checkEdit(current.isDefault, current.nature, payload.name, payload.nature, payload.icon, siblings).orReject()
        // BR-CAT-010: an icon of the app's catalog.
        val known = db.sql("select count(*) from app.icon_catalog where key = ?").param(change.icon).query(Long::class.java).single()
        if (known == 0L) throw CommandRejected("BR-CAT-010")

        db.sql("update app.category set name = ?, nature = ?, icon = ? where id = ?").params(change.name, change.nature, change.icon, payload.id).update()
        // BR-PLN-014: automatic names made of this category follow it.
        plans.refreshNames(db)
        return mapOf("version" to db.sql("select version from app.category where id = ?").param(payload.id).query(Long::class.java).single())
    }
}
