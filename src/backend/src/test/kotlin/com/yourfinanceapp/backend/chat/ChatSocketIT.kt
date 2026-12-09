package com.yourfinanceapp.backend.chat

import com.yourfinanceapp.backend.common.security.FakeTokenVerifier
import com.yourfinanceapp.backend.support.FakePushSender
import com.yourfinanceapp.backend.support.TestDatabase
import com.yourfinanceapp.backend.support.TestUser
import java.net.URI
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.web.socket.TextMessage
import org.springframework.web.socket.WebSocketHttpHeaders
import org.springframework.web.socket.WebSocketSession
import org.springframework.web.socket.client.standard.StandardWebSocketClient
import org.springframework.web.socket.handler.TextWebSocketHandler

/** The chat socket on a real port (ADR-0028, DEC-118). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ChatSocketIT : ChatSupport() {
    @LocalServerPort private var port: Int = 0
    @Autowired private lateinit var push: FakePushSender

    private class Received : TextWebSocketHandler() {
        val messages = LinkedBlockingQueue<String>()
        override fun handleTextMessage(session: WebSocketSession, message: TextMessage) {
            messages += message.payload
        }
    }

    private fun connect(user: TestUser, received: Received): WebSocketSession {
        val headers = WebSocketHttpHeaders().apply { add(FakeTokenVerifier.HEADER, user.firebaseUid) }
        return StandardWebSocketClient().execute(received, headers, URI("ws://localhost:$port/v1/chat/socket")).get(10, TimeUnit.SECONDS)
    }

    private fun show(session: WebSocketSession, chat: UUID) {
        session.sendMessage(TextMessage("""{"type":"show","conversationId":"$chat"}"""))
        // The presence is written before the next message is sent.
        val deadline = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < deadline) {
            if (TestDatabase.queryAsOwner("select count(*) from app.chat_presence where conversation_id = '$chat'") != "0") return
            Thread.sleep(50)
        }
    }

    private fun next(received: Received) = received.messages.poll(10, TimeUnit.SECONDS)?.let { mapper.readTree(it) }

    @Test
    fun `AC-CHT-006-03 one connection brings every chat shown, live`() {
        push.reset()
        val ana = chatter()
        val luis = chatter()
        befriend(ana, luis)
        val phone = device(luis)
        val chat = direct(ana, luis)
        val trip = groupId(ana, "Trip", luis)
        val received = Received()
        val session = connect(luis, received)
        show(session, chat)
        sent(ana, chat, "Hi")
        val first = next(received)!!
        assertEquals("message", first.path("type").asText())
        assertEquals("Hi", first.path("message").path("body").asText())
        assertEquals(ana.id.toString(), first.path("message").path("author_id").asText())
        // The chat on screen is not pushed; the next chat shown uses the same connection.
        assertTrue(push.chatsTo(phone).isEmpty())
        show(session, trip)
        sent(ana, trip, "Trip?")
        assertEquals("Trip?", next(received)!!.path("message").path("body").asText())
        // A message of the chat no longer on screen is pushed instead; an edit reaches the open chat.
        sent(ana, chat, "Still there?")
        assertEquals("Still there?", push.chatsTo(phone).single().body)
        session.sendMessage(TextMessage("""{"type":"ping"}"""))
        session.close()
        val deadline = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < deadline && TestDatabase.queryAsOwner("select count(*) from app.chat_presence where user_id = '${luis.id}'") != "0") Thread.sleep(50)
        assertEquals("0", TestDatabase.queryAsOwner("select count(*) from app.chat_presence where user_id = '${luis.id}'"))
    }

    @Test
    fun `BR-CHT-004 a chat the user does not see is refused on the socket`() {
        val ana = chatter()
        val luis = chatter()
        befriend(ana, luis)
        val chat = direct(ana, luis)
        val stranger = chatter()
        val received = Received()
        val session = connect(stranger, received)
        session.sendMessage(TextMessage("""{"type":"show","conversationId":"$chat"}"""))
        assertEquals("refused", next(received)!!.path("type").asText())
        session.sendMessage(TextMessage("""{"type":"show","conversationId":"not-an-id"}"""))
        assertEquals("refused", next(received)!!.path("type").asText())
        session.sendMessage(TextMessage("not json"))
        session.sendMessage(TextMessage("""{"type":"unknown"}"""))
        session.sendMessage(TextMessage("""{"type":"hide"}"""))
        sent(ana, chat, "Private")
        assertNull(received.messages.poll(1, TimeUnit.SECONDS))
        session.close()
    }
}
