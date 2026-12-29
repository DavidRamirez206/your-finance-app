package com.yourfinanceapp.backend.shopping.application

import com.fasterxml.jackson.databind.ObjectMapper
import com.yourfinanceapp.backend.common.commands.CommandContext
import com.yourfinanceapp.backend.common.commands.CommandHandler
import com.yourfinanceapp.backend.common.commands.CommandRejected
import com.yourfinanceapp.backend.common.commands.CommandRequest
import com.yourfinanceapp.backend.common.commands.idIn
import com.yourfinanceapp.backend.common.commands.payloadOf
import com.yourfinanceapp.backend.common.commands.orReject
import com.yourfinanceapp.backend.sharing.application.SharedThingDeleted
import com.yourfinanceapp.backend.sharing.application.Thing
import com.yourfinanceapp.rules.sharing.ShareKind
import com.yourfinanceapp.rules.shopping.ItemFields
import com.yourfinanceapp.rules.shopping.ListRole
import com.yourfinanceapp.rules.shopping.ShoppingLists
import java.util.UUID
import org.springframework.context.ApplicationEventPublisher
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component

/** An item as the device sends it: price in minor units of the list's currency. */
data class ItemPayload(val id: UUID, val name: String = "", val priceMinor: Long = -1, val bought: Boolean = false, val quantity: Int = 1)

/** A list as the owner left it; items only when it is created (FR-SHP-001). */
data class ListPayload(
    val id: UUID,
    val name: String = "",
    val description: String? = null,
    val currency: String? = null,
    /** DEC-203: an icon of the app's catalog, or none. */
    val icon: String? = null,
    val items: List<ItemPayload> = emptyList(),
)

data class ListIdPayload(val id: UUID)

/** One item of one list: every item command names its list, whose lock it takes (ADR-0030). */
data class ListItemPayload(val listId: UUID, val id: UUID, val name: String = "", val priceMinor: Long = -1, val bought: Boolean = false, /** Absent keeps the one it has (BR-SHP-007). */ val quantity: Int? = null)

/** The items of a list whose purchase was recorded as an expense, or no longer is (BR-SHP-008). */
data class RecordedItemsPayload(val listId: UUID, val ids: List<UUID> = emptyList(), val recorded: Boolean = true)

/** What the item commands share: reading payloads, the user's role and the events after commit. */
@Component
class ShoppingSupport(private val mapper: ObjectMapper, private val events: ApplicationEventPublisher) {
    fun <T> payload(context: CommandContext, type: Class<T>): T = mapper.payloadOf(context, type)

    /** The id named by [field] of the payload, when it is one; otherwise the handler refuses the payload. */
    fun idIn(request: CommandRequest, field: String): Collection<UUID> = request.idIn(field)

    /**
     * BR-SHP-002: the current user's role on [listId]. A list the user cannot see is `BR-XCT-008`, the same
     * answer as a list that does not exist, so nobody learns of lists they are not in.
     */
    fun role(db: JdbcClient, listId: UUID): ListRole {
        // The list's advisory lock, taken with the transaction, already serializes its writers; a row lock would
        // need the update policy, which only the owner meets.
        db.sql("select id from app.shopping_list where id = ?").param(listId).query(UUID::class.java).list().firstOrNull()
            ?: throw CommandRejected("BR-XCT-008", "not_found")
        val role = db.sql("select role from app.membership where kind = 'list' and thing_id = ? and user_id = app.current_user_id()")
            .param(listId).query(String::class.java).list().firstOrNull()
        // A list the user sees is one they are in (row level security).
        return if (role == "owner") ListRole.OWNER else ListRole.MEMBER
    }

    fun item(payload: ItemPayload): ItemFields = ShoppingLists.checkItem(payload.name, payload.priceMinor, payload.quantity).orReject()

    /** [addedAt] is their order: the items of a new list go a millisecond apart, as on the device. */
    fun insertItem(db: JdbcClient, listId: UUID, userId: UUID, id: UUID, item: ItemFields, bought: Boolean, addedAt: java.time.Instant) {
        db.sql("insert into app.shopping_item (id, list_id, name, price_minor, quantity, bought, created_by, created_at) values (?, ?, ?, ?, ?, ?, ?, ?)")
            .params(id, listId, item.name, item.priceMinor, item.quantity, bought, userId, java.sql.Timestamp.from(addedAt)).update()
    }

    /** DEC-203: a blank icon is none; any other must be one of the app's icons. */
    fun icon(db: JdbcClient, key: String?): String? {
        val icon = key?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val known = db.sql("select count(*) from app.icon_catalog where key = ?").param(icon).query(Long::class.java).single() > 0
        if (!known) throw CommandRejected("BR-SHP-001", "icon")
        return icon
    }

    /** BR-SHP-004: the other people of the list learn that its items changed (grouped, see [ShoppingNotifications]). */
    fun itemsChanged(db: JdbcClient, listId: UUID, userId: UUID) {
        events.publishEvent(ListItemsChanged(listId, userId, others(db, listId, userId)))
    }

    fun others(db: JdbcClient, listId: UUID, userId: UUID): Set<UUID> =
        db.sql("select user_id from app.membership where kind = 'list' and thing_id = ?").param(listId).query(UUID::class.java).set() - userId

    fun publish(event: Any) = events.publishEvent(event)

    fun version(db: JdbcClient, table: String, id: UUID): Map<String, Any?> =
        mapOf("version" to db.sql("select version from app.$table where id = ?").param(id).query(Long::class.java).single())
}

/** FR-SHP-001, BR-SHP-001, BR-SHP-005: the creator owns the list; items may come with it. */
@Component
class CreateShoppingListHandler(private val support: ShoppingSupport) : CommandHandler {
    override val type = "CreateShoppingList"

    override fun sharedThings(request: CommandRequest) = support.idIn(request, "id")

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = support.payload(context, ListPayload::class.java)
        val db = context.db
        val currencies = db.sql("select code from app.user_currency").query(String::class.java).set()
        val list = ShoppingLists.checkList(payload.name, payload.description, payload.currency, currencies).orReject()
        ShoppingLists.checkRoomFor(0, payload.items.size).orReject()
        val items = payload.items.map { it to support.item(it) }
        val icon = support.icon(db, payload.icon)
        db.sql("insert into app.shopping_list (id, owner_id, name, description, currency, icon) values (?, ?, ?, ?, ?, ?)")
            .params(payload.id, context.userId, list.name, list.description, list.currency, icon).update()
        items.forEachIndexed { index, (raw, item) -> support.insertItem(db, payload.id, context.userId, raw.id, item, raw.bought, context.request.recordedAt.plusMillis(index.toLong())) }
        return support.version(db, "shopping_list", payload.id)
    }
}

/** FR-SHP-003, BR-SHP-002: only the owner changes name, description and currency; prices are not converted. */
@Component
class UpdateShoppingListHandler(private val support: ShoppingSupport) : CommandHandler {
    override val type = "UpdateShoppingList"

    override fun sharedThings(request: CommandRequest) = support.idIn(request, "id")

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = support.payload(context, ListPayload::class.java)
        val db = context.db
        ShoppingLists.checkEditList(support.role(db, payload.id)).orReject()
        val currencies = db.sql("select code from app.user_currency").query(String::class.java).set()
        val list = ShoppingLists.checkList(payload.name, payload.description, payload.currency, currencies).orReject()
        val icon = support.icon(db, payload.icon)
        db.sql("update app.shopping_list set name = ?, description = ?, currency = ?, icon = ? where id = ?")
            .params(list.name, list.description, list.currency, icon, payload.id).update()
        return support.version(db, "shopping_list", payload.id)
    }
}

/** FR-SHP-006, BR-SHP-002, BR-SHP-003: the owner deletes the list for everyone; the members are told. */
@Component
class DeleteShoppingListHandler(private val support: ShoppingSupport) : CommandHandler {
    override val type = "DeleteShoppingList"

    override fun sharedThings(request: CommandRequest) = support.idIn(request, "id")

    override fun handle(context: CommandContext): Map<String, Any?> {
        val id = support.payload(context, ListIdPayload::class.java).id
        val db = context.db
        ShoppingLists.checkEditList(support.role(db, id)).orReject()
        val name = db.sql("select name from app.shopping_list where id = ?").param(id).query(String::class.java).single()
        val members = support.others(db, id, context.userId)
        db.sql("delete from app.shopping_list where id = ?").param(id).update()
        support.publish(SharedThingDeleted(Thing(ShareKind.LIST.code, id), name, context.userId, members))
        return emptyMap()
    }
}

/** FR-SHP-003, BR-SHP-002: the owner or a member adds an item. */
@Component
class AddShoppingItemHandler(private val support: ShoppingSupport) : CommandHandler {
    override val type = "AddShoppingItem"

    override fun sharedThings(request: CommandRequest) = support.idIn(request, "listId")

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = support.payload(context, ListItemPayload::class.java)
        val db = context.db
        ShoppingLists.checkEditItems(support.role(db, payload.listId)).orReject()
        val item = support.item(ItemPayload(payload.id, payload.name, payload.priceMinor, quantity = payload.quantity ?: 1))
        // BR-SHP-006: a retried command finds its own item already there and is not counted twice.
        val others = db.sql("select count(*) from app.shopping_item where list_id = ? and id <> ?").params(payload.listId, payload.id).query(Int::class.java).single()
        ShoppingLists.checkRoomFor(others).orReject()
        support.insertItem(db, payload.listId, context.userId, payload.id, item, payload.bought, context.request.recordedAt)
        support.itemsChanged(db, payload.listId, context.userId)
        return support.version(db, "shopping_item", payload.id)
    }
}

/** The item of a list, locked, or `BR-XCT-008` when it is not there (removed meanwhile, or of another list). */
private fun lockItem(db: JdbcClient, listId: UUID, id: UUID) {
    db.sql("select id from app.shopping_item where id = ? and list_id = ? for update").params(id, listId).query(UUID::class.java).list().firstOrNull()
        ?: throw CommandRejected("BR-XCT-008", "not_found")
}

/** FR-SHP-003, BR-SHP-001, BR-SHP-005: name and price of an item. */
@Component
class UpdateShoppingItemHandler(private val support: ShoppingSupport) : CommandHandler {
    override val type = "UpdateShoppingItem"

    override fun sharedThings(request: CommandRequest) = support.idIn(request, "listId")

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = support.payload(context, ListItemPayload::class.java)
        val db = context.db
        ShoppingLists.checkEditItems(support.role(db, payload.listId)).orReject()
        lockItem(db, payload.listId, payload.id)
        val quantity = payload.quantity ?: db.sql("select quantity from app.shopping_item where id = ?").param(payload.id).query(Int::class.java).single()
        val item = support.item(ItemPayload(payload.id, payload.name, payload.priceMinor, quantity = quantity))
        db.sql("update app.shopping_item set name = ?, price_minor = ?, quantity = ? where id = ?").params(item.name, item.priceMinor, item.quantity, payload.id).update()
        support.itemsChanged(db, payload.listId, context.userId)
        return support.version(db, "shopping_item", payload.id)
    }
}

/** FR-SHP-004: checking an item off, or back; it needs no confirmation. */
@Component
class CheckShoppingItemHandler(private val support: ShoppingSupport) : CommandHandler {
    override val type = "CheckShoppingItem"

    override fun sharedThings(request: CommandRequest) = support.idIn(request, "listId")

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = support.payload(context, ListItemPayload::class.java)
        val db = context.db
        ShoppingLists.checkEditItems(support.role(db, payload.listId)).orReject()
        lockItem(db, payload.listId, payload.id)
        db.sql("update app.shopping_item set bought = ?, recorded = recorded and ? where id = ?").params(payload.bought, payload.bought, payload.id).update()
        support.itemsChanged(db, payload.listId, context.userId)
        return support.version(db, "shopping_item", payload.id)
    }
}

/** FR-SHP-010, BR-SHP-008: the bought items whose expense was recorded, so nobody of the list records them again; or not any more. */
@Component
class RecordShoppingItemsHandler(private val support: ShoppingSupport) : CommandHandler {
    override val type = "RecordShoppingItems"

    override fun sharedThings(request: CommandRequest) = support.idIn(request, "listId")

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = support.payload(context, RecordedItemsPayload::class.java)
        val db = context.db
        ShoppingLists.checkEditItems(support.role(db, payload.listId)).orReject()
        // An item removed or put back to buy meanwhile is left as it is.
        val changed = payload.ids.distinct().sumOf { id ->
            db.sql("update app.shopping_item set recorded = ? where id = ? and list_id = ? and bought and recorded <> ?")
                .params(payload.recorded, id, payload.listId, payload.recorded).update()
        }
        if (changed > 0) support.itemsChanged(db, payload.listId, context.userId)
        return emptyMap()
    }
}

/** FR-SHP-003: an item is removed; removing it twice is answered as done. */
@Component
class RemoveShoppingItemHandler(private val support: ShoppingSupport) : CommandHandler {
    override val type = "RemoveShoppingItem"

    override fun sharedThings(request: CommandRequest) = support.idIn(request, "listId")

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = support.payload(context, ListItemPayload::class.java)
        val db = context.db
        ShoppingLists.checkEditItems(support.role(db, payload.listId)).orReject()
        val removed = db.sql("delete from app.shopping_item where id = ? and list_id = ?").params(payload.id, payload.listId).update()
        if (removed > 0) support.itemsChanged(db, payload.listId, context.userId)
        return emptyMap()
    }
}
