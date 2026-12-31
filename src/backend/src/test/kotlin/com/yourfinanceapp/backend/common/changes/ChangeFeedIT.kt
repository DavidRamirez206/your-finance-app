package com.yourfinanceapp.backend.common.changes

import com.fasterxml.jackson.databind.JsonNode
import com.yourfinanceapp.backend.common.security.FakeTokenVerifier
import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestDatabase
import com.yourfinanceapp.backend.support.TestUser
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get

/** `GET /v1/changes` (ADR-0002): rows and tombstones after a cursor, only the user's own. */
class ChangeFeedIT : IntegrationTest() {
    private fun changes(user: TestUser, since: Long = 0, limit: Int = 500): JsonNode {
        val response = mockMvc.perform(get("/v1/changes?since=$since&limit=$limit").header(FakeTokenVerifier.HEADER, user.firebaseUid)).andReturn().response
        assertEquals(200, response.status)
        return mapper.readTree(response.contentAsString)
    }

    /** A page as a phone asks for it in its first download: with how much is left after it. */
    private fun counted(user: TestUser, since: Long, limit: Int): JsonNode =
        mapper.readTree(mockMvc.perform(get("/v1/changes?since=$since&limit=$limit&count=true").header(FakeTokenVerifier.HEADER, user.firebaseUid)).andReturn().response.contentAsString)

    /** Every page from [since] until the feed says there is no more. */
    private fun all(user: TestUser, since: Long = 0, limit: Int = 500): Triple<List<JsonNode>, List<JsonNode>, Long> {
        val rows = mutableListOf<JsonNode>()
        val gone = mutableListOf<JsonNode>()
        var cursor = since
        do {
            val page = changes(user, cursor, limit)
            rows.addAll(page.path("changes"))
            gone.addAll(page.path("tombstones"))
            assertTrue(page.path("cursor").asLong() >= cursor)
            cursor = page.path("cursor").asLong()
        } while (page.path("more").asBoolean())
        return Triple(rows, gone, cursor)
    }

    private fun account(user: TestUser, name: String, balance: Long = 0): UUID = UUID.randomUUID().also { id ->
        val answer = command(
            user, "CreateAccount",
            mapOf("id" to id, "name" to name, "description" to name, "type" to "cash", "currency" to "COP", "color" to "#2E7D32", "initialBalanceMinor" to balance),
        )
        assertEquals("accepted", answer.outcome, answer.body.toString())
    }

    private fun List<JsonNode>.of(table: String) = filter { it.path("table").asText() == table }

    @Test
    fun `ADR-0003 a rate reaches the device with all its decimals`() {
        val user = registerUser()
        val wallet = account(user, "Wallet", 10_000_000_00)
        val dollars = UUID.randomUUID()
        assertEquals("accepted", command(user, "AddCurrency", mapOf("code" to "USD")).outcome)
        val made = command(user, "CreateAccount", mapOf("id" to dollars, "name" to "Dollars", "description" to "", "type" to "savings", "currency" to "USD", "color" to "#2E7D32", "initialBalanceMinor" to 1_000_00))
        assertEquals("accepted", made.outcome, made.body.toString())
        fun sent(amount: Long, arrives: Long): String {
            val id = UUID.randomUUID()
            val answer = command(user, "RecordTransaction", mapOf("id" to id, "type" to "transfer", "amountMinor" to amount, "sourceAccountId" to dollars, "destinationAccountId" to wallet, "destinationAmountMinor" to arrives, "paymentMethod" to "bank_transfer"))
            assertEquals("accepted", answer.outcome, answer.body.toString())
            val page = mockMvc.perform(get("/v1/changes?since=0&limit=1000").header(FakeTokenVerifier.HEADER, user.firebaseUid)).andReturn().response.contentAsString
            return Regex("\"id\":\"$id\".*?\"effective_rate\":([^,}]+)").find(page)!!.groupValues[1]
        }
        // 2,032.16 for 0.21: 9676.952380952380952…, with 12 decimals.
        assertEquals("9676.952380952381", sent(21, 203_216))
        assertEquals("4000", sent(1_00, 4_000_00))
        assertEquals("4123.5", sent(1_00, 4_123_50))
    }

    @Test
    fun `DEC-322 a first download knows from its first page how much there is in all, and only when it asks`() {
        val user = registerUser()
        val old = account(user, "Old", 0)
        account(user, "Wallet", 1_000_000)
        assertEquals("accepted", command(user, "DeleteAccount", mapOf("id" to old)).outcome)
        val (rows, gone, _) = all(user)
        assertEquals(1, gone.size)
        fun counted(since: Long): JsonNode = counted(user, since, limit = 20)
        val first = counted(0)
        assertEquals(rows.size + gone.size - 20L, first.path("remaining").asLong())
        // From any point it is what is left, down to nothing in the last page.
        val second = counted(first.path("cursor").asLong())
        assertEquals(rows.size + gone.size - 40L, second.path("remaining").asLong())
        assertEquals(0L, counted(rows.last().path("version").asLong()).path("remaining").asLong())
        // The rest of the synchronizations do not pay for counting.
        assertFalse(changes(user, limit = 20).has("remaining"))
    }

    @Test
    fun `AC-AUT-017-07 the account comes in the first page of a first download, also when it is the last that changed`() {
        val user = registerUser()
        account(user, "Wallet", 1_000_000)
        assertEquals("accepted", command(user, "UpdatePreferences", mapOf("language" to "es")).outcome)
        val (rows, _, _) = all(user)
        assertEquals("app_user", rows.last().path("table").asText())
        val first = counted(user, 0, limit = 20)
        assertEquals(listOf("es"), first.path("changes").toList().of("app_user").map { it.path("row").path("language").asText() })
        // Nothing in between is skipped for it: the next page goes on from the twentieth row, and the account comes again in its place.
        assertEquals(20 + 1, first.path("changes").size())
        assertEquals(rows[19].path("version").asLong(), first.path("cursor").asLong())
        assertEquals(rows.size - 20L, first.path("remaining").asLong())
        assertTrue(counted(user, first.path("cursor").asLong(), limit = 20).path("changes").toList().of("app_user").isEmpty())
        // Once when the page has it anyway, and only in a first download.
        assertEquals(1, counted(user, 0, limit = 500).path("changes").toList().of("app_user").size)
        assertTrue(changes(user, limit = 20).path("changes").toList().of("app_user").isEmpty())
    }

    @Test
    fun `ADR-0002 a new device downloads everything the user has, in order`() {
        val user = registerUser()
        val wallet = account(user, "Wallet", 1_000_000)
        val (rows, gone, cursor) = all(user)
        // The default data of the user and the new account, each row once.
        assertEquals(1, rows.of("app_user").size)
        assertEquals(85, rows.of("category").size)
        val downloaded = rows.of("account").single()
        assertEquals(wallet.toString(), downloaded.path("row").path("id").asText())
        assertEquals(1_000_000L, downloaded.path("row").path("balance_minor").asLong())
        assertEquals("Wallet", downloaded.path("row").path("name").asText())
        assertTrue(gone.isEmpty())
        val versions = rows.map { it.path("version").asLong() }
        assertEquals(versions.sorted(), versions)
        assertEquals(versions.last(), cursor)
        // Nothing changed since: the feed is empty and the cursor stays.
        val again = changes(user, cursor)
        assertTrue(again.path("changes").isEmpty)
        assertFalse(again.path("more").asBoolean())
        assertEquals(cursor, again.path("cursor").asLong())
    }

    @Test
    fun `ADR-0002 small pages add up to the same changes`() {
        val user = registerUser()
        account(user, "Wallet")
        val whole = all(user).first.map { it.path("table").asText() + it.path("version").asLong() }
        val paged = all(user, limit = 7).first.map { it.path("table").asText() + it.path("version").asLong() }
        assertEquals(whole, paged)
        assertEquals(7, changes(user, limit = 7).path("changes").size())
        assertTrue(changes(user, limit = 7).path("more").asBoolean())
    }

    @Test
    fun `ADR-0002 a transaction arrives with its entries, its tags and the new balance`() {
        val user = registerUser()
        val wallet = account(user, "Wallet", 1_000_000)
        val cursor = all(user).third
        val tag = UUID.randomUUID()
        val id = UUID.randomUUID()
        val category = asUser(user) { db ->
            db.sql("insert into app.tag (id, user_id, name, color) values (?, ?, 'Trip', '#2E7D32')").params(tag, user.id).update()
            db.sql("select id from app.category where default_key = 'food_drinks_groceries'").query(UUID::class.java).single()
        }
        val answer = command(
            user, "RecordTransaction",
            mapOf("id" to id, "type" to "expense", "amountMinor" to 400_000, "accountId" to wallet, "categoryId" to category, "paymentMethod" to "cash", "tagIds" to listOf(tag)),
        )
        assertEquals("accepted", answer.outcome, answer.body.toString())

        val rows = all(user, cursor).first
        val transaction = rows.of("transaction").single().path("row")
        assertEquals(id.toString(), transaction.path("id").asText())
        assertEquals(400_000L, transaction.path("amount_minor").asLong())
        assertEquals(listOf(tag.toString()), transaction.path("tag_ids").map { it.asText() })
        val entry = rows.of("account_entry").single().path("row")
        assertEquals(1L, entry.path("sequence").asLong())
        assertEquals(600_000L, entry.path("balance_after_minor").asLong())
        assertEquals(600_000L, rows.of("account").single().path("row").path("balance_minor").asLong())
        // Only what changed: the categories are not sent again.
        assertTrue(rows.of("category").isEmpty())
    }

    @Test
    fun `ADR-0002 a deleted row arrives as a tombstone`() {
        val user = registerUser()
        val wallet = account(user, "Wallet")
        val cursor = all(user).third
        assertEquals("accepted", command(user, "DeleteAccount", mapOf("id" to wallet)).outcome)
        val (rows, gone, _) = all(user, cursor)
        assertTrue(rows.of("account").isEmpty())
        val tombstone = gone.single()
        assertEquals("account", tombstone.path("table").asText())
        assertEquals(wallet.toString(), tombstone.path("id").asText())
    }

    @Test
    fun `ADR-0002 two users writing in the same list in parallel never make the other's feed skip a row`() {
        val ana = registerUser()
        val luis = registerUser()
        val list = UUID.randomUUID()
        asUser(ana) { db ->
            db.sql("insert into app.shopping_list (id, owner_id, name, currency) values (?, ?, 'Market', 'COP')").params(list, ana.id).update()
        }
        TestDatabase.asOwner("insert into app.membership (kind, thing_id, user_id) values ('list', '$list', '${luis.id}')")
        val start = all(luis).third

        fun addItem(user: TestUser, id: UUID, name: String, beforeCommit: () -> Unit = {}) = userTransaction.run(user.id, shared = listOf(list)) { db ->
            db.sql("insert into app.shopping_item (id, list_id, name, price_minor, created_by) values (?, ?, ?, 1000, ?)").params(id, list, name, user.id).update()
            beforeCommit()
        }

        val fromAna = UUID.randomUUID()
        val fromLuis = UUID.randomUUID()
        val written = CountDownLatch(1)
        val commit = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(3)
        try {
            // Ana's item has its version and is not committed yet.
            val first = pool.submit { addItem(ana, fromAna, "Rice") { written.countDown(); commit.await(20, TimeUnit.SECONDS) } }
            assertTrue(written.await(10, TimeUnit.SECONDS))
            // Luis writes in the same list and his device asks for changes meanwhile: both wait for Ana.
            val second = pool.submit { addItem(luis, fromLuis, "Beans") }
            val feed = pool.submit<JsonNode> { changes(luis, start) }
            Thread.sleep(700)
            assertFalse(second.isDone)
            assertFalse(feed.isDone)
            commit.countDown()
            first.get(20, TimeUnit.SECONDS)
            second.get(20, TimeUnit.SECONDS)

            // Whatever page Luis got, following its cursor brings each item exactly once, Ana's first.
            val page = feed.get(20, TimeUnit.SECONDS)
            val items = (page.path("changes").toList() + all(luis, page.path("cursor").asLong()).first).of("shopping_item")
            assertEquals(listOf(fromAna.toString(), fromLuis.toString()), items.sortedBy { it.path("version").asLong() }.map { it.path("row").path("id").asText() })
            assertTrue(page.path("changes").toList().of("shopping_item").any { it.path("row").path("id").asText() == fromAna.toString() })
            // Ana's feed has both too.
            assertEquals(2, all(ana, start).first.of("shopping_item").size)
        } finally {
            commit.countDown()
            pool.shutdownNow()
        }
    }

    @Test
    fun `ADR-0022 the feed never carries another user's rows`() {
        val ana = registerUser()
        val luis = registerUser()
        val wallet = account(ana, "Wallet")
        assertEquals("accepted", command(ana, "DeleteAccount", mapOf("id" to account(ana, "Old"))).outcome)
        val (rows, gone, _) = all(luis)
        assertTrue(rows.none { it.path("row").path("id").asText() == wallet.toString() })
        assertTrue(rows.all { it.path("row").path("user_id").asText(luis.id.toString()) == luis.id.toString() })
        assertTrue(gone.isEmpty())
        assertEquals(401, mockMvc.perform(get("/v1/changes")).andReturn().response.status)
    }
}
