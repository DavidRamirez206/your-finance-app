package com.yourfinanceapp.backend.support

import com.yourfinanceapp.backend.notifications.application.ChatPush
import com.yourfinanceapp.backend.notifications.application.Push
import com.yourfinanceapp.backend.notifications.application.PushSender
import java.util.concurrent.CopyOnWriteArrayList
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Component

/** Stands in for Firebase Cloud Messaging in tests: records every push and answers with the tokens marked gone. */
@Component
@ConditionalOnProperty(name = ["yfa.push.mode"], havingValue = "fake")
class FakePushSender : PushSender {
    data class Sent(val tokens: List<String>, val push: Push)

    /** A change notice: a data message without text, collapsed by [collapseKey] (ADR-0029). */
    data class Notice(val tokens: List<String>, val collapseKey: String)

    val sent = CopyOnWriteArrayList<Sent>()
    val notices = CopyOnWriteArrayList<Notice>()
    val chats = CopyOnWriteArrayList<Pair<List<String>, ChatPush>>()
    val gone = mutableSetOf<String>()

    fun reset() {
        sent.clear()
        notices.clear()
        chats.clear()
        gone.clear()
    }

    /** How many change notices the devices holding [token] received. */
    fun noticesTo(token: String): Int = notices.count { token in it.tokens }

    /** What the devices holding [token] received. */
    fun receivedBy(token: String): List<Push> = sent.filter { token in it.tokens }.map { it.push }

    override fun send(tokens: List<String>, push: Push): Set<String> {
        sent += Sent(tokens, push)
        return tokens.filter { it in gone }.toSet()
    }

    /** The chat pushes the devices holding [token] received. */
    fun chatsTo(token: String): List<ChatPush> = chats.filter { token in it.first }.map { it.second }

    override fun sendChat(tokens: List<String>, push: ChatPush): Set<String> {
        chats += tokens to push
        return tokens.filter { it in gone }.toSet()
    }

    override fun sendChangeNotice(tokens: List<String>, collapseKey: String): Set<String> {
        notices += Notice(tokens, collapseKey)
        return tokens.filter { it in gone }.toSet()
    }
}
