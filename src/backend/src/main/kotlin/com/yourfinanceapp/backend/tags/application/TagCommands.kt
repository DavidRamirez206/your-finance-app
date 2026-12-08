package com.yourfinanceapp.backend.tags.application

import com.yourfinanceapp.backend.common.commands.CommandContext
import com.yourfinanceapp.backend.common.commands.CommandHandler
import com.yourfinanceapp.backend.common.commands.CommandRejected
import com.yourfinanceapp.backend.common.commands.orReject
import com.yourfinanceapp.backend.transactions.application.TransactionLedger
import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.tag.TagReferences
import com.yourfinanceapp.rules.tag.Tags
import java.util.UUID
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component

/** A tag as the user left it. */
data class TagPayload(val id: UUID, val name: String = "", val color: String? = null)

data class TagIdPayload(val id: UUID)

private fun otherKeys(db: JdbcClient, exceptId: UUID?): Set<String> =
    db.sql("select name_key from app.tag where id is distinct from ?").param(exceptId).query(String::class.java).list().toSet()

private fun version(db: JdbcClient, id: UUID): Map<String, Any?> =
    mapOf("version" to db.sql("select version from app.tag where id = ?").param(id).query(Long::class.java).single())

/** FR-TAG-001, BR-TAG-001: a tag with a name unique among the user's tags and a color. */
@Component
class CreateTagHandler(private val ledger: TransactionLedger) : CommandHandler {
    override val type = "CreateTag"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = ledger.payload(context, TagPayload::class.java)
        val db = context.db
        val tag = Tags.check(payload.name, payload.color, otherKeys(db, null)).orReject()
        db.sql("insert into app.tag (id, user_id, name, color) values (?, ?, ?, ?)").params(payload.id, context.userId, tag.name, tag.color).update()
        return version(db, payload.id)
    }
}

/** FR-TAG-003, BR-TAG-001: name and color; every record shows the tag as it is now. */
@Component
class UpdateTagHandler(private val ledger: TransactionLedger) : CommandHandler {
    override val type = "UpdateTag"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = ledger.payload(context, TagPayload::class.java)
        val db = context.db
        db.sql("select id from app.tag where id = ? for update").param(payload.id).query(UUID::class.java).list().firstOrNull()
            ?: throw CommandRejected("BR-XCT-008", "not_found")
        val tag = Tags.check(payload.name, payload.color, otherKeys(db, payload.id)).orReject()
        db.sql("update app.tag set name = ?, color = ? where id = ?").params(tag.name, tag.color, payload.id).update()
        return version(db, payload.id)
    }
}

/**
 * FR-TAG-004, BR-TAG-002 (DEC-096): refused while a transaction that is not deleted, a planned payment or
 * a budget references it; the rejection counts them and names the budgets. Deleted transactions lose the
 * tag, and their devices learn it through the change feed.
 */
@Component
class DeleteTagHandler(private val ledger: TransactionLedger) : CommandHandler {
    override val type = "DeleteTag"

    override fun handle(context: CommandContext): Map<String, Any?> {
        val id = ledger.payload(context, TagIdPayload::class.java).id
        val db = context.db
        db.sql("select id from app.tag where id = ? for update").param(id).query(UUID::class.java).list().firstOrNull()
            ?: throw CommandRejected("BR-XCT-008", "not_found")
        fun count(sql: String) = db.sql(sql).param(id).query(Long::class.java).single()
        val references = TagReferences(
            transactions = count("select count(*) from app.transaction_tag tt join app.transaction t on t.id = tt.transaction_id where tt.tag_id = ? and not t.deleted"),
            plannedPayments = count("select count(*) from app.planned_payment_tag where tag_id = ?"),
            budgetNames = db.sql("select b.name from app.budget_tag bt join app.budget b on b.id = bt.budget_id where bt.tag_id = ? order by b.name")
                .param(id).query(String::class.java).list(),
        )
        val checked = Tags.checkDelete(references)
        if (checked is RuleResult.Rejected) {
            val details = linkedMapOf<String, Any?>()
            if (references.transactions > 0) details["transactions"] = references.transactions
            if (references.plannedPayments > 0) details["plannedPayments"] = references.plannedPayments
            if (references.budgetNames.isNotEmpty()) details["budgets"] = references.budgetNames
            throw CommandRejected("BR-TAG-002", checked.violation.detail, details)
        }
        db.sql("update app.transaction set updated_at = now() where id in (select transaction_id from app.transaction_tag where tag_id = ?)").param(id).update()
        db.sql("delete from app.transaction_tag where tag_id = ?").param(id).update()
        db.sql("delete from app.tag where id = ?").param(id).update()
        return emptyMap()
    }
}
