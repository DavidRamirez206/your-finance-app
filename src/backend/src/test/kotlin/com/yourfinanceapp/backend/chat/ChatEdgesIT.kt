package com.yourfinanceapp.backend.chat

import com.yourfinanceapp.backend.chat.application.AddedToGroupChat
import com.yourfinanceapp.backend.chat.application.ChatMessageSent
import com.yourfinanceapp.backend.chat.application.ChatPushes
import com.yourfinanceapp.backend.chat.infrastructure.ChatListener
import com.yourfinanceapp.backend.chat.infrastructure.ChatSockets
import com.yourfinanceapp.backend.support.FakePushSender
import com.yourfinanceapp.backend.support.TestDatabase
import java.lang.reflect.Proxy
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.web.socket.TextMessage
import org.springframework.web.socket.WebSocketSession

/** The chat's refusals, retries and failures that the main scenarios do not reach. */
class ChatEdgesIT : ChatSupport() {
    @Autowired private lateinit var sockets: ChatSockets
    @Autowired private lateinit var pushes: ChatPushes
    @Autowired private lateinit var push: FakePushSender

    /** A socket session of this instance; [open] false or [failing] true for a closed or broken connection. */
    private fun session(open: Boolean = true, failing: Boolean = false, sent: MutableList<String> = mutableListOf()): WebSocketSession {
        val id = UUID.randomUUID().toString()
        return Proxy.newProxyInstance(javaClass.classLoader, arrayOf(WebSocketSession::class.java)) { _, method, args ->
            when (method.name) {
                "getId" -> id
                "isOpen" -> open
                "sendMessage" -> if (failing) throw java.io.IOException("broken") else { sent += (args[0] as TextMessage).payload; null }
                "hashCode" -> id.hashCode()
                "equals" -> args[0] === this
                "toString" -> "session $id"
                else -> null
            }
        } as WebSocketSession
    }

    @Test
    fun `BR-CHT-005 group chats refuse what does not exist or is not valid`() {
        val ana = chatter()
        val luis = chatter()
        befriend(ana, luis)
        assertEquals("error.br_cht_005.required", key(group(ana, " ", luis)))
        // The creator and repeated people count once.
        val trip = UUID.fromString(json(call(ana, post("/v1/chat/groups"), mapOf("id" to UUID.randomUUID(), "name" to "Trip", "people" to listOf(luis.id, luis.id, ana.id)))).path("conversationId").asText())
        assertEquals(2, rows(ana, "conversation_member").count { it.path("conversation_id").asText() == trip.toString() })
        val unknown = UUID.randomUUID()
        assertEquals(404, call(ana, put("/v1/chat/groups/$unknown/name"), mapOf("name" to "x")).status)
        assertEquals(404, call(ana, post("/v1/chat/groups/$unknown/people"), mapOf("people" to listOf(luis.id))).status)
        assertEquals(404, call(ana, delete("/v1/chat/groups/$unknown/people/${luis.id}")).status)
        assertEquals("error.br_cht_005.required", key(call(ana, put("/v1/chat/groups/$trip/name"), mapOf("name" to ""))))
        // A one-to-one chat is not a group chat.
        val chat = direct(ana, luis)
        assertEquals(404, call(ana, put("/v1/chat/groups/$chat/name"), mapOf("name" to "x")).status)
        // Adding someone already in it adds nobody; removing someone not in it finds nobody.
        assertEquals("error.br_cht_005.nobody", key(call(ana, post("/v1/chat/groups/$trip/people"), mapOf("people" to listOf(luis.id)))))
        assertEquals(404, call(ana, delete("/v1/chat/groups/$trip/people/${chatter().id}")).status)
        // Bad requests.
        assertEquals(400, call(ana, post("/v1/chat/direct"), mapOf<String, Any>()).status)
        assertEquals(400, call(ana, post("/v1/chat/groups"), mapOf("name" to "x")).status)
        assertEquals(400, call(ana, post("/v1/chat/messages"), mapOf("conversationId" to chat, "text" to "x")).status)
        assertEquals(400, call(ana, post("/v1/chat/messages"), mapOf("id" to UUID.randomUUID(), "text" to "x")).status)
        assertEquals(404, send(ana, unknown, "x").status)
        assertEquals("error.br_cht_001.required", key(edit(ana, sent(ana, chat, "Hi"), " ")))
        // Fields left out count as empty.
        assertEquals("error.br_cht_005.required", key(call(ana, put("/v1/chat/groups/$trip/name"), mapOf<String, Any>())))
        assertEquals("error.br_cht_005.required", key(call(ana, post("/v1/chat/groups"), mapOf("id" to UUID.randomUUID()))))
        assertEquals("error.br_cht_001.required", key(call(ana, post("/v1/chat/messages"), mapOf("id" to UUID.randomUUID(), "conversationId" to chat))))
        assertEquals("error.br_cht_001.required", key(call(ana, put("/v1/chat/messages/${UUID.randomUUID()}"), mapOf<String, Any>())))
        // A message whose author is gone changes for nobody.
        val orphan = sent(luis, chat, "Bye")
        TestDatabase.asOwner("update app.chat_message set author_id = null where id = '$orphan'")
        assertEquals("error.br_cht_003.not_author", key(remove(ana, orphan)))
    }

    @Test
    fun `BR-CHT-004 one to one with someone whose profile is gone is closed`() {
        val ana = chatter()
        val luis = chatter()
        befriend(ana, luis)
        val chat = direct(ana, luis)
        TestDatabase.asOwner("delete from app.app_user where id = '${luis.id}'")
        assertEquals("error.br_cht_004.not_friends", key(send(ana, chat, "Hello?")))
    }

    @Test
    fun `BR-SOC-006 a message report needs a reason and an author`() {
        val ana = chatter()
        val luis = chatter()
        befriend(ana, luis)
        val chat = direct(ana, luis)
        val id = sent(luis, chat, "Hi")
        assertEquals("error.br_soc_006.reason", key(call(ana, post("/v1/reports"), mapOf("messageId" to id, "reason" to "boring"))))
        TestDatabase.asOwner("update app.chat_message set author_id = null where id = '$id'")
        assertEquals(404, call(ana, post("/v1/reports"), mapOf("messageId" to id, "reason" to "spam")).status)
    }

    @Test
    fun `ADR-0028 sockets that are closed, broken or unknown do not stop the others`() {
        val ana = chatter()
        val luis = chatter()
        befriend(ana, luis)
        val chat = direct(ana, luis)
        val unknown = session()
        assertFalse(sockets.show(unknown, chat))
        sockets.ping(unknown)
        sockets.hide(unknown)
        sockets.disconnected(unknown)
        val received = mutableListOf<String>()
        val good = session(sent = received)
        val closed = session(open = false)
        val broken = session(failing = true)
        listOf(good, closed, broken).forEach { sockets.connected(it, luis.id) }
        // A ping or a hide with no chat on screen does nothing.
        sockets.ping(good)
        sockets.hide(good)
        listOf(good, closed, broken).forEach { assertTrue(sockets.show(it, chat)) }
        val id = sent(ana, chat, "Hi")
        sockets.deliver(chat, id)
        sockets.deliver(chat, UUID.randomUUID())
        sockets.deliver(UUID.randomUUID(), id)
        assertTrue(received.any { it.contains("\"Hi\"") })
        sockets.ping(good)
        listOf(good, closed, broken).forEach(sockets::disconnected)
        sockets.close()
        assertEquals("0", TestDatabase.queryAsOwner("select count(*) from app.chat_presence where user_id = '${luis.id}'"))
    }

    @Test
    fun `ADR-0028 notifications that are not a chat message are skipped by the listener`() {
        TestDatabase.asOwner("select pg_notify('chat', 'garbage')")
        TestDatabase.asOwner("select pg_notify('chat', 'not:ids')")
        // A listener that cannot reach the database tries again and stops when asked.
        val lost = ChatListener(sockets, "jdbc:postgresql://127.0.0.1:1/none", "nobody", "none")
        // Stopping one that never started is harmless.
        ChatListener(sockets, "jdbc:postgresql://127.0.0.1:1/none", "nobody", "none").stop()
        lost.start()
        Thread.sleep(300)
        lost.stop()
    }

    @Test
    fun `DEC-156 pushes of a membership chat, lost tokens, and failures that stay quiet`() {
        push.reset()
        val ana = chatter()
        val luis = chatter()
        befriend(ana, luis)
        val list = UUID.randomUUID()
        TestDatabase.asOwner("insert into app.shopping_list (id, owner_id, name, currency) values ('$list', '${ana.id}', 'Party', 'COP')")
        TestDatabase.asOwner("insert into app.membership (kind, thing_id, user_id, role) values ('list', '$list', '${luis.id}', 'member') on conflict do nothing")
        val chat = UUID.fromString(TestDatabase.queryAsOwner("select app.membership_conversation('list', '$list')"))
        val phone = device(luis)
        push.gone += phone
        sent(ana, chat, "Milk?")
        assertEquals("Party" to "Ana Pérez: Milk?", push.chatsTo(phone).single().let { it.title to it.body })
        assertEquals("0", TestDatabase.queryAsOwner("select count(*) from app.device where user_id = '${luis.id}' and push_token is not null"))
        // A message that no longer exists and a person who no longer exists are only logged.
        pushes.on(ChatMessageSent(chat, UUID.randomUUID(), ana.id))
        pushes.on(AddedToGroupChat(chat, "Trip", "Ana", listOf(UUID.randomUUID())))
    }
}
