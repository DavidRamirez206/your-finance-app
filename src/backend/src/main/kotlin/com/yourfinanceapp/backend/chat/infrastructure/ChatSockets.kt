package com.yourfinanceapp.backend.chat.infrastructure

import com.fasterxml.jackson.databind.ObjectMapper
import com.yourfinanceapp.backend.common.db.SystemDatabase
import com.yourfinanceapp.backend.common.events.LiveChanges
import com.yourfinanceapp.backend.common.security.CurrentUser
import jakarta.annotation.PreDestroy
import java.sql.Connection
import java.sql.DriverManager
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import org.postgresql.PGConnection
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.annotation.Configuration
import org.springframework.context.event.EventListener
import org.springframework.http.server.ServerHttpRequest
import org.springframework.http.server.ServerHttpResponse
import org.springframework.http.server.ServletServerHttpRequest
import org.springframework.stereotype.Component
import org.springframework.web.socket.CloseStatus
import org.springframework.web.socket.TextMessage
import org.springframework.web.socket.WebSocketHandler
import org.springframework.web.socket.WebSocketSession
import org.springframework.web.socket.config.annotation.EnableWebSocket
import org.springframework.web.socket.config.annotation.WebSocketConfigurer
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry
import org.springframework.web.socket.handler.TextWebSocketHandler
import org.springframework.web.socket.server.HandshakeInterceptor

/**
 * The sockets this instance holds (ADR-0028): one per device with a chat on screen, which tells the server
 * the chat it shows. That chat's messages go to it live; the presence row lets every instance know not to
 * push them.
 */
@Component
class ChatSockets(
    private val system: SystemDatabase,
    private val mapper: ObjectMapper,
    /** Stable across restarts of the same instance, so it can clean what it left behind (DEC-157). */
    @Value("\${yfa.chat.instance-id:\${HOSTNAME:local}}") val instanceId: String,
) : LiveChanges {
    private val log = LoggerFactory.getLogger(javaClass)

    /** DEC-157: on start, the presence this instance left when it stopped without closing its sockets. */
    @EventListener(ApplicationReadyEvent::class)
    fun started() {
        system.run { db -> db.sql("delete from app.chat_presence where instance_id = ?").param(instanceId).update() }
    }

    private class Open(val session: WebSocketSession, val userId: UUID, @Volatile var conversationId: UUID? = null)

    private val open = ConcurrentHashMap<String, Open>()

    fun connected(session: WebSocketSession, userId: UUID) {
        open[session.id] = Open(session, userId)
    }

    /** The device shows [conversationId]; refused when the user does not see that chat. */
    fun show(session: WebSocketSession, conversationId: UUID): Boolean {
        val entry = open[session.id] ?: return false
        val sees = system.run { db -> db.sql("select app.sees_conversation(?, ?)").params(entry.userId, conversationId).query(Boolean::class.java).single() }
        if (!sees) return false
        hide(session)
        entry.conversationId = conversationId
        refresh(entry)
        return true
    }

    /** Keeps the presence of the chat on screen fresh (the device repeats it every minute). */
    fun ping(session: WebSocketSession) {
        open[session.id]?.takeIf { it.conversationId != null }?.let(::refresh)
    }

    fun hide(session: WebSocketSession) {
        val entry = open[session.id] ?: return
        val conversation = entry.conversationId ?: return
        entry.conversationId = null
        system.run { db ->
            db.sql("delete from app.chat_presence where user_id = ? and conversation_id = ? and instance_id = ?").params(entry.userId, conversation, instanceId).update()
        }
    }

    fun disconnected(session: WebSocketSession) {
        hide(session)
        open.remove(session.id)
    }

    private fun refresh(entry: Open) {
        system.run { db ->
            db.sql(
                """
                insert into app.chat_presence (user_id, conversation_id, instance_id, seen_at) values (?, ?, ?, now())
                on conflict (user_id, conversation_id, instance_id) do update set seen_at = now()
                """,
            ).params(entry.userId, entry.conversationId, instanceId).update()
        }
    }

    /** ADR-0039: the open sockets of [users] are told to download; the message carries no data. */
    override fun changed(users: Collection<UUID>) {
        val wanted = users.toSet()
        for (target in open.values.filter { it.userId in wanted }) send(target, CHANGES)
    }

    private fun send(target: Open, text: TextMessage) {
        try {
            synchronized(target.session) { if (target.session.isOpen) target.session.sendMessage(text) }
        } catch (e: Exception) {
            log.warn("chat socket write failed error={}", e.javaClass.simpleName)
        }
    }

    /** A stored message, read again after its NOTIFY, to the sockets showing its chat. */
    fun deliver(conversationId: UUID, messageId: UUID) {
        val targets = open.values.filter { it.conversationId == conversationId }
        if (targets.isEmpty()) return
        val row = system.run { db ->
            db.sql(
                """
                select id, conversation_id, author_id, author_name, kind, case when deleted then null else body end as body, event, amount_minor,
                  trim(currency) as currency, received_at, position, edited, deleted
                from app.chat_message where id = ?
                """,
            ).param(messageId).query { rs, _ ->
                mapOf(
                    "id" to rs.getString("id"), "conversation_id" to rs.getString("conversation_id"), "author_id" to rs.getString("author_id"),
                    "author_name" to rs.getString("author_name"), "kind" to rs.getString("kind"), "body" to rs.getString("body"),
                    "event" to rs.getString("event"), "amount_minor" to rs.getObject("amount_minor"), "currency" to rs.getString("currency"),
                    "received_at" to rs.getTimestamp("received_at").toInstant().toString(), "position" to rs.getLong("position"),
                    "edited" to rs.getBoolean("edited"), "deleted" to rs.getBoolean("deleted"),
                )
            }.list().firstOrNull()
        } ?: return
        val text = TextMessage(mapper.writeValueAsString(mapOf("type" to "message", "message" to row)))
        for (target in targets) send(target, text)
    }

    @PreDestroy
    fun close() {
        runCatching { system.run { db -> db.sql("delete from app.chat_presence where instance_id = ?").param(instanceId).update() } }
    }

    private companion object {
        val CHANGES = TextMessage("""{"type":"changes"}""")
    }
}

/** ADR-0028: one connection per instance runs `LISTEN chat`; each notification carries `<chat id>:<message id>`. */
@Component
class ChatListener(
    private val sockets: ChatSockets,
    @Value("\${spring.datasource.url}") private val url: String,
    @Value("\${yfa.system-db.username}") private val username: String,
    @Value("\${yfa.system-db.password}") private val password: String,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Volatile private var running = true
    private var thread: Thread? = null

    @EventListener(ApplicationReadyEvent::class)
    fun start() {
        thread = Thread(::loop, "chat-listener").apply { isDaemon = true; start() }
    }

    private fun loop() {
        var backoff = 1_000L
        while (running) {
            try {
                DriverManager.getConnection(url, username, password).use { connection ->
                    connection.createStatement().use { it.execute("LISTEN chat") }
                    backoff = 1_000L
                    listen(connection)
                }
            } catch (e: Exception) {
                log.warn("chat listener reconnecting error={} cause={}", e.javaClass.simpleName, e.message?.take(200))
                // stop() interrupts this wait; the loop then sees it is no longer running.
                runCatching { Thread.sleep(backoff) }
                backoff = minOf(backoff * 2, 60_000L)
            }
        }
    }

    private fun listen(connection: Connection) {
        val pg = connection.unwrap(PGConnection::class.java)
        while (running) {
            val notifications = pg.getNotifications(10_000) ?: continue
            for (notification in notifications) {
                val (conversation, message) = notification.parameter.split(':').takeIf { it.size == 2 } ?: continue
                try {
                    sockets.deliver(UUID.fromString(conversation), UUID.fromString(message))
                } catch (e: RuntimeException) {
                    log.warn("chat delivery failed error={}", e.javaClass.simpleName)
                }
            }
        }
    }

    @PreDestroy
    fun stop() {
        running = false
        thread?.interrupt()
    }
}

/** `wss://…/v1/chat/socket`, signed in like any request (the token in the `Authorization` header). */
@Component
class ChatSocketHandler(private val sockets: ChatSockets, private val mapper: ObjectMapper) : TextWebSocketHandler() {
    override fun afterConnectionEstablished(session: WebSocketSession) {
        sockets.connected(session, session.attributes[CurrentUser.ATTRIBUTE] as UUID)
    }

    override fun handleTextMessage(session: WebSocketSession, message: TextMessage) {
        val json = runCatching { mapper.readTree(message.payload) }.getOrNull() ?: return
        val type = json.path("type").asText()
        when {
            type == "show" -> {
                val id = runCatching { UUID.fromString(json.path("conversationId").asText()) }.getOrNull()
                val shown = id != null && sockets.show(session, id)
                if (!shown) synchronized(session) { session.sendMessage(TextMessage("""{"type":"refused","ruleId":"BR-CHT-004"}""")) }
            }
            type == "hide" -> sockets.hide(session)
            type == "ping" -> sockets.ping(session)
        }
    }

    override fun afterConnectionClosed(session: WebSocketSession, status: CloseStatus) = sockets.disconnected(session)
}

@Configuration
@EnableWebSocket
class ChatSocketConfig(private val handler: ChatSocketHandler) : WebSocketConfigurer {
    override fun registerWebSocketHandlers(registry: WebSocketHandlerRegistry) {
        registry.addHandler(handler, PATH).addInterceptors(SignedIn)
    }

    /** The authentication filter already resolved the user; the socket keeps the id. */
    private object SignedIn : HandshakeInterceptor {
        override fun beforeHandshake(request: ServerHttpRequest, response: ServerHttpResponse, wsHandler: WebSocketHandler, attributes: MutableMap<String, Any>): Boolean {
            attributes[CurrentUser.ATTRIBUTE] = CurrentUser.of((request as ServletServerHttpRequest).servletRequest)
            return true
        }

        override fun afterHandshake(request: ServerHttpRequest, response: ServerHttpResponse, wsHandler: WebSocketHandler, exception: Exception?) = Unit
    }

    companion object {
        const val PATH = "/v1/chat/socket"
    }
}
