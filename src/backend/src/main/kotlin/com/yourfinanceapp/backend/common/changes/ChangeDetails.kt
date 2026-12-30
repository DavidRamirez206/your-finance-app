package com.yourfinanceapp.backend.common.changes

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ObjectNode
import com.yourfinanceapp.rules.sharing.Memberships
import java.util.UUID
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component

/**
 * Completes the rows of a page of the change feed with what travels with them and is not in their table, and
 * hides from the reader what belongs to someone else. Every lookup is one query for all the rows that need it,
 * so the time of a page does not grow with a round trip per row.
 */
@Component
class ChangeDetails(private val mapper: ObjectMapper) {
    /** [rows] by table, as they came from the database; they are completed in place. */
    fun complete(db: JdbcClient, userId: UUID, rows: Map<String, List<ObjectNode>>) {
        fun of(table: String) = rows[table].orEmpty()
        val lookup = Lookup(db)
        sets(lookup, rows)
        operatingCosts(lookup, of("transaction"))
        of("app_user").filter { it.id == userId.toString() }.forEach { profile(db, userId, it) }
        transactionsOfOthers(lookup, userId, of("transaction").filter { it.isOfAnother(userId) })
        accountsOfOthers(lookup, userId, of("account").filter { it.isOfAnother(userId) })
        planTerms(lookup, of("planned_payment"))
        // FR-PLN-009: the shared fixed expense of another owner comes read only, without the owner's category,
        // payee or tags; the reader pays it with a category of their own (DEC-145).
        of("planned_payment").filter { it.isOfAnother(userId) }.forEach { row ->
            listOf("category_id", "counterparty_id").forEach(row::putNull)
            row.putArray("tag_ids")
            row.put("access", "joint")
        }
        // BR-GOL-005: the shared goal of a joint account the reader is in, read only for them.
        of("goal").filter { it.isOfAnother(userId) }.forEach { it.put("access", "joint") }
        // BR-GOL-008: the others read only the percentage, never what a person's goal had when they joined.
        of("challenge_entry").forEach { it.remove("start_share") }
        counterparties(lookup, of("counterparty"))
        people(lookup, userId, rows)
    }

    /** Queries that take many ids at once; `ids` is the array of them. */
    private class Lookup(private val db: JdbcClient) {
        /** One text per id; an id without an answer is absent. */
        fun one(sql: String, ids: Collection<String>, vararg params: Pair<String, Any>): Map<String, String?> =
            pairs(sql, ids, *params).toMap()

        /** Every text of each id, in the order of the query. */
        fun many(sql: String, ids: Collection<String>): Map<String, List<String>> =
            pairs(sql, ids).groupBy({ it.first }, { it.second!! })

        private fun pairs(sql: String, ids: Collection<String>, vararg params: Pair<String, Any>): List<Pair<String, String?>> {
            if (ids.isEmpty()) return emptyList()
            val statement = db.sql(sql).param("ids", ids.toSet().joinToString(",", "{", "}"))
            params.forEach { (name, value) -> statement.param(name, value) }
            return statement.query { rs, _ -> rs.getString(1) to rs.getString(2) }.list()
        }
    }

    /** A transaction and a planned payment travel with their tags, a budget with its scope, a goal with its accounts (BR-BUD-003, BR-GOL-002). */
    private fun sets(lookup: Lookup, rows: Map<String, List<ObjectNode>>) {
        for (set in SETS) {
            val owners = rows[set.table].orEmpty()
            val found = lookup.many(set.sql, owners.map { it.id })
            owners.forEach { row -> row.putArray(set.field).apply { found[row.id].orEmpty().forEach(::add) } }
        }
    }

    /**
     * BR-ACC-029: the installments of a plan are calculated again on the device, with the rate and the way of charging they were
     * made with. BR-ACC-038: what a credit card asks for depends on when something it owed was put in them, and how much.
     */
    private fun planTerms(lookup: Lookup, payments: List<ObjectNode>) {
        val planned = payments.filter { it.textOrNull("installment_plan_id") != null }
        val terms = lookup.one(
            "select id::text, concat_ws(' ', monthly_rate, method, first_interest_free::text, start_date, principal_minor) from app.installment_plan where id = any(:ids::uuid[])",
            planned.mapNotNull { it.textOrNull("installment_plan_id") },
        )
        planned.forEach { row ->
            val (rate, method, firstFree, start, principal) = terms[row.textOrNull("installment_plan_id")]?.split(' ') ?: return@forEach
            row.put("plan_rate", rate).put("plan_method", method).put("plan_first_interest_free", firstFree.toBoolean()).put("plan_start_on", start).put("plan_principal_minor", principal.toLong())
        }
    }

    /** DEC-190: a transaction travels with its operating costs, as [{"concept", "amount_minor"}] in their order. */
    private fun operatingCosts(lookup: Lookup, transactions: List<ObjectNode>) {
        val costs = lookup.one(
            """
            select transaction_id::text, jsonb_agg(jsonb_build_object('concept', concept, 'amount_minor', amount_minor) order by position)::text
            from app.transaction_operating_cost where transaction_id = any(:ids::uuid[]) group by transaction_id
            """,
            transactions.map { it.id },
        )
        transactions.forEach { row -> row.set<JsonNode>("operating_costs", costs[row.id]?.let(mapper::readTree) ?: mapper.createArrayNode()) }
    }

    /** BR-HOM-006: the profile carries the home layout and the period of each card (DEC-153). */
    private fun profile(db: JdbcClient, userId: UUID, row: ObjectNode) {
        fun texts(sql: String) = db.sql(sql).param(userId).query(String::class.java).list()
        row.putArray("home_cards").apply { texts("select kind from app.home_card where user_id = ? order by position").forEach(::add) }
        row.putArray("home_accounts").apply { texts("select account_id::text from app.home_account where user_id = ? order by position").forEach(::add) }
        val periods = row.putObject("card_periods")
        db.sql("select kind, period from app.card_setting where user_id = ? order by kind").param(userId)
            .query { rs, _ -> rs.getString(1) to rs.getString(2) }.list().forEach { (kind, period) -> periods.put(kind, period) }
    }

    /**
     * ADR-0027, BR-ACC-021: another member's transaction in a joint account comes with its category, read only,
     * and without the author's counterparty, warranty, group or tags. BR-GRP-002: an expense attached to a group
     * of the reader keeps its group; one seen only because it is attached shows amount, category and author,
     * never its note.
     */
    private fun transactionsOfOthers(lookup: Lookup, userId: UUID, transactions: List<ObjectNode>) {
        fun accountsOf(row: ObjectNode) = listOf("account_id", "source_account_id", "destination_account_id").mapNotNull(row::textOrNull)
        val accounts = transactions.flatMap(::accountsOf)
        val seen = lookup.one("select i::text, app.sees_account(:user, i)::text from unnest(:ids::uuid[]) i", accounts, "user" to userId)
        val usable = usableAccounts(lookup, userId, accounts)
        val groups = lookup.one("select i::text, app.is_group_member(i)::text from unnest(:ids::uuid[]) i", transactions.mapNotNull { it.textOrNull("group_id") })
        // Why the reader sees it: `joint`, in an account they use, kept with their own ledger; `group`, shown by a group only.
        val (joint, grouped) = transactions.partition { row -> accountsOf(row).any(usable::contains) }
        // BR-GOL-005: the author's name stays with the transaction when they leave the account.
        val authors = lookup.one("select i::text, app.joint_author_name(i) from unnest(:ids::uuid[]) i", joint.map { it.id })
        val categories = lookup.one("select c.id::text, to_jsonb(c)::text from app.shared_category c where c.id = any(:ids::uuid[])", transactions.mapNotNull { it.textOrNull("category_id") })
        for (row in transactions) {
            // The rate kept with it is to the author's local currency, not the reader's (BR-CUR-002).
            listOf("counterparty_id", "warranty_months", "warranty_product", "local_rate", "prepaid_plan").forEach(row::putNull)
            if (row.textOrNull("group_id")?.let(groups::get) != TRUE) row.putNull("group_id")
            if (accountsOf(row).none { seen[it] == TRUE }) row.putNull("note")
            row.putArray("tag_ids")
            row.set<JsonNode>("category", row.textOrNull("category_id")?.let(categories::get)?.let(mapper::readTree) ?: mapper.nullNode())
        }
        joint.forEach { row -> row.put("access", "joint").put("author_name", authors[row.id]) }
        grouped.forEach { row -> row.put("access", "group") }
    }

    /** The account of another owner comes without the owner's alerts, statistics choice nor statement (BR-ACC-047): each member's alerts are their own. */
    private fun accountsOfOthers(lookup: Lookup, userId: UUID, accounts: List<ObjectNode>) {
        val usable = usableAccounts(lookup, userId, accounts.map { it.id })
        for (row in accounts) {
            listOf("min_alert_threshold_minor", "max_alert_threshold_minor", "statement_on", "statement_more_minor", "statement_late_minor", "statement_only", "cycle_since").forEach(row::putNull)
            listOf("min_alert_enabled", "max_alert_enabled", "excluded_from_statistics").forEach { row.put(it, false) }
            row.put("access", if (row.id in usable) "joint" else "group")
        }
    }

    private fun usableAccounts(lookup: Lookup, userId: UUID, accounts: Collection<String>): Set<String> =
        lookup.one("select i::text, app.account_usable(:user, i)::text from unnest(:ids::uuid[]) i", accounts, "user" to userId).filterValues { it == TRUE }.keys

    /** FR-CPT-005, BR-CPT-003: a counterparty shows the username it links, never the other user's id. */
    private fun counterparties(lookup: Lookup, counterparties: List<ObjectNode>) {
        val usernames = lookup.one("select i::text, app.linked_username(i) from unnest(:ids::uuid[]) i", counterparties.map { it.id })
        counterparties.forEach { row ->
            row.remove("linked_user_id")
            row.put("linked_username", usernames[row.id])
        }
    }

    /**
     * BR-SOC-002, ADR-0030: friendships, requests, blocks, memberships and invitations name the other person with
     * public fields only. An invitation also carries the thing's name, which the invitee cannot read yet
     * (FR-SHR-002). Who asked or invited sees a decline just as no longer pending (BR-SOC-003, BR-SHR-008).
     */
    private fun people(lookup: Lookup, userId: UUID, rows: Map<String, List<ObjectNode>>) {
        val me = userId.toString()
        class Named(val row: ObjectNode, val field: String, val person: String)
        val named = rows.flatMap { (table, list) ->
            list.mapNotNull { row ->
                fun other(one: String, two: String) = listOf(row.text(one), row.text(two)).let { (a, b) -> if (a == me) b else a }
                when (table) {
                    "friendship" -> Named(row, "other", other("user_low", "user_high").also { row.put("friend_id", it) })
                    "friend_request" -> Named(row, "other", other("sender_id", "receiver_id"))
                    "user_block" -> Named(row, "other", row.text("blocked_id"))
                    "membership" -> Named(row, "member", row.text("user_id"))
                    "invitation" -> Named(row, "other", other("invitee_id", "inviter_id"))
                    else -> null
                }
            }
        }
        val users = lookup.one("select i::text, to_jsonb(u)::text from unnest(:ids::uuid[]) i cross join lateral app.related_user(i) u", named.map { it.person })
        named.forEach { it.row.set<JsonNode>(it.field, users[it.person]?.let(mapper::readTree) ?: mapper.nullNode()) }

        rows["friend_request"].orEmpty().filter { it.text("sender_id") == me && it.text("state") == "declined" }.forEach { close(it, "closed") }
        val invitations = rows["invitation"].orEmpty()
        val names = lookup.one("select i.id::text, app.thing_name(i.kind, i.thing_id) from app.invitation i where i.id = any(:ids::uuid[])", invitations.map { it.id })
        for (row in invitations) {
            val visible = Memberships.visibleState(row.text("state"), viewerIsInvitee = row.text("invitee_id") == me)
            if (visible != row.text("state")) close(row, visible)
            row.put("thing_name", names[row.id])
        }
    }

    private fun close(row: ObjectNode, state: String) {
        row.put("state", state)
        row.putNull("answered_at")
    }

    /** Ids that travel inside a row: [sql] answers the owner's id and one id of its set, in order. */
    private class IdSet(val table: String, val field: String, links: String, owner: String, item: String) {
        val sql = "select $owner::text, $item::text from app.$links where $owner = any(:ids::uuid[]) order by 1, 2"
    }

    private companion object {
        const val TRUE = "true"
        val SETS = listOf(
            IdSet("transaction", "tag_ids", "transaction_tag", "transaction_id", "tag_id"),
            IdSet("planned_payment", "tag_ids", "planned_payment_tag", "planned_payment_id", "tag_id"),
            IdSet("budget", "category_ids", "budget_category", "budget_id", "category_id"),
            IdSet("budget", "account_ids", "budget_account", "budget_id", "account_id"),
            IdSet("budget", "tag_ids", "budget_tag", "budget_id", "tag_id"),
            IdSet("goal", "account_ids", "goal_account", "goal_id", "account_id"),
            IdSet("goal", "pocket_ids", "goal_pocket", "goal_id", "pocket_id"),
        )
    }
}

private val ObjectNode.id: String get() = text("id")

private fun ObjectNode.text(field: String): String = path(field).asText()

private fun ObjectNode.textOrNull(field: String): String? = path(field).takeIf { it.isTextual }?.asText()

private fun ObjectNode.isOfAnother(userId: UUID): Boolean = text("user_id") != userId.toString()
