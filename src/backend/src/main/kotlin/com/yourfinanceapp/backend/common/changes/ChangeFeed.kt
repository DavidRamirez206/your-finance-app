package com.yourfinanceapp.backend.common.changes

import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.DecimalNode
import com.fasterxml.jackson.databind.node.JsonNodeFactory
import com.fasterxml.jackson.databind.node.ObjectNode
import com.fasterxml.jackson.databind.node.ValueNode
import com.yourfinanceapp.backend.common.db.UserTransaction
import com.yourfinanceapp.backend.common.security.CurrentUser
import jakarta.servlet.http.HttpServletRequest
import java.math.BigDecimal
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
data class ChangePage(
    val changes: List<Change>,
    val tombstones: List<Tombstone>,
    val cursor: Long,
    val more: Boolean,
    /** How many rows and deletions come after this page; only when it is asked for. */
    val remaining: Long? = null,
)

/**
 * Change feed (ADR-0002): everything visible to the user that changed after a cursor, in the order it
 * changed. Row level security decides what is visible, so the feed needs no rules of its own. A page takes
 * one query for its rows and a fixed number to complete them ([ChangeDetails]), however many rows it has.
 */
@RestController
class ChangeFeedController(private val userTransaction: UserTransaction, private val mapper: ObjectMapper, private val details: ChangeDetails) {
    /** Reads a row as the database wrote it: a rate has more digits than a floating point number keeps (ADR-0003). */
    private val exact = mapper.reader().with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).with(PlainNumbers)

    /** The tables that carry a `version`, read once from the database catalog. People of the withdrawn chats (DEC-217) stay out. */
    private val tables: List<String> by lazy {
        userTransaction.run(UUID.randomUUID()) { db ->
            db.sql(
                """
                select c.table_name from information_schema.columns c
                join information_schema.tables t on t.table_schema = c.table_schema and t.table_name = c.table_name
                where c.table_schema = 'app' and c.column_name = 'version' and t.table_type = 'BASE TABLE'
                  and c.table_name not in ('tombstone', 'conversation_member')
                order by 1
                """,
            ).query(String::class.java).list()
        }
    }

    /** The first rows after the cursor of every one of those tables, and of the deletions, merged by version. */
    private val pageQuery: String by lazy {
        val rows = tables.map { table ->
            """(select '$table' as source, false as gone, null::uuid as id, t.version, to_jsonb(t)::text as row from app."$table" t where t.version > :since order by t.version limit :size)"""
        }
        val gone = "(select table_name, true, row_id, version, null from app.tombstone where version > :since order by version limit :size)"
        (rows + gone).joinToString("\nunion all\n", postfix = "\norder by version limit :size")
    }

    /** How many rows and deletions there are after the cursor. */
    private val countQuery: String by lazy {
        (tables + "tombstone").joinToString("\nunion all\n", "select sum(n) from (", ") as each") { """select count(*) as n from app."$it" t where t.version > :since""" }
    }

    /**
     * [count] also asks how much is left after the page: a first download tells the user how far it is (DEC-322). The phone does so
     * once it knows whose data it is, in their language and their mode, so the account comes in its first page wherever its row is.
     */
    @GetMapping("/v1/changes")
    fun changes(
        @RequestParam(defaultValue = "0") since: Long,
        @RequestParam(defaultValue = "500") limit: Int,
        @RequestParam(defaultValue = "false") count: Boolean,
        request: HttpServletRequest,
    ): ChangePage {
        val size = limit.coerceIn(1, MAX_PAGE)
        // Read before the user's transaction starts: a transaction inside another would replace its user.
        val query = pageQuery
        val counting = if (count) countQuery else null
        val userId = CurrentUser.of(request)
        return userTransaction.runAfterSharedWriters(userId) { db ->
            val page = page(db, userId, query, since, size, withAccount = count && since == 0L)
            if (counting == null) page else page.copy(remaining = if (page.more) db.sql(counting).param("since", page.cursor).query(Long::class.java).single() else 0)
        }
    }

    /** What the page query answers: a row, or the deletion of one when [row] is null. */
    private class Item(val table: String, val id: UUID?, val version: Long, val row: String?)

    private fun page(db: JdbcClient, userId: UUID, query: String, since: Long, size: Int, withAccount: Boolean): ChangePage {
        // One more than the page, to know whether there is another.
        val items = db.sql(query).param("since", since).param("size", size + 1)
            .query { rs, _ -> Item(rs.getString("source"), rs.getObject("id", UUID::class.java), rs.getLong("version"), rs.getString("row")) }.list()
        val taken = items.take(size)
        // Changed after the rest of the page, it comes here and again in its place: the cursor does not move for it.
        val account = if (withAccount) account(db).filter { own -> taken.none { it.version == own.version } } else emptyList()
        val changes = (taken + account).filter { it.row != null }.map { Change(it.table, it.version, exact.readTree(it.row)) }
        details.complete(db, userId, changes.groupBy({ it.table }, { it.row as ObjectNode }))
        return ChangePage(
            changes = changes,
            tombstones = taken.filter { it.row == null }.map { Tombstone(it.table, it.id!!, it.version) },
            cursor = taken.lastOrNull()?.version ?: since,
            more = items.size > size,
        )
    }

    private fun account(db: JdbcClient): List<Item> =
        db.sql("select t.version, to_jsonb(t)::text as row from app.app_user t where t.id = app.current_user_id()")
            .query { rs, _ -> Item("app_user", null, rs.getLong("version"), rs.getString("row")) }.list()

    /** 4000.000000000000 is written as 4000, never as 4E+3. */
    private object PlainNumbers : JsonNodeFactory(true) {
        private fun readResolve(): Any = PlainNumbers
        override fun numberNode(value: BigDecimal?): ValueNode =
            if (value == null) nullNode() else DecimalNode.valueOf(value.stripTrailingZeros().let { if (it.scale() < 0) it.setScale(0) else it })
    }

    private companion object {
        const val MAX_PAGE = 1_000
    }
}
