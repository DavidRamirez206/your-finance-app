package com.yourfinanceapp.backend.support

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

    val sent = CopyOnWriteArrayList<Sent>()
    val gone = mutableSetOf<String>()

    fun reset() {
        sent.clear()
        gone.clear()
    }

    /** What the devices holding [token] received. */
    fun receivedBy(token: String): List<Push> = sent.filter { token in it.tokens }.map { it.push }

    override fun send(tokens: List<String>, push: Push): Set<String> {
        sent += Sent(tokens, push)
        return tokens.filter { it in gone }.toSet()
    }
}
