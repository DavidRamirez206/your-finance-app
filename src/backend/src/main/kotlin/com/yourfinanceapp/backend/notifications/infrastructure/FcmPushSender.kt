package com.yourfinanceapp.backend.notifications.infrastructure

import com.yourfinanceapp.backend.notifications.application.ChatPush
import com.google.firebase.messaging.AndroidConfig
import com.google.firebase.messaging.AndroidNotification
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingException
import com.google.firebase.messaging.MessagingErrorCode
import com.google.firebase.messaging.MulticastMessage
import com.google.firebase.messaging.Notification
import com.yourfinanceapp.backend.common.firebase.FirebaseApps
import com.yourfinanceapp.backend.notifications.application.Push
import com.yourfinanceapp.backend.notifications.application.PushSender
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Component

/** Firebase Cloud Messaging, with the Firebase Admin credentials of the environment. */
@Component
@ConditionalOnProperty(name = ["yfa.push.mode"], havingValue = "fcm", matchIfMissing = true)
class FcmPushSender : PushSender {
    private val log = LoggerFactory.getLogger(javaClass)
    private val messaging: FirebaseMessaging by lazy { FirebaseMessaging.getInstance(FirebaseApps.default()) }

    override fun send(tokens: List<String>, push: Push): Set<String> {
        if (tokens.isEmpty()) return emptySet()
        val message = MulticastMessage.builder()
            .addAllTokens(tokens)
            .setNotification(Notification.builder().setTitle(push.title).setBody(push.body).build())
            .setAndroidConfig(
                // DEC-155: only chat messages travel with high priority.
                AndroidConfig.builder()
                    .setPriority(AndroidConfig.Priority.NORMAL)
                    .setNotification(AndroidNotification.builder().setChannelId(CHANNEL).setTag(push.notificationId).build())
                    .build(),
            )
            .putAllData(
                buildMap {
                    put("notificationId", push.notificationId)
                    put("type", push.type)
                    push.targetType?.let { put("targetType", it) }
                    push.targetId?.let { put("targetId", it) }
                },
            )
            .build()
        return deliver(tokens, message, push.type)
    }

    override fun sendChangeNotice(tokens: List<String>, collapseKey: String): Set<String> {
        if (tokens.isEmpty()) return emptySet()
        // A data message only: the app downloads and shows nothing. Normal priority; after 12 hours the
        // device's safety sync makes it pointless.
        val message = MulticastMessage.builder()
            .addAllTokens(tokens)
            .setAndroidConfig(
                AndroidConfig.builder().setPriority(AndroidConfig.Priority.NORMAL).setCollapseKey(collapseKey).setTtl(CHANGE_NOTICE_TTL_MS).build(),
            )
            .putData("type", CHANGES)
            .build()
        return deliver(tokens, message, CHANGES)
    }

    override fun sendChat(tokens: List<String>, push: ChatPush): Set<String> {
        if (tokens.isEmpty()) return emptySet()
        // A data message: the app shows one notification per chat with the last message and how many are new.
        val message = MulticastMessage.builder()
            .addAllTokens(tokens)
            .setAndroidConfig(AndroidConfig.builder().setPriority(AndroidConfig.Priority.HIGH).setCollapseKey(push.conversationId).build())
            .putAllData(mapOf("type" to CHAT, "conversationId" to push.conversationId, "messageId" to push.messageId, "title" to push.title, "body" to push.body))
            .build()
        return deliver(tokens, message, CHAT)
    }

    private fun deliver(tokens: List<String>, message: MulticastMessage, type: String): Set<String> = try {
        val answer = messaging.sendEachForMulticast(message)
        val gone = answer.responses.withIndex()
            .filter { (_, response) -> !response.isSuccessful && response.exception?.messagingErrorCode in GONE }
            .map { (index, _) -> tokens[index] }
            .toSet()
        // Never the tokens, nor the texts: they may carry amounts.
        log.info("push sent type={} devices={} delivered={} gone={}", type, tokens.size, answer.successCount, gone.size)
        gone
    } catch (e: FirebaseMessagingException) {
        log.warn("push failed type={} code={}", type, e.messagingErrorCode)
        emptySet()
    }

    companion object {
        /** Notification channel the app creates on the device. */
        const val CHANNEL = "notifications"

        /** The `type` of a change notice, as the app reads it. */
        const val CHANGES = "changes"

        /** The `type` of a chat message push. */
        const val CHAT = "chat"
        private const val CHANGE_NOTICE_TTL_MS = 12L * 60 * 60 * 1000
        private val GONE = setOf(MessagingErrorCode.UNREGISTERED, MessagingErrorCode.INVALID_ARGUMENT)
    }
}
