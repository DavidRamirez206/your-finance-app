package com.yourfinanceapp.backend.shopping

import com.fasterxml.jackson.databind.JsonNode
import com.yourfinanceapp.backend.common.security.FakeTokenVerifier
import com.yourfinanceapp.backend.support.CommandAnswer
import com.yourfinanceapp.backend.support.FakePushSender
import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestDatabase
import com.yourfinanceapp.backend.support.TestUser
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post

/** Shopping lists (FR-SHP-001 to FR-SHP-009): commands, sharing through the common membership, notifications. */
class ShoppingListsIT : IntegrationTest() {
    private fun call(user: TestUser, builder: MockHttpServletRequestBuilder, body: Any? = null): MockHttpServletResponse {
        val request = builder.header(FakeTokenVerifier.HEADER, user.firebaseUid)
        if (body != null) request.contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(body))
        return mockMvc.perform(request).andReturn().response
    }

    private fun json(response: MockHttpServletResponse): JsonNode = mapper.readTree(response.contentAsString.ifEmpty { "{}" })

    private fun ok(answer: CommandAnswer): CommandAnswer = answer.also { assertEquals("accepted", it.outcome, it.body.toString()) }

    private fun rule(answer: CommandAnswer): String? = answer.also { assertEquals("rejected", it.outcome, it.body.toString()) }.ruleId

    private fun item(name: String, price: Long, bought: Boolean = false) =
        mapOf("id" to UUID.randomUUID(), "name" to name, "priceMinor" to price, "bought" to bought)

    private fun create(owner: TestUser, name: String = "Party", vararg items: Map<String, Any>): UUID = UUID.randomUUID().also { id ->
        ok(command(owner, "CreateShoppingList", mapOf("id" to id, "name" to name, "currency" to "COP", "items" to items.toList())))
    }

    private fun add(user: TestUser, list: UUID, name: String, price: Long, id: UUID = UUID.randomUUID()) =
        command(user, "AddShoppingItem", mapOf("listId" to list, "id" to id, "name" to name, "priceMinor" to price))

    private fun invite(owner: TestUser, list: UUID, vararg users: TestUser) =
        call(owner, post("/v1/invitations"), mapOf("kind" to "list", "thingId" to list, "userIds" to users.map { it.id }))

    private fun answer(user: TestUser, invitation: String, accept: Boolean) =
        call(user, post("/v1/invitations/$invitation/answer"), mapOf("accept" to accept))

    /** [member] joins [owner]'s list the way the app does: friendship, invitation, acceptance. */
    private fun share(owner: TestUser, list: UUID, member: TestUser) {
        befriend(owner, member)
        val invitation = json(invite(owner, list, member)).path("ids")[0].asText()
        assertEquals(204, answer(member, invitation, true).status)
    }

    private fun feed(user: TestUser): JsonNode = json(call(user, get("/v1/changes?since=0&limit=1000")))

    private fun rows(user: TestUser, table: String): List<JsonNode> =
        feed(user).path("changes").filter { it.path("table").asText() == table }.map { it.path("row") }

    private fun lists(user: TestUser): List<String> = rows(user, "shopping_list").map { it.path("name").asText() }

    private fun items(user: TestUser): Map<String, JsonNode> = rows(user, "shopping_item").associateBy { it.path("name").asText() }

    private fun notifications(user: TestUser): List<String> =
        TestDatabase.queryAsOwner("select coalesce(string_agg(body, '|' order by created_at), '') from app.notification where user_id = '${user.id}' and type = 'sharing'")
            .split('|').filter { it.isNotEmpty() }

    private fun itemNotices(user: TestUser): List<String> = notifications(user).filter { "changed items" in it }

    private fun pair(): Triple<TestUser, TestUser, UUID> {
        val luis = registerUser()
        val ana = registerUser()
        val party = create(luis)
        share(luis, party, ana)
        return Triple(luis, ana, party)
    }

    @Test
    fun `AC-SHP-001-01 create with items`() {
        val ana = registerUser()
        create(ana, "Market", item("Rice", 450_000), item("Eggs", 1_500_000))
        assertEquals(listOf("Market"), lists(ana))
        assertEquals(setOf("Rice", "Eggs"), items(ana).keys)
        assertEquals("owner", rows(ana, "membership").single().path("role").asText())
    }

    @Test
    fun `FR-SHP-001 the items keep the order they were written in`() {
        val ana = registerUser()
        val names = (1..12).map { "Item ${"%02d".format(it)}" }
        val list = UUID.randomUUID()
        val data = mapOf("id" to list, "name" to "Market", "currency" to "COP", "items" to names.map { item(it, 1) })
        // Its items are a millisecond apart, and nobody adds another one that soon.
        ok(command(ana, "CreateShoppingList", data, recordedAt = Instant.now().minusSeconds(1)))
        ok(add(ana, list, "Last", 1))
        assertEquals(names + "Last", asUser(ana) { it.sql("select name from app.shopping_item where list_id = ? order by created_at, id").param(list).query(String::class.java).list() })
    }

    @Test
    fun `AC-SHP-001-02 price zero accepted, negative rejected`() {
        val ana = registerUser()
        val list = create(ana, "Market", item("Free sample", 0))
        assertEquals(0, items(ana).getValue("Free sample").path("price_minor").asLong())
        assertEquals("BR-SHP-005", rule(add(ana, list, "Refund", -100)))
        assertEquals("BR-SHP-005", rule(command(ana, "CreateShoppingList", mapOf("id" to UUID.randomUUID(), "name" to "X", "currency" to "COP", "items" to listOf(item("Bad", -1))))))
        assertEquals(listOf("Market"), lists(ana))
    }

    @Test
    fun `AC-SHP-001-03 item name of 51 characters rejected`() {
        val ana = registerUser()
        val list = create(ana)
        assertEquals("BR-SHP-001", rule(add(ana, list, "a".repeat(51), 100)))
        ok(add(ana, list, "a".repeat(50), 100))
    }

    @Test
    fun `BR-SHP-001 the currency is one of the user's`() {
        val ana = registerUser()
        assertEquals("BR-SHP-001", rule(command(ana, "CreateShoppingList", mapOf("id" to UUID.randomUUID(), "name" to "Trip", "currency" to "EUR"))))
        ok(command(ana, "CreateShoppingList", mapOf("id" to UUID.randomUUID(), "name" to "Trip", "currency" to "usd")))
        assertEquals("USD", rows(ana, "shopping_list").single().path("currency").asText())
    }

    @Test
    fun `AC-SHP-002-01 owned and shared lists, with the owner's username`() {
        val (luis, ana, party) = pair()
        create(ana, "Market")
        assertEquals(setOf("Market", "Party"), lists(ana).toSet())
        val owner = rows(ana, "membership").single { it.path("thing_id").asText() == party.toString() && it.path("role").asText() == "owner" }
        val username = TestDatabase.queryAsOwner("select username from app.app_user where id = '${luis.id}'")
        assertEquals(username, owner.path("member").path("username").asText())
    }

    @Test
    fun `AC-SHP-003-01 a member adds an item, the owner sees it and is told`() {
        val (luis, ana, party) = pair()
        ok(add(ana, party, "Ice", 800_000))
        assertEquals(800_000, items(luis).getValue("Ice").path("price_minor").asLong())
        // The notice names the editor and the list, never the item or its price.
        assertEquals(listOf("Ana Pérez changed items of Party"), itemNotices(luis))
    }

    @Test
    fun `BR-SHP-004 changes of items are told once per editor in 10 minutes`() {
        val (luis, ana, party) = pair()
        val ice = UUID.randomUUID()
        ok(add(ana, party, "Ice", 800_000, ice))
        ok(add(ana, party, "Cups", 100_000))
        ok(command(ana, "CheckShoppingItem", mapOf("listId" to party, "id" to ice, "bought" to true)))
        ok(add(luis, party, "Chips", 50_000))
        assertEquals(1, itemNotices(luis).size)
        assertEquals(1, itemNotices(ana).size)
    }

    @Test
    fun `AC-SHP-003-02 a member cannot change the list`() {
        val (_, ana, party) = pair()
        assertEquals("BR-SHP-002", rule(command(ana, "UpdateShoppingList", mapOf("id" to party, "name" to "Mine", "currency" to "COP"))))
        assertEquals(listOf("Party"), lists(ana))
    }

    @Test
    fun `AC-SHP-003-03 the owner renames, an empty name is rejected, prices are not converted`() {
        val luis = registerUser()
        val party = create(luis, "Party", item("Ice", 800_000))
        assertEquals("BR-SHP-001", rule(command(luis, "UpdateShoppingList", mapOf("id" to party, "name" to " ", "currency" to "COP"))))
        ok(command(luis, "UpdateShoppingList", mapOf("id" to party, "name" to "Fiesta", "description" to "Saturday", "currency" to "USD")))
        assertEquals(listOf("Fiesta"), lists(luis))
        assertEquals(800_000, items(luis).getValue("Ice").path("price_minor").asLong())
    }

    @Test
    fun `DEC-203 a list may carry one of the app's icons, changed or removed by the owner`() {
        val luis = registerUser()
        val id = UUID.randomUUID()
        assertEquals("BR-SHP-001", rule(command(luis, "CreateShoppingList", mapOf("id" to id, "name" to "Party", "currency" to "COP", "icon" to "not_an_icon"))))
        ok(command(luis, "CreateShoppingList", mapOf("id" to id, "name" to "Party", "currency" to "COP", "icon" to "nav_shopping_lists")))
        assertEquals("nav_shopping_lists", rows(luis, "shopping_list").single().path("icon").asText())
        ok(command(luis, "UpdateShoppingList", mapOf("id" to id, "name" to "Party", "currency" to "COP")))
        assertTrue(rows(luis, "shopping_list").single().path("icon").isNull)
    }

    @Test
    fun `AC-SHP-003-05 BR-SHP-006 a list holds at most 50 items`() {
        val luis = registerUser()
        assertEquals("BR-SHP-006", rule(command(luis, "CreateShoppingList", mapOf("id" to UUID.randomUUID(), "name" to "Big", "currency" to "COP",
            "items" to (1..51).map { item("Item $it", 0) }))))
        val party = create(luis, "Party", *(1..49).map { item("Item $it", 0) }.toTypedArray())
        ok(add(luis, party, "Item 50", 0))
        assertEquals("BR-SHP-006", rule(add(luis, party, "Item 51", 0)))
        assertEquals(50, items(luis).size)
    }

    @Test
    fun `AC-SHP-004-01 a member checks off, the owner sees it bought`() {
        val (luis, ana, party) = pair()
        val ice = UUID.randomUUID()
        ok(add(luis, party, "Ice", 800_000, ice))
        ok(command(ana, "CheckShoppingItem", mapOf("listId" to party, "id" to ice, "bought" to true)))
        assertTrue(items(luis).getValue("Ice").path("bought").asBoolean())
        ok(command(ana, "CheckShoppingItem", mapOf("listId" to party, "id" to ice, "bought" to false)))
        assertTrue(!items(luis).getValue("Ice").path("bought").asBoolean())
    }

    @Test
    fun `FR-SHP-003 items are edited and removed by members, a removed item twice is done`() {
        val (luis, ana, party) = pair()
        val ice = UUID.randomUUID()
        ok(add(luis, party, "Ice", 800_000, ice))
        ok(command(ana, "UpdateShoppingItem", mapOf("listId" to party, "id" to ice, "name" to "Ice cubes", "priceMinor" to 900_000)))
        assertEquals(900_000, items(luis).getValue("Ice cubes").path("price_minor").asLong())
        assertEquals("BR-SHP-005", rule(command(ana, "UpdateShoppingItem", mapOf("listId" to party, "id" to ice, "name" to "Ice", "priceMinor" to -1))))
        ok(command(ana, "RemoveShoppingItem", mapOf("listId" to party, "id" to ice)))
        ok(command(luis, "RemoveShoppingItem", mapOf("listId" to party, "id" to ice)))
        assertEquals(emptySet(), items(luis).keys)
        assertEquals("BR-XCT-008", rule(command(ana, "CheckShoppingItem", mapOf("listId" to party, "id" to ice, "bought" to true))))
        assertEquals("BR-XCT-008", rule(command(ana, "UpdateShoppingItem", mapOf("listId" to party, "id" to ice, "name" to "Ice", "priceMinor" to 1))))
    }

    @Test
    fun `BR-SHP-002 people outside the list neither see nor change it`() {
        val (luis, _, party) = pair()
        val marta = registerUser()
        val ice = UUID.randomUUID()
        ok(add(luis, party, "Ice", 800_000, ice))
        assertEquals(emptyList(), lists(marta))
        assertEquals(emptyMap(), items(marta))
        assertEquals("BR-XCT-008", rule(add(marta, party, "Mine", 1)))
        assertEquals("BR-XCT-008", rule(command(marta, "RemoveShoppingItem", mapOf("listId" to party, "id" to ice))))
        assertEquals("BR-XCT-008", rule(command(marta, "DeleteShoppingList", mapOf("id" to party))))
        assertEquals("BR-XCT-008", rule(command(marta, "UpdateShoppingList", mapOf("id" to party, "name" to "Mine", "currency" to "COP"))))
        // An item is changed only through the list it belongs to.
        val other = create(marta, "Other")
        assertEquals("BR-XCT-008", rule(command(marta, "CheckShoppingItem", mapOf("listId" to other, "id" to ice, "bought" to true))))
        assertEquals(setOf("Ice"), items(luis).keys)
    }

    @Test
    fun `BR-SHP-002 an item command without its list is malformed`() {
        val ana = registerUser()
        assertEquals(400, command(ana, "AddShoppingItem", mapOf("id" to UUID.randomUUID(), "name" to "Ice", "priceMinor" to 1)).status)
        assertEquals(400, command(ana, "AddShoppingItem", mapOf("listId" to "nope", "id" to UUID.randomUUID(), "name" to "Ice", "priceMinor" to 1)).status)
    }

    @Test
    fun `AC-SHP-006-01 the owner deletes, members lose it and are told`() {
        val (luis, ana, party) = pair()
        ok(add(ana, party, "Ice", 800_000))
        ok(command(luis, "DeleteShoppingList", mapOf("id" to party)))
        assertEquals(emptyList(), lists(ana))
        val gone = feed(ana).path("tombstones").filter { it.path("table").asText() == "shopping_list" }.map { it.path("id").asText() }
        assertEquals(listOf(party.toString()), gone)
        assertTrue(notifications(ana).any { "Party" in it })
        assertEquals("0", TestDatabase.queryAsOwner("select count(*) from app.shopping_item where list_id = '$party'"))
    }

    @Test
    fun `AC-SHP-006-02 a member cannot delete`() {
        val (_, ana, party) = pair()
        assertEquals("BR-SHP-002", rule(command(ana, "DeleteShoppingList", mapOf("id" to party))))
        assertEquals(listOf("Party"), lists(ana))
    }

    @Test
    fun `AC-SHP-007-01 the invitee is told and does not see the list yet`() {
        val luis = registerUser()
        val ana = registerUser()
        val party = create(luis, "Party", item("Ice", 800_000))
        befriend(luis, ana)
        assertEquals(201, invite(luis, party, ana).status)
        assertEquals(emptyList(), lists(ana))
        assertEquals(emptyMap(), items(ana))
        assertEquals("Party", rows(ana, "invitation").single().path("thing_name").asText())
        assertTrue(notifications(ana).any { "Party" in it })
    }

    @Test
    fun `AC-SHP-007-04 only friends are invited`() {
        val luis = registerUser()
        val marta = registerUser()
        val party = create(luis)
        assertEquals("BR-SHR-003", json(invite(luis, party, marta)).path("ruleId").asText())
    }

    @Test
    fun `AC-SHP-007-03 only the owner invites`() {
        val (_, ana, party) = pair()
        val marta = registerUser()
        befriend(ana, marta)
        assertEquals("BR-SHR-001", json(invite(ana, party, marta)).path("ruleId").asText())
    }

    @Test
    fun `AC-SHP-008-01 accepting shows the list and tells the owner`() {
        val (luis, ana, _) = pair()
        assertEquals(listOf("Party"), lists(ana))
        assertTrue(notifications(luis).any { "Party" in it })
    }

    @Test
    fun `AC-SHP-008-02 declining hides the list and tells nobody`() {
        val luis = registerUser()
        val ana = registerUser()
        val party = create(luis)
        befriend(luis, ana)
        val invitation = json(invite(luis, party, ana)).path("ids")[0].asText()
        assertEquals(204, answer(ana, invitation, false).status)
        assertEquals(emptyList(), lists(ana))
        assertEquals(emptyList(), notifications(luis))
        assertEquals("closed", rows(luis, "invitation").single().path("state").asText())
    }

    @Test
    fun `AC-SHP-009-01 a member leaves and the owner is told`() {
        val (luis, ana, party) = pair()
        ok(add(ana, party, "Ice", 800_000))
        val before = notifications(luis).size
        assertEquals(204, call(ana, delete("/v1/memberships/list/$party")).status)
        assertEquals(emptyList(), lists(ana))
        assertEquals(before + 1, notifications(luis).size)
        // FR-SHP-009: what the former member added stays.
        assertEquals(setOf("Ice"), items(luis).keys)
    }

    @Test
    fun `AC-SHP-009-02 the owner revokes, the member loses the list and is told`() {
        val (luis, ana, party) = pair()
        assertEquals(204, call(luis, delete("/v1/memberships/list/$party/members/${ana.id}")).status)
        assertEquals(emptyList(), lists(ana))
        assertTrue(notifications(ana).any { "Party" in it })
    }

    @Test
    fun `DEC-136 the owner leaves, the member owns the list`() {
        val (luis, ana, party) = pair()
        assertEquals(204, call(luis, delete("/v1/memberships/list/$party")).status)
        assertEquals(listOf("Party"), lists(ana))
        assertEquals(ana.id.toString(), rows(ana, "shopping_list").single().path("owner_id").asText())
        ok(command(ana, "UpdateShoppingList", mapOf("id" to party, "name" to "Mine", "currency" to "COP")))
    }

    @Autowired private lateinit var push: FakePushSender

    @Test
    fun `AC-XCT-012-01 an item Ana adds reaches Luis's device as a notice without text that starts a download`() {
        push.reset()
        val (luis, ana, party) = pair()
        val token = "token-" + UUID.randomUUID()
        assertEquals(204, call(luis, post("/v1/devices"), mapOf("id" to UUID.randomUUID(), "pushToken" to token, "timeZone" to "America/Bogota")).status)
        ok(add(ana, party, "Ice", 500_000))
        assertTrue(push.noticesTo(token) >= 1)
        // The notice carries no text; the change is in Luis's feed for the download it starts.
        assertTrue(push.notices.filter { token in it.tokens }.all { it.collapseKey == luis.id.toString() })
        assertTrue("Ice" in items(luis))
    }

    @Test
    fun `AC-SHP-005-02 BR-SHP-007 the quantity of an item is kept, and one that does not say it changes nothing`() {
        val (luis, ana, party) = pair()
        val eggs = UUID.randomUUID()
        ok(command(luis, "AddShoppingItem", mapOf("listId" to party, "id" to eggs, "name" to "Eggs", "priceMinor" to 400_000, "quantity" to 3)))
        assertEquals(3, items(ana).getValue("Eggs").path("quantity").asInt())
        ok(command(ana, "UpdateShoppingItem", mapOf("listId" to party, "id" to eggs, "name" to "Eggs", "priceMinor" to 450_000)))
        assertEquals(3, items(luis).getValue("Eggs").path("quantity").asInt())
        assertEquals("BR-SHP-007", rule(command(ana, "UpdateShoppingItem", mapOf("listId" to party, "id" to eggs, "name" to "Eggs", "priceMinor" to 450_000, "quantity" to 1_000))))
        ok(add(luis, party, "Ice", 100))
        assertEquals(1, items(ana).getValue("Ice").path("quantity").asInt())
    }

    @Test
    fun `AC-SHP-010-03 BR-SHP-008 the items recorded by one member are recorded for all until they are bought again`() {
        val (luis, ana, party) = pair()
        val ice = UUID.randomUUID()
        val cups = UUID.randomUUID()
        ok(add(luis, party, "Ice", 800_000, ice))
        ok(add(luis, party, "Cups", 300_000, cups))
        ok(command(ana, "CheckShoppingItem", mapOf("listId" to party, "id" to ice, "bought" to true)))
        // Cups is not bought, so it is not recorded.
        ok(command(ana, "RecordShoppingItems", mapOf("listId" to party, "ids" to listOf(ice, cups), "recorded" to true)))
        assertEquals(listOf(true, false), listOf("Ice", "Cups").map { items(luis).getValue(it).path("recorded").asBoolean() })
        ok(command(luis, "CheckShoppingItem", mapOf("listId" to party, "id" to ice, "bought" to false)))
        ok(command(luis, "CheckShoppingItem", mapOf("listId" to party, "id" to ice, "bought" to true)))
        assertEquals(false, items(ana).getValue("Ice").path("recorded").asBoolean())
        ok(command(luis, "RecordShoppingItems", mapOf("listId" to party, "ids" to listOf(ice), "recorded" to true)))
        ok(command(luis, "RecordShoppingItems", mapOf("listId" to party, "ids" to listOf(ice), "recorded" to false)))
        assertEquals(false, items(ana).getValue("Ice").path("recorded").asBoolean())
        assertEquals("BR-XCT-008", rule(command(registerUser(), "RecordShoppingItems", mapOf("listId" to party, "ids" to listOf(ice), "recorded" to true))))
    }
}
