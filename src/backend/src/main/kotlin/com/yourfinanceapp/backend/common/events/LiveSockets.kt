package com.yourfinanceapp.backend.common.events

import com.yourfinanceapp.backend.common.security.CurrentUser
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Configuration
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
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator
import org.springframework.web.socket.handler.TextWebSocketHandler
import org.springframework.web.socket.server.HandshakeInterceptor

/**
 * The live sockets this instance holds (ADR-0039): one per device with the app in the foreground. They only
 * carry notices that something changed; what changed is always downloaded through the change feed. What a
 * device sends (a `ping` every 30 seconds) only keeps the connection open.
 */
@Component
class LiveSockets : TextWebSocketHandler(), LiveChanges {
    private val log = LoggerFactory.getLogger(javaClass)

    private class Open(val session: WebSocketSession, val userId: UUID)

    private val open = ConcurrentHashMap<String, Open>()

    override fun afterConnectionEstablished(session: WebSocketSession) {
        // A device that stopped reading never holds back who made the change: its socket is closed instead.
        val safe = ConcurrentWebSocketSessionDecorator(session, SEND_LIMIT_MS, BUFFER_LIMIT_BYTES)
        open[session.id] = Open(safe, session.attributes[CurrentUser.ATTRIBUTE] as UUID)
    }

    override fun afterConnectionClosed(session: WebSocketSession, status: CloseStatus) {
        open.remove(session.id)
    }

    /** The open sockets of [users] are told to download; the message carries no data. */
    override fun changed(users: Collection<UUID>) {
        val wanted = users.toSet()
        for (target in open.values.filter { it.userId in wanted }) {
            try {
                if (target.session.isOpen) target.session.sendMessage(CHANGES)
            } catch (e: Exception) {
                log.warn("live notice not sent error={}", e.javaClass.simpleName)
            }
        }
    }

    private companion object {
        const val SEND_LIMIT_MS = 5_000
        const val BUFFER_LIMIT_BYTES = 16 * 1024
        val CHANGES = TextMessage("""{"type":"changes"}""")
    }
}

/** The live socket, signed in like any request (the token in the `Authorization` header). */
@Configuration
@EnableWebSocket
class LiveSocketConfig(private val sockets: LiveSockets) : WebSocketConfigurer {
    override fun registerWebSocketHandlers(registry: WebSocketHandlerRegistry) {
        registry.addHandler(sockets, PATH).addInterceptors(SignedIn)
    }

    /** The authentication filter already resolved the user; the socket keeps the id. */
    private object SignedIn : HandshakeInterceptor {
        private val log = LoggerFactory.getLogger(LiveSockets::class.java)

        override fun beforeHandshake(request: ServerHttpRequest, response: ServerHttpResponse, wsHandler: WebSocketHandler, attributes: MutableMap<String, Any>): Boolean {
            val asked = (request as ServletServerHttpRequest).servletRequest
            // A proxy on the way took the upgrade out: which headers arrived tells which one. Their names only, never what they say.
            if (asked.getHeader("Upgrade") == null) log.warn("live socket without upgrade protocol={} headers={}", asked.protocol, asked.headerNames.toList().map(String::lowercase).sorted())
            attributes[CurrentUser.ATTRIBUTE] = CurrentUser.of(asked)
            return true
        }

        override fun afterHandshake(request: ServerHttpRequest, response: ServerHttpResponse, wsHandler: WebSocketHandler, exception: Exception?) = Unit
    }

    companion object {
        /** The path of the first published app; it stays so every installed version keeps its live notices. */
        const val PATH = "/v1/chat/socket"
    }
}
