package com.yourfinanceapp.backend.notifications.infrastructure

import com.google.firebase.ErrorCode
import com.google.firebase.messaging.AndroidConfig
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingException
import com.google.firebase.messaging.MessagingErrorCode
import com.google.firebase.messaging.MulticastMessage
import com.yourfinanceapp.backend.common.firebase.FirebaseApps
import com.yourfinanceapp.backend.notifications.application.Push
import com.yourfinanceapp.backend.notifications.application.PushSender
import java.io.IOException
import java.time.Duration
import java.time.Instant
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Component

/** Firebase Cloud Messaging, with the Firebase Admin credentials of the environment. */
@Component
@ConditionalOnProperty(name = ["yfa.push.mode"], havingValue = "fcm", matchIfMissing = true)
class FcmPushSender : PushSender {
    private val log = LoggerFactory.getLogger(javaClass)
    private val messaging: FirebaseMessaging by lazy(::service)

    /** The push service, with the credentials of the environment: it fails while they cannot be read. */
    protected fun service(): FirebaseMessaging = FirebaseMessaging.getInstance(FirebaseApps.default())

    /**
     * ADR-0044: the texts travel as data and the app shows them, because only the app knows whether it already told the
     * same thing on its own, and only it can put answers on a notification (BR-NOT-009). High priority, which the service
     * allows for what is always shown: otherwise a sleeping phone would get it late.
     */
    override fun send(tokens: List<String>, push: Push): Set<String> {
        if (tokens.isEmpty()) return emptySet()
        val android = AndroidConfig.builder().setPriority(AndroidConfig.Priority.HIGH)
        push.expiresAt?.let { android.setTtl(Duration.between(Instant.now(), it).toMillis().coerceIn(MIN_TTL_MS, MAX_TTL_MS)) }
        val message = MulticastMessage.builder().addAllTokens(tokens).setAndroidConfig(android.build()).putAllData(dataOf(push)).build()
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

    private fun deliver(tokens: List<String>, message: MulticastMessage, type: String): Set<String> = try {
        val answer = messaging.sendEachForMulticast(message)
        val gone = answer.responses.withIndex()
            .filter { (_, response) -> !response.isSuccessful && response.exception?.let { isGone(it.messagingErrorCode, it.message) } == true }
            .map { (index, _) -> tokens[index] }
            .toSet()
        // Never the tokens, nor the texts: they may carry amounts.
        log.info("push sent type={} devices={} delivered={} gone={}", type, tokens.size, answer.successCount, gone.size)
        // What is neither delivered nor gone did not reach a phone that waits for it: without its reason nobody would know.
        val refused = answer.responses.mapNotNull { it.exception }.filterNot { isGone(it.messagingErrorCode, it.message) }
        if (refused.isNotEmpty()) log.warn("push refused type={} reasons={}", type, reasonsOf(refused.map { it.messagingErrorCode to it.errorCode }))
        gone
    } catch (e: FirebaseMessagingException) {
        log.warn("push failed type={} reasons={}", type, reasonsOf(listOf(e.messagingErrorCode to e.errorCode)))
        emptySet()
    } catch (e: IOException) {
        // What is told was already written, and the next push tries again.
        log.error("push failed type={} reasons=credentials error={}", type, e.javaClass.simpleName)
        emptySet()
    }

    companion object {
        /** The `type` of a change notice, as the app reads it. */
        const val CHANGES = "changes"
        private const val CHANGE_NOTICE_TTL_MS = 12L * 60 * 60 * 1000

        private const val MIN_TTL_MS = 60_000L

        /** The longest the push service keeps a message for a phone it cannot reach. */
        private const val MAX_TTL_MS = 28L * 24 * 60 * 60 * 1000

        /** What the app reads of a push. */
        fun dataOf(push: Push): Map<String, String> = buildMap {
            put("notificationId", push.notificationId)
            put("type", push.type)
            put("title", push.title)
            put("body", push.body)
            push.targetType?.let { put("targetType", it) }
            push.targetId?.let { put("targetId", it) }
            push.answers?.let { put("answers", it) }
        }

        /** How many failed for each reason, as the service names it: the one of messages or, without it, the general one. */
        fun reasonsOf(failures: List<Pair<MessagingErrorCode?, ErrorCode>>): Map<String, Int> =
            failures.groupingBy { (ofMessage, general) -> (ofMessage ?: general).name }.eachCount().toSortedMap()

        /**
         * Whether the token is of no use any more. The service also answers "invalid argument" to a message it does not
         * accept, which says nothing against the token: forgetting it would silence that phone.
         */
        fun isGone(code: MessagingErrorCode?, message: String?): Boolean = when (code) {
            MessagingErrorCode.UNREGISTERED, MessagingErrorCode.SENDER_ID_MISMATCH -> true
            MessagingErrorCode.INVALID_ARGUMENT -> message.orEmpty().contains("registration token", ignoreCase = true)
            else -> false
        }
    }
}
