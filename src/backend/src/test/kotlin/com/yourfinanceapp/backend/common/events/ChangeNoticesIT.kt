package com.yourfinanceapp.backend.common.events

import com.yourfinanceapp.backend.common.security.CurrentUser
import com.yourfinanceapp.backend.common.security.FakeTokenVerifier
import com.yourfinanceapp.backend.settings.infrastructure.ProfileDeleted
import com.yourfinanceapp.backend.support.FakePushSender
import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestUser
import java.time.Instant
import java.util.UUID
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.ApplicationEventPublisher
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.web.socket.CloseStatus

/** ADR-0029, FR-XCT-012, BR-NOT-008: after a change commits, the other users' devices are told to download. */
class ChangeNoticesIT : IntegrationTest() {
    @Autowired private lateinit var push: FakePushSender
    @Autowired private lateinit var events: ApplicationEventPublisher

    @BeforeTest
    fun clean() = push.reset()

    private fun call(user: TestUser, request: MockHttpServletRequestBuilder, body: Any? = null): Int {
        request.header(FakeTokenVerifier.HEADER, user.firebaseUid)
        if (body != null) request.contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(body))
        return mockMvc.perform(request).andReturn().response.status
    }

    /** A user with one device whose push token is returned. */
    private fun withDevice(): Pair<TestUser, String> {
        val user = registerUser()
        val token = "token-" + UUID.randomUUID()
        assertEquals(204, call(user, post("/v1/devices"), mapOf("id" to UUID.randomUUID(), "pushToken" to token, "timeZone" to "America/Bogota")))
        return user to token
    }

    private fun sendRequest(from: TestUser, to: TestUser): String = mapper.readTree(
        mockMvc.perform(
            post("/v1/friend-requests").header(FakeTokenVerifier.HEADER, from.firebaseUid).contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(mapOf("userId" to to.id))),
        ).andReturn().response.contentAsString,
    ).path("id").asText()

    private fun inbox(user: TestUser): Int = asUser(user) { it.sql("select count(*) from app.notification").query(Int::class.java).single() }

    @Test
    fun `BR-NOT-008 the receiver of a friend request is told to download, the sender is not`() {
        val (ana, anaToken) = withDevice()
        val (luis, luisToken) = withDevice()
        sendRequest(ana, luis)
        assertEquals(1, push.noticesTo(luisToken))
        assertEquals(0, push.noticesTo(anaToken))
        // One collapse key per user: a burst for Luis arrives as one message.
        assertEquals(luis.id.toString(), push.notices.single().collapseKey)
    }

    @Test
    fun `BR-NOT-008 a change notice is not a notification and no preference stops it`() {
        val (ana, _) = withDevice()
        val (luis, luisToken) = withDevice()
        val everyType = listOf("usage_reminder", "weekly_summary", "accounts", "unsynced", "budgets", "planned_payments", "debts", "goals", "sharing", "joint_account_activity", "friends", "warranties")
        assertEquals("accepted", command(luis, "UpdateNotificationPreferences", mapOf("preferences" to everyType.associateWith { false })).outcome)
        sendRequest(ana, luis)
        assertEquals(1, push.noticesTo(luisToken))
        assertEquals(emptyList(), push.receivedBy(luisToken))
        assertEquals(0, inbox(luis))
    }

    @Test
    fun `FR-XCT-012 every social change reaches the other user, unblocking changes nothing for them`() {
        val (ana, anaToken) = withDevice()
        val (luis, luisToken) = withDevice()
        // Declined: the sender's request closes, without a notification.
        val declined = sendRequest(ana, luis)
        assertEquals(204, call(luis, post("/v1/friend-requests/$declined/answer"), mapOf("accept" to false)))
        assertEquals(1, push.noticesTo(anaToken))
        assertEquals(0, inbox(ana))
        // Cancelled: it leaves the receiver's list.
        val (marta, martaToken) = withDevice()
        val cancelled = sendRequest(ana, marta)
        assertEquals(204, call(ana, delete("/v1/friend-requests/$cancelled")))
        assertEquals(2, push.noticesTo(martaToken))
        // Unfriended and blocked.
        befriend(ana, marta)
        val beforeUnfriend = push.noticesTo(martaToken)
        assertEquals(204, call(ana, delete("/v1/friends/${marta.id}")))
        assertEquals(beforeUnfriend + 1, push.noticesTo(martaToken))
        val beforeBlock = push.noticesTo(luisToken)
        assertEquals(204, call(ana, put("/v1/blocks/${luis.id}")))
        assertEquals(beforeBlock + 1, push.noticesTo(luisToken))
        assertEquals(204, call(ana, delete("/v1/blocks/${luis.id}")))
        assertEquals(beforeBlock + 1, push.noticesTo(luisToken))
    }

    @Test
    fun `BR-SOC-002 a new name reaches friends, a new country reaches nobody`() {
        val (ana, _) = withDevice()
        val (luis, luisToken) = withDevice()
        befriend(ana, luis)
        val before = push.noticesTo(luisToken)
        assertEquals("accepted", command(ana, "UpdateProfile", mapOf("country" to "MX")).outcome)
        assertEquals(before, push.noticesTo(luisToken))
        assertEquals("accepted", command(ana, "UpdateProfile", mapOf("firstName" to "Anita")).outcome)
        assertEquals(before + 1, push.noticesTo(luisToken))
    }

    @Test
    fun `BR-SET-007 a deleted profile reaches its friends`() {
        val (ana, _) = withDevice()
        val (luis, luisToken) = withDevice()
        befriend(ana, luis)
        val before = push.noticesTo(luisToken)
        val status = mockMvc.perform(
            post("/v1/account-deletion").header(FakeTokenVerifier.HEADER, ana.firebaseUid)
                .header(FakeTokenVerifier.SIGNED_IN_AT_HEADER, Instant.now().minusSeconds(60).toString())
                .contentType(MediaType.APPLICATION_JSON).content("""{"scope":"profile"}"""),
        ).andReturn().response.status
        assertEquals(204, status)
        assertEquals(before + 1, push.noticesTo(luisToken))
    }

    @Test
    fun `ADR-0029 nothing is announced for a change that rolled back`() {
        val (ana, _) = withDevice()
        val (luis, luisToken) = withDevice()
        runCatching {
            userTransaction.run(ana.id) { _ ->
                events.publishEvent(ProfileDeleted(setOf(luis.id)))
                error("rolled back")
            }
        }
        assertEquals(0, push.noticesTo(luisToken))
        userTransaction.run(ana.id) { _ -> events.publishEvent(ProfileDeleted(setOf(luis.id))) }
        assertEquals(1, push.noticesTo(luisToken))
    }

    @Test
    fun `ADR-0012 a token the push service no longer knows is forgotten`() {
        val (ana, _) = withDevice()
        val (luis, luisToken) = withDevice()
        push.gone += luisToken
        sendRequest(ana, luis)
        assertTrue(asUser(luis) { it.sql("select count(*) from app.device where push_token is not null").query(Int::class.java).single() } == 0)
    }

    /** A socket of this instance that keeps what it is sent. */
    private fun socket(sent: MutableList<String>, user: TestUser): org.springframework.web.socket.WebSocketSession {
        val id = UUID.randomUUID().toString()
        return java.lang.reflect.Proxy.newProxyInstance(javaClass.classLoader, arrayOf(org.springframework.web.socket.WebSocketSession::class.java)) { _, method, args ->
            when (method.name) {
                "getId" -> id
                "isOpen" -> true
                "getAttributes" -> mutableMapOf<String, Any>(CurrentUser.ATTRIBUTE to user.id)
                "sendMessage" -> { sent += (args[0] as org.springframework.web.socket.TextMessage).payload; null }
                "hashCode" -> id.hashCode()
                "equals" -> args[0] === this
                else -> null
            }
        } as org.springframework.web.socket.WebSocketSession
    }

    @Autowired private lateinit var sockets: LiveSockets

    @Test
    fun `ADR-0039 an open app hears at once that a friend request arrived, the sender's app does not`() {
        val ana = registerUser()
        val luis = registerUser()
        val toAna = mutableListOf<String>()
        val toLuis = mutableListOf<String>()
        val anaSocket = socket(toAna, ana)
        val luisSocket = socket(toLuis, luis)
        sockets.afterConnectionEstablished(anaSocket)
        sockets.afterConnectionEstablished(luisSocket)
        try {
            sendRequest(ana, luis)
            assertEquals(listOf("""{"type":"changes"}"""), toLuis)
            assertTrue(toAna.isEmpty())
        } finally {
            sockets.afterConnectionClosed(anaSocket, CloseStatus.NORMAL)
            sockets.afterConnectionClosed(luisSocket, CloseStatus.NORMAL)
        }
    }
}
