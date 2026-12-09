package com.yourfinanceapp.backend.chat

import com.yourfinanceapp.backend.support.FakePushSender
import com.yourfinanceapp.backend.support.TestDatabase
import java.util.UUID
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put

/** The chat on the server (FR-CHT-001 to FR-CHT-007, DEC-155, DEC-156). */
class ChatIT : ChatSupport() {
    @Autowired private lateinit var push: FakePushSender

    @BeforeTest
    fun clean() = push.reset()

    @Test
    fun `AC-CHT-001-01 a friend receives the message with its author and the server's time`() {
        val ana = chatter()
        val luis = chatter()
        befriend(ana, luis)
        val chat = direct(ana, luis)
        // The same chat for both, created once.
        assertEquals(chat, direct(luis, ana))
        val id = sent(ana, chat, " Hi ")
        val row = rows(luis, "chat_message").single { it.path("id").asText() == id.toString() }
        assertEquals("Hi", row.path("body").asText())
        assertEquals(ana.id.toString(), row.path("author_id").asText())
        assertEquals("Ana Pérez", row.path("author_name").asText())
        assertTrue(row.path("received_at").asText().isNotEmpty())
        assertEquals(2, rows(luis, "conversation_member").count { it.path("conversation_id").asText() == chat.toString() })
    }

    @Test
    fun `AC-CHT-001-02 one thousand code points, never more, never only spaces`() {
        val ana = chatter()
        val luis = chatter()
        befriend(ana, luis)
        val chat = direct(ana, luis)
        assertEquals("error.br_cht_001.at most 1000 characters", key(send(ana, chat, "a".repeat(1001))))
        assertEquals(200, send(ana, chat, "😀".repeat(1000)).status)
        assertEquals("error.br_cht_001.required", key(send(ana, chat, "   ")))
    }

    @Test
    fun `AC-CHT-001-03 no chat with someone who is not a friend`() {
        val ana = chatter()
        val marta = chatter()
        val answer = call(ana, post("/v1/chat/direct"), mapOf("userId" to marta.id))
        assertEquals("error.br_cht_004.not_friends", key(answer))
        // AC-SOC-005-02: after the friendship ends the chat is read only for both.
        val luis = chatter()
        befriend(ana, luis)
        val chat = direct(ana, luis)
        sent(ana, chat, "Hi")
        assertEquals(204, call(luis, delete("/v1/friends/${ana.id}")).status)
        assertEquals("error.br_cht_004.not_friends", key(send(ana, chat, "Still there?")))
        assertEquals("error.br_cht_004.not_friends", key(send(luis, chat, "No")))
        assertEquals(listOf<String?>("Hi"), texts(luis, chat))
        assertEquals(chat, direct(ana, luis))
    }

    @Test
    fun `AC-CHT-001-04 thirty in sixty seconds, then the wait in seconds`() {
        val ana = chatter()
        val luis = chatter()
        befriend(ana, luis)
        val chat = direct(ana, luis)
        repeat(30) { sent(ana, chat, "m$it") }
        val refused = send(ana, chat, "one more")
        assertEquals(429, refused.status)
        assertEquals("error.br_cht_002.too_many", key(refused))
        assertTrue(json(refused).path("details").path("retryAfterSeconds").asLong() in 1..60)
        // Older than 60 seconds no longer count.
        TestDatabase.asOwner("update app.chat_message set received_at = received_at - interval '61 seconds' where author_id = '${ana.id}'")
        assertEquals(200, send(ana, chat, "one more").status)
    }

    @Test
    fun `AC-CHT-002-01 a group chat with friends who are not friends of each other`() {
        val ana = chatter()
        val luis = chatter()
        val marta = chatter()
        befriend(ana, luis)
        befriend(ana, marta)
        val trip = groupId(ana, " Trip ", luis, marta)
        sent(ana, trip, "Hello")
        sent(luis, trip, "Hi")
        sent(marta, trip, "Hey")
        assertEquals(listOf<String?>("Hello", "Hi", "Hey"), texts(marta, trip))
        assertEquals("Trip", rows(luis, "conversation").single { it.path("id").asText() == trip.toString() }.path("name").asText())
        // Luis and Marta are told they were added, and see each other's public fields.
        val told = TestDatabase.queryAsOwner("select count(*) from app.notification where type = 'chat' and user_id in ('${luis.id}', '${marta.id}')")
        assertEquals("2", told)
        val members = rows(marta, "conversation_member").filter { it.path("conversation_id").asText() == trip.toString() }
        assertEquals(3, members.size)
        assertTrue(members.all { !it.path("member").isNull })
        // Creating it again with the same id changes nothing.
        assertEquals(201, group(ana, "Trip", luis, marta, id = trip).status)
    }

    @Test
    fun `AC-CHT-002-02 only friends of the manager, AC-CHT-002-03 at most ten people`() {
        val ana = chatter()
        val luis = chatter()
        val pedro = chatter()
        befriend(ana, luis)
        val trip = groupId(ana, "Trip", luis)
        assertEquals("error.br_cht_005.not_friend", key(call(ana, post("/v1/chat/groups/$trip/people"), mapOf("people" to listOf(pedro.id)))))
        val friends = (1..8).map { chatter().also { befriend(ana, it) } }
        assertEquals(204, call(ana, post("/v1/chat/groups/$trip/people"), mapOf("people" to friends.map { it.id })).status)
        val eleventh = chatter().also { befriend(ana, it) }
        assertEquals("error.br_cht_005.full", key(call(ana, post("/v1/chat/groups/$trip/people"), mapOf("people" to listOf(eleventh.id)))))
        // Only the manager adds, renames or removes.
        assertEquals("error.br_cht_005.not_manager", key(call(luis, post("/v1/chat/groups/$trip/people"), mapOf("people" to listOf(ana.id)))))
        assertEquals("error.br_cht_005.not_manager", key(call(luis, put("/v1/chat/groups/$trip/name"), mapOf("name" to "Mine"))))
        assertEquals("error.br_cht_005.not_manager", key(call(luis, delete("/v1/chat/groups/$trip/people/${friends[0].id}"))))
        assertEquals(204, call(ana, put("/v1/chat/groups/$trip/name"), mapOf("name" to "Beach")).status)
        assertEquals(204, call(ana, delete("/v1/chat/groups/$trip/people/${friends[0].id}")).status)
        // The person removed stops seeing the chat.
        assertTrue(rows(friends[0], "conversation").none { it.path("id").asText() == trip.toString() })
        assertTrue(feed(friends[0]).path("tombstones").any { it.path("table").asText() == "conversation_member" })
        // Created with eleven people, counting the creator, it is refused as well.
        assertEquals("error.br_cht_005.full", key(group(ana, "Big", *(friends + luis + eleventh).toTypedArray())))
    }

    @Test
    fun `AC-CHT-002-04 the creator leaves and the longest-standing member manages`() {
        val ana = chatter()
        val luis = chatter()
        val marta = chatter()
        befriend(ana, luis)
        befriend(ana, marta)
        val trip = groupId(ana, "Trip", luis, marta)
        assertEquals(204, call(ana, delete("/v1/chat/groups/$trip/people/${ana.id}")).status)
        assertEquals(204, call(luis, put("/v1/chat/groups/$trip/name"), mapOf("name" to "Luis trip")).status)
        assertEquals("error.br_cht_004.not_participant", key(send(ana, trip, "back?")))
        // With nobody left the chat is deleted.
        assertEquals(204, call(marta, delete("/v1/chat/groups/$trip/people/${marta.id}")).status)
        assertEquals(204, call(luis, delete("/v1/chat/groups/$trip/people/${luis.id}")).status)
        assertEquals("0", TestDatabase.queryAsOwner("select count(*) from app.conversation where id = '$trip'"))
    }

    @Test
    fun `AC-CHT-004-01 the author edits until 15 minutes after its receipt`() {
        val ana = chatter()
        val luis = chatter()
        befriend(ana, luis)
        val chat = direct(ana, luis)
        val id = sent(ana, chat, "Hi")
        assertEquals(200, edit(ana, id, "Hi there").status)
        val row = rows(luis, "chat_message").single { it.path("id").asText() == id.toString() }
        assertEquals("Hi there", row.path("body").asText())
        assertTrue(row.path("edited").asBoolean())
        TestDatabase.asOwner("update app.chat_message set received_at = now() - interval '15 minutes' where id = '$id'")
        assertEquals("error.br_cht_003.too_late", key(edit(ana, id, "Late")))
        assertEquals("error.br_cht_003.too_late", key(remove(ana, id)))
    }

    @Test
    fun `AC-CHT-004-02 a deleted message shows as deleted to everyone and keeps its text hidden`() {
        val ana = chatter()
        val luis = chatter()
        befriend(ana, luis)
        val chat = direct(ana, luis)
        val id = sent(ana, chat, "You owe me")
        assertEquals(200, remove(ana, id).status)
        assertEquals(listOf<String?>(null), texts(luis, chat))
        assertEquals(listOf<String?>(null), texts(ana, chat))
        assertTrue(rows(luis, "chat_message").single { it.path("id").asText() == id.toString() }.path("deleted").asBoolean())
        assertEquals("You owe me", TestDatabase.queryAsOwner("select body from app.chat_message where id = '$id'"))
        assertEquals("error.br_cht_003.deleted", key(edit(ana, id, "Hi")))
        // DEC-155: it can still be reported, and the report keeps the hidden text.
        assertEquals(204, call(luis, post("/v1/reports"), mapOf("messageId" to id, "reason" to "harassment")).status)
        assertEquals("You owe me", TestDatabase.queryAsOwner("select reported_text from app.user_report where message_id = '$id'"))
    }

    @Test
    fun `AC-CHT-004-03 only the author changes a message`() {
        val ana = chatter()
        val luis = chatter()
        befriend(ana, luis)
        val chat = direct(ana, luis)
        val id = sent(ana, chat, "Hi")
        assertEquals("error.br_cht_003.not_author", key(edit(luis, id, "Hacked")))
        assertEquals("error.br_cht_003.not_author", key(remove(luis, id)))
        assertEquals(404, edit(luis, UUID.randomUUID(), "x").status)
    }

    @Test
    fun `AC-CHT-007-01 the same message sent again is stored once`() {
        val ana = chatter()
        val luis = chatter()
        befriend(ana, luis)
        val chat = direct(ana, luis)
        val a = UUID.randomUUID()
        val first = send(ana, chat, "a", a)
        val again = send(ana, chat, "a", a)
        assertEquals(json(first).path("position"), json(again).path("position"))
        sent(ana, chat, "b")
        assertEquals(listOf<String?>("a", "b"), texts(luis, chat))
        // An id already used for another chat is refused.
        val other = chatter().also { befriend(ana, it) }
        assertEquals("error.br_cht_007.id_taken", key(send(ana, direct(ana, other), "a", a)))
    }

    @Test
    fun `AC-CHT-007-02 a refused message does not hold back the others`() {
        val ana = chatter()
        val luis = chatter()
        val marta = chatter()
        befriend(ana, luis)
        befriend(ana, marta)
        val chat = direct(ana, luis)
        val trip = groupId(ana, "Trip", marta)
        assertEquals(204, call(luis, delete("/v1/friends/${ana.id}")).status)
        assertEquals(422, send(ana, chat, "to Luis").status)
        assertEquals(200, send(ana, trip, "to Trip").status)
    }

    @Test
    fun `AC-SOC-006-01 a block ends writing one to one, AC-SOC-006-02 group chats go on`() {
        val ana = chatter()
        val luis = chatter()
        befriend(ana, luis)
        val chat = direct(ana, luis)
        val trip = groupId(ana, "Trip", luis)
        assertEquals(204, call(ana, put("/v1/blocks/${luis.id}")).status)
        assertEquals("error.br_cht_004.blocked", key(send(luis, chat, "Hi")))
        assertEquals("error.br_cht_004.blocked", key(send(ana, chat, "Hi")))
        assertEquals(200, send(luis, trip, "Still here").status)
        assertEquals(listOf<String?>("Still here"), texts(ana, trip))
    }

    @Test
    fun `AC-SOC-007-02 a report keeps the version reported, AC-SOC-007-05 also in group chats`() {
        val ana = chatter()
        val luis = chatter()
        val pedro = chatter()
        befriend(ana, luis)
        befriend(ana, pedro)
        val trip = groupId(ana, "Trip", luis, pedro)
        val id = sent(pedro, trip, "You owe me")
        assertEquals(204, call(luis, post("/v1/reports"), mapOf("messageId" to id, "reason" to "spam")).status)
        assertEquals(200, edit(pedro, id, "Hi").status)
        assertEquals("You owe me", TestDatabase.queryAsOwner("select reported_text from app.user_report where message_id = '$id'"))
        assertEquals(pedro.id.toString(), TestDatabase.queryAsOwner("select reported_user_id from app.user_report where message_id = '$id'"))
        assertEquals("error.br_soc_006.self", key(call(pedro, post("/v1/reports"), mapOf("messageId" to id, "reason" to "spam"))))
        assertEquals(404, call(chatter(), post("/v1/reports"), mapOf("messageId" to id, "reason" to "spam")).status)
    }

    @Test
    fun `AC-SOC-008-01 without the current terms the chat does not open`() {
        val ana = registerUser()
        val luis = chatter()
        befriend(ana, luis)
        assertEquals("error.br_soc_007.terms", key(call(ana, post("/v1/chat/direct"), mapOf("userId" to luis.id))))
        val chat = direct(luis, ana)
        assertEquals("error.br_soc_007.terms", key(send(ana, chat, "Hi")))
        assertEquals("error.br_soc_007.terms", key(group(ana, "Trip", luis)))
        accept(ana)
        assertEquals(200, send(ana, chat, "Hi").status)
    }

    @Test
    fun `AC-CHT-006-01 a closed chat brings one push per chat, unless chat notifications are off`() {
        val ana = chatter()
        val luis = chatter()
        befriend(ana, luis)
        val phone = device(luis)
        val chat = direct(ana, luis)
        sent(ana, chat, "Hi")
        val received = push.chatsTo(phone).single()
        assertEquals("Ana Pérez", received.title)
        assertEquals("Hi", received.body)
        assertEquals(chat.toString(), received.conversationId)
        // DEC-156: push only, never the list.
        assertEquals("0", TestDatabase.queryAsOwner("select count(*) from app.notification where user_id = '${luis.id}' and type = 'chat'"))
        // A group chat names itself and the author; the author never gets their own message.
        val marta = chatter().also { befriend(ana, it) }
        val trip = groupId(ana, "Trip", luis, marta)
        sent(marta, trip, "Hey")
        assertEquals("Trip" to "Ana Pérez: Hey", push.chatsTo(phone).last().let { it.title to it.body })
        // With the chat open on screen nothing is pushed; with chat notifications off neither.
        TestDatabase.asOwner("insert into app.chat_presence (user_id, conversation_id, instance_id) values ('${luis.id}', '$chat', 'other')")
        sent(ana, chat, "Open?")
        assertEquals(2, push.chatsTo(phone).size)
        assertEquals("accepted", command(luis, "UpdateNotificationPreferences", mapOf("preferences" to mapOf("chat" to false))).outcome)
        sent(ana, trip, "Off?")
        assertEquals(2, push.chatsTo(phone).size)
    }

    @Test
    fun `AC-NOT-006-04 joint account activity stays on with chat notifications off`() {
        val ana = chatter()
        val luis = chatter()
        assertEquals("accepted", command(luis, "UpdateNotificationPreferences", mapOf("preferences" to mapOf("chat" to false))).outcome)
        befriend(ana, luis)
        val house = UUID.randomUUID()
        val now = java.time.Instant.now()
        assertEquals("accepted", command(ana, "CreateAccount", mapOf("id" to house, "name" to "House", "description" to "House", "type" to "cash", "currency" to "COP", "color" to "#2E7D32", "initialBalanceMinor" to 10_000_000), recordedAt = now).outcome)
        val invited = call(ana, post("/v1/invitations"), mapOf("kind" to "account", "thingId" to house, "userIds" to listOf(luis.id)))
        assertEquals(201, invited.status, invited.contentAsString)
        assertEquals(204, call(luis, post("/v1/invitations/${json(invited).path("ids")[0].asText()}/answer"), mapOf("accept" to true)).status)
        val category = asUser(ana) { it.sql("select id from app.category where default_key = 'food_drinks_groceries'").query(UUID::class.java).single() }
        val spend = mapOf(
            "commandId" to UUID.randomUUID(), "type" to "RecordTransaction", "recordedAt" to now.plusSeconds(1).toString(), "recordedZone" to "America/Bogota",
            "payload" to mapOf("id" to UUID.randomUUID(), "type" to "expense", "amountMinor" to 4_000_000, "accountId" to house, "categoryId" to category, "paymentMethod" to "cash"),
        )
        assertEquals(200, call(ana, post("/v1/joint-accounts/$house/transactions"), spend).status)
        assertEquals("1", TestDatabase.queryAsOwner("select count(*) from app.notification where user_id = '${luis.id}' and type = 'joint_account_activity'"))
    }

    @Test
    fun `AC-CHT-006-02 the messages of a deleted profile stay with no author`() {
        val ana = chatter()
        val luis = chatter()
        befriend(ana, luis)
        val chat = direct(ana, luis)
        val id = sent(ana, chat, "Bye")
        TestDatabase.asOwner("delete from app.app_user where id = '${ana.id}'")
        val row = rows(luis, "chat_message").single { it.path("id").asText() == id.toString() }
        assertTrue(row.path("author_id").isNull)
        assertTrue(row.path("author_name").isNull)
        assertEquals(listOf<String?>("Bye"), texts(luis, chat))
    }

    @Test
    fun `BR-CHT-004 a membership chat is for the members, and they write in it`() {
        val ana = chatter()
        val luis = chatter()
        val list = UUID.randomUUID()
        befriend(ana, luis)
        TestDatabase.asOwner("insert into app.shopping_list (id, owner_id, name, currency) values ('$list', '${ana.id}', 'Party', 'COP')")
        TestDatabase.asOwner("insert into app.membership (kind, thing_id, user_id, role) values ('list', '$list', '${luis.id}', 'member') on conflict do nothing")
        val chat = UUID.fromString(TestDatabase.queryAsOwner("select app.membership_conversation('list', '$list')"))
        sent(luis, chat, "Milk?")
        assertEquals(listOf<String?>("Milk?"), texts(ana, chat))
        assertEquals("error.br_cht_004.not_participant", key(send(chatter(), chat, "Me too")))
    }
}
