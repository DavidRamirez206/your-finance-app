package com.yourfinanceapp.backend.common.events

import com.yourfinanceapp.backend.support.ApiTest
import com.yourfinanceapp.backend.common.security.FakeTokenVerifier
import com.yourfinanceapp.backend.support.TestDatabase
import com.yourfinanceapp.backend.support.TestUser
import java.net.URI
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.web.socket.TextMessage
import org.springframework.web.socket.WebSocketHttpHeaders
import org.springframework.web.socket.WebSocketSession
import org.springframework.web.socket.client.standard.StandardWebSocketClient
import org.springframework.web.socket.handler.TextWebSocketHandler

/** ADR-0039 on a real port, and actions that arrive at the same time (concurrency). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class LiveChangesIT : ApiTest() {
    @LocalServerPort private var port: Int = 0

    private class Received : TextWebSocketHandler() {
        val messages = LinkedBlockingQueue<String>()
        override fun handleTextMessage(session: WebSocketSession, message: TextMessage) {
            messages += message.payload
        }
    }

    /** The app of [user] in the foreground: the socket open. */
    private fun open(user: TestUser, received: Received): WebSocketSession {
        val headers = WebSocketHttpHeaders().apply { add(FakeTokenVerifier.HEADER, user.firebaseUid) }
        return StandardWebSocketClient().execute(received, headers, URI("ws://localhost:$port/v1/chat/socket")).get(10, TimeUnit.SECONDS)
    }

    private fun request(from: TestUser, to: TestUser) = call(from, post("/v1/friend-requests"), mapOf("userId" to to.id))

    private fun answer(user: TestUser, id: String) = call(user, post("/v1/friend-requests/$id/answer"), mapOf("accept" to true))

    /** Runs every [actions] at the same instant on its own thread and returns their results in order. */
    private fun <T> together(actions: List<() -> T>): List<T> {
        val pool = Executors.newFixedThreadPool(actions.size)
        val start = CountDownLatch(1)
        try {
            val futures = actions.map { action -> pool.submit<T> { start.await(); action() } }
            start.countDown()
            return futures.map { it.get(30, TimeUnit.SECONDS) }
        } finally {
            pool.shutdownNow()
        }
    }

    private fun pendingBetween(a: TestUser, b: TestUser): Int = TestDatabase.queryAsOwner(
        "select count(*) from app.friend_request where state = 'pending' and least(sender_id, receiver_id) = least('${a.id}'::uuid, '${b.id}'::uuid) " +
            "and greatest(sender_id, receiver_id) = greatest('${a.id}'::uuid, '${b.id}'::uuid)",
    ).toInt()

    private fun friendships(a: TestUser, b: TestUser): Int = TestDatabase.queryAsOwner(
        "select count(*) from app.friendship where user_low = least('${a.id}'::uuid, '${b.id}'::uuid) and user_high = greatest('${a.id}'::uuid, '${b.id}'::uuid)",
    ).toInt()

    @Test
    fun `ADR-0039 an open app hears a friend request and its answer at once, the author's app does not`() {
        val ana = registerUser()
        val luis = registerUser()
        val toAna = Received()
        val toLuis = Received()
        val anaApp = open(ana, toAna)
        val luisApp = open(luis, toLuis)
        try {
            val sent = request(ana, luis)
            assertEquals(201, sent.status, sent.contentAsString)
            assertEquals("""{"type":"changes"}""", toLuis.messages.poll(5, TimeUnit.SECONDS))
            assertNull(toAna.messages.poll(500, TimeUnit.MILLISECONDS))
            assertTrue(answer(luis, json(sent).path("id").asText()).status in 200..299)
            assertEquals("""{"type":"changes"}""", toAna.messages.poll(5, TimeUnit.SECONDS))
        } finally {
            anaApp.close()
            luisApp.close()
        }
        // Closed (the app in the background): nothing is sent to it, and nothing fails.
        val marta = registerUser()
        assertEquals(201, request(marta, luis).status)
        assertNull(toLuis.messages.poll(500, TimeUnit.MILLISECONDS))
    }

    @Test
    fun `ADR-0039 twenty requests at the same time reach one open app as twenty whole notices`() {
        val luis = registerUser()
        val senders = (1..20).map { registerUser() }
        val received = Received()
        val app = open(luis, received)
        try {
            val statuses = together(senders.map { s -> { request(s, luis).status } })
            assertEquals(List(20) { 201 }, statuses)
            val notices = (1..20).map { received.messages.poll(10, TimeUnit.SECONDS) }
            assertTrue(notices.all { it == """{"type":"changes"}""" }, notices.toString())
            assertTrue(app.isOpen)
        } finally {
            app.close()
        }
    }

    @Test
    fun `BR-SOC-003 the same request sent twice at the same time leaves one pending request and no server error`() {
        val ana = registerUser()
        val luis = registerUser()
        val answers = together(listOf({ request(ana, luis) }, { request(ana, luis) }))
        assertEquals(1, answers.count { it.status == 201 }, answers.map { it.status }.toString())
        assertTrue(answers.none { it.status >= 500 }, answers.map { it.contentAsString }.toString())
        assertEquals(1, pendingBetween(ana, luis))
    }

    @Test
    fun `BR-SOC-003 two people asking each other at the same time never end with two pending requests`() {
        val ana = registerUser()
        val luis = registerUser()
        val answers = together(listOf({ request(ana, luis) }, { request(luis, ana) }))
        assertTrue(answers.none { it.status >= 500 }, answers.map { it.contentAsString }.toString())
        assertTrue(pendingBetween(ana, luis) + friendships(ana, luis) == 1)
    }

    @Test
    fun `AC-SOC-004-01 a request accepted twice at the same time makes one friendship and no server error`() {
        val ana = registerUser()
        val luis = registerUser()
        val id = json(request(ana, luis)).path("id").asText()
        val answers = together(listOf({ answer(luis, id) }, { answer(luis, id) }))
        assertTrue(answers.none { it.status >= 500 }, answers.map { it.contentAsString }.toString())
        assertTrue(answers.any { it.status in 200..299 })
        assertEquals(1, friendships(ana, luis))
        assertEquals(0, pendingBetween(ana, luis))
    }

    @Test
    fun `ADR-0039 a socket without a valid sign-in is refused`() {
        val headers = WebSocketHttpHeaders().apply { add(FakeTokenVerifier.HEADER, "uid-unknown-" + UUID.randomUUID()) }
        val opened = runCatching { StandardWebSocketClient().execute(Received(), headers, URI("ws://localhost:$port/v1/chat/socket")).get(10, TimeUnit.SECONDS) }
        assertTrue(opened.isFailure || opened.getOrNull()?.isOpen == false)
    }
}
