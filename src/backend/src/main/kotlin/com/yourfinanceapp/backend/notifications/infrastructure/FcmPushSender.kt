package com.yourfinanceapp.backend.notifications.infrastructure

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
                AndroidConfig.builder()
                    .setPriority(AndroidConfig.Priority.HIGH)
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
        return try {
            val answer = messaging.sendEachForMulticast(message)
            val gone = answer.responses.withIndex()
                .filter { (_, response) -> !response.isSuccessful && response.exception?.messagingErrorCode in GONE }
                .map { (index, _) -> tokens[index] }
                .toSet()
            // Never the tokens, nor the texts: they may carry amounts.
            log.info("push sent type={} devices={} delivered={} gone={}", push.type, tokens.size, answer.successCount, gone.size)
            gone
        } catch (e: FirebaseMessagingException) {
            log.warn("push failed type={} code={}", push.type, e.messagingErrorCode)
            emptySet()
        }
    }

    companion object {
        /** Notification channel the app creates on the device. */
        const val CHANNEL = "notifications"
        private val GONE = setOf(MessagingErrorCode.UNREGISTERED, MessagingErrorCode.INVALID_ARGUMENT)
    }
}
