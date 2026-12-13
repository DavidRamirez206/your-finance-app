package com.yourfinanceapp.backend.common.changes

import com.yourfinanceapp.rules.sharing.Memberships
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ObjectNode
import com.yourfinanceapp.backend.common.db.UserTransaction
import com.yourfinanceapp.backend.common.security.CurrentUser
import jakarta.servlet.http.HttpServletRequest
import java.util.UUID
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/** A row created or changed after the cursor, with the columns of its table. */
data class Change(val table: String, val version: Long, val row: JsonNode)

/** A row deleted after the cursor. */
data class Tombstone(val table: String, val id: UUID, val version: Long)

/** One page of the change feed; ask again with [cursor] while [more] is true. */
data class ChangePage(val changes: List<Change>, val tombstones: List<Tombstone>, val cursor: Long, val more: Boolean)

/**
 * Change feed (ADR-0002): everything visible to the user that changed after a cursor, in the order it
 * changed. Row level security decides what is visible, so the feed needs no rules of its own.
 */
@RestController
class ChangeFeedController(private val userTransaction: UserTransaction, private val mapper: ObjectMapper) {
    /** Tables that carry a `version`, read once from the database catalog. */
    private val tables: List<String> by lazy {
        userTransaction.run(UUID.randomUUID()) { db ->
            db.sql(
                """
                select c.table_name from information_schema.columns c
                join information_schema.tables t on t.table_schema = c.table_schema and t.table_name = c.table_name
                where c.table_schema = 'app' and c.column_name = 'version' and t.table_type = 'BASE TABLE' and c.table_name <> 'tombstone'
                order by 1
                """,
            ).query(String::class.java).list()
        }
    }

    @GetMapping("/v1/changes")
    fun changes(
        @RequestParam(defaultValue = "0") since: Long,
        @RequestParam(defaultValue = "500") limit: Int,
        request: HttpServletRequest,
    ): ChangePage {
        val size = limit.coerceIn(1, MAX_PAGE)
        // Read before the user's transaction starts: a transaction inside another would replace its user.
        val synced = tables
        val userId = CurrentUser.of(request)
        return userTransaction.runAfterSharedWriters(userId) { db -> page(db, userId, synced, since, size) }
    }

    private sealed interface Item {
        val version: Long
    }

    private class RowItem(val change: Change) : Item {
        override val version get() = change.version
    }

    private class GoneItem(val tombstone: Tombstone) : Item {
        override val version get() = tombstone.version
    }

    private fun page(db: JdbcClient, userId: UUID, tables: List<String>, since: Long, size: Int): ChangePage {
        // Up to size + 1 candidates from every table; the page is the first `size` by version.
        val items = mutableListOf<Item>()
        for (table in tables) {
            db.sql("select to_jsonb(t)::text from app.\"$table\" t where t.version > ? order by t.version limit ?")
                .params(since, size + 1)
                .query(String::class.java).list()
                .forEach { json ->
                    val row = mapper.readTree(json) as ObjectNode
                    items += RowItem(Change(table, row.path("version").asLong(), row))
                }
        }
        db.sql("select table_name, row_id, version from app.tombstone where version > ? order by version limit ?")
            .params(since, size + 1)
            .query { rs, _ -> Tombstone(rs.getString(1), rs.getObject(2, UUID::class.java), rs.getLong(3)) }.list()
            .forEach { items += GoneItem(it) }

        items.sortBy { it.version }
        val taken = items.take(size)
        val changes = taken.filterIsInstance<RowItem>().map { it.change }
        // A transaction travels with the set of its tags, which has no version of its own.
        // So does a planned payment.
        val tagQueries = mapOf(
            "transaction" to "select tag_id::text from app.transaction_tag where transaction_id = ?::uuid order by 1",
            "planned_payment" to "select tag_id::text from app.planned_payment_tag where planned_payment_id = ?::uuid order by 1",
        )
        changes.filter { it.table in tagQueries }.forEach { change ->
            val tags = db.sql(tagQueries.getValue(change.table)).param(change.row.path("id").asText()).query(String::class.java).list()
            (change.row as ObjectNode).putArray("tag_ids").apply { tags.forEach(::add) }
        }
        // DEC-190: a transaction travels with its operating costs, as [{"concept", "amount_minor"}] in their order.
        changes.filter { it.table == "transaction" }.forEach { change ->
            val costs = db.sql("select concept, amount_minor from app.transaction_operating_cost where transaction_id = ?::uuid order by position")
                .param(change.row.path("id").asText()).query { rs, _ -> rs.getString(1) to rs.getLong(2) }.list()
            (change.row as ObjectNode).putArray("operating_costs").apply { costs.forEach { (c, a) -> addObject().put("concept", c).put("amount_minor", a) } }
        }
        // A budget travels with its scope and a goal with its linked accounts (BR-BUD-003, BR-GOL-002).
        for ((table, field, query) in SETS) {
            changes.filter { it.table == table }.forEach { change ->
                val ids = db.sql(query).param(change.row.path("id").asText()).query(String::class.java).list()
                (change.row as ObjectNode).putArray(field).apply { ids.forEach(::add) }
            }
        }
        // BR-HOM-006: the profile carries the home layout and the period of each card (DEC-153).
        changes.filter { it.table == "app_user" && it.row.path("id").asText() == userId.toString() }.forEach { change ->
            val row = change.row as ObjectNode
            val cards = db.sql("select kind from app.home_card where user_id = ? order by position").param(userId).query(String::class.java).list()
            row.putArray("home_cards").apply { cards.forEach(::add) }
            val accounts = db.sql("select account_id::text from app.home_account where user_id = ? order by position").param(userId).query(String::class.java).list()
            row.putArray("home_accounts").apply { accounts.forEach(::add) }
            val periods = row.putObject("card_periods")
            db.sql("select kind, period from app.card_setting where user_id = ? order by kind").param(userId)
                .query { rs, _ -> rs.getString(1) to rs.getString(2) }.list().forEach { (kind, period) -> periods.put(kind, period) }
        }
        // ADR-0027, BR-ACC-021: another member's transaction in a joint account comes with its category, read
        // only, and without the author's counterparty, warranty, group or tags; the account of another owner
        // comes without the owner's alerts and statistics choice (each member's alerts are their own).
        changes.filter { it.table == "transaction" && it.row.path("user_id").asText() != userId.toString() }.forEach { change ->
            val row = change.row as ObjectNode
            listOf("counterparty_id", "warranty_months", "warranty_product").forEach(row::putNull)
            // BR-GRP-002: an expense attached to a group of the reader keeps its group; one seen only because
            // it is attached shows amount, category and author, never its note.
            val group = row.path("group_id").takeIf { it.isTextual }?.asText()
            val inGroup = group != null && db.sql("select app.is_group_member(?::uuid)").param(group).query(Boolean::class.java).single()
            if (!inGroup) row.putNull("group_id")
            val accounts = listOf("account_id", "source_account_id", "destination_account_id").mapNotNull { column -> row.path(column).takeIf { it.isTextual }?.asText() }
            val throughAccount = accounts.any { db.sql("select app.sees_account(?, ?::uuid)").params(userId, it).query(Boolean::class.java).single() }
            if (!throughAccount) row.putNull("note")
            // Why the reader sees it: `joint`, in an account they use, kept with their own ledger; `group`, shown by a group only.
            val joint = accounts.any { db.sql("select app.account_usable(?, ?::uuid)").params(userId, it).query(Boolean::class.java).single() }
            row.put("access", if (joint) "joint" else "group")
            // BR-GOL-005: the author's name stays with the transaction when they leave the account.
            if (joint) row.put("author_name", db.sql("select app.joint_author_name(?::uuid)").param(row.path("id").asText()).query(String::class.java).list().firstOrNull())
            row.putArray("tag_ids")
            val category = row.path("category_id").takeIf { it.isTextual }?.asText()?.let { id ->
                db.sql("select to_jsonb(c)::text from app.shared_category c where c.id = ?::uuid").param(id).query(String::class.java).list().firstOrNull()
            }
            row.set<JsonNode>("category", category?.let(mapper::readTree) ?: mapper.nullNode())
        }
        changes.filter { it.table == "account" && it.row.path("user_id").asText() != userId.toString() }.forEach { change ->
            val row = change.row as ObjectNode
            listOf("min_alert_threshold_minor", "max_alert_threshold_minor").forEach(row::putNull)
            listOf("min_alert_enabled", "max_alert_enabled", "excluded_from_statistics").forEach { row.put(it, false) }
            val joint = db.sql("select app.account_usable(?, ?::uuid)").params(userId, row.path("id").asText()).query(Boolean::class.java).single()
            row.put("access", if (joint) "joint" else "group")
        }
        // FR-PLN-009: the shared fixed expense of another owner comes read only, without the owner's category,
        // payee or tags; the reader pays it with a category of their own (DEC-145).
        changes.filter { it.table == "planned_payment" && it.row.path("user_id").asText() != userId.toString() }.forEach { change ->
            val row = change.row as ObjectNode
            listOf("category_id", "counterparty_id").forEach(row::putNull)
            row.putArray("tag_ids")
            row.put("access", "joint")
        }
        // BR-GOL-005: the shared goal of a joint account the reader is in, read only for them.
        changes.filter { it.table == "goal" && it.row.path("user_id").asText() != userId.toString() }.forEach { (it.row as ObjectNode).put("access", "joint") }
        // FR-CPT-005, BR-CPT-003: a counterparty shows the username it links, never the other user's id.
        changes.filter { it.table == "counterparty" }.forEach { change ->
            val row = change.row as ObjectNode
            row.remove("linked_user_id")
            val username = db.sql("select app.linked_username(?::uuid)").param(row.path("id").asText()).query(String::class.java).list().firstOrNull()
            row.put("linked_username", username)
        }
        // BR-SOC-002, BR-SOC-003: friendships, requests and blocks name the other user with public fields
        // only, and the sender of a declined request sees it just as no longer pending.
        changes.filter { it.table in SOCIAL }.forEach { change ->
            val row = change.row as ObjectNode
            fun id(field: String) = UUID.fromString(row.path(field).asText())
            val other = when (change.table) {
                "friendship" -> listOf(id("user_low"), id("user_high")).first { it != userId }.also { row.put("friend_id", it.toString()) }
                "friend_request" -> if (id("sender_id") == userId) id("receiver_id") else id("sender_id")
                else -> id("blocked_id")
            }
            if (change.table == "friend_request" && id("sender_id") == userId && row.path("state").asText() == "declined") {
                row.put("state", "closed")
                row.putNull("answered_at")
            }
            val user = db.sql("select to_jsonb(u)::text from app.related_user(?) u").param(other).query(String::class.java).list().firstOrNull()
            row.set<JsonNode>("other", user?.let(mapper::readTree) ?: mapper.nullNode())
        }
        // DEC-155: a deleted message keeps its text hidden on the server; the people of a chat come with
        // their public fields, so a group shows who writes even when they are not friends of the reader.
        changes.filter { it.table == "chat_message" && it.row.path("deleted").asBoolean() }.forEach { (it.row as ObjectNode).putNull("body") }
        changes.filter { it.table == "conversation_member" }.forEach { change ->
            val row = change.row as ObjectNode
            val user = db.sql("select to_jsonb(u)::text from app.related_user(?) u").param(UUID.fromString(row.path("user_id").asText())).query(String::class.java).list().firstOrNull()
            row.set<JsonNode>("member", user?.let(mapper::readTree) ?: mapper.nullNode())
        }
        // ADR-0030: a membership names its member and an invitation the other person, with public fields
        // only; an invitation also carries the thing's name, which the invitee cannot read yet (FR-SHR-002).
        changes.filter { it.table in SHARING }.forEach { change ->
            val row = change.row as ObjectNode
            fun id(field: String) = UUID.fromString(row.path(field).asText())
            val person = if (change.table == "membership") {
                id("user_id")
            } else {
                if (id("invitee_id") == userId) id("inviter_id") else id("invitee_id")
            }
            val user = db.sql("select to_jsonb(u)::text from app.related_user(?) u").param(person).query(String::class.java).list().firstOrNull()
            row.set<JsonNode>(if (change.table == "membership") "member" else "other", user?.let(mapper::readTree) ?: mapper.nullNode())
            if (change.table == "invitation") {
                // BR-SHR-008: only the invitee sees a decline; everyone else sees the invitation closed.
                val visible = Memberships.visibleState(row.path("state").asText(), viewerIsInvitee = id("invitee_id") == userId)
                if (visible != row.path("state").asText()) {
                    row.put("state", visible)
                    row.putNull("answered_at")
                }
                val name = db.sql("select app.thing_name(?, ?)").params(row.path("kind").asText(), id("thing_id")).query(String::class.java).list().firstOrNull()
                row.put("thing_name", name)
            }
        }
        return ChangePage(
            changes = changes,
            tombstones = taken.filterIsInstance<GoneItem>().map { it.tombstone },
            cursor = taken.lastOrNull()?.version ?: since,
            more = items.size > size,
        )
    }

    private companion object {
        val SETS = listOf(
            Triple("budget", "category_ids", "select category_id::text from app.budget_category where budget_id = ?::uuid order by 1"),
            Triple("budget", "account_ids", "select account_id::text from app.budget_account where budget_id = ?::uuid order by 1"),
            Triple("budget", "tag_ids", "select tag_id::text from app.budget_tag where budget_id = ?::uuid order by 1"),
            Triple("goal", "account_ids", "select account_id::text from app.goal_account where goal_id = ?::uuid order by 1"),
        )

        const val MAX_PAGE = 1_000
        val SOCIAL = setOf("friendship", "friend_request", "user_block")
        val SHARING = setOf("membership", "invitation")
    }
}
