package com.yourfinanceapp.backend.notifications

import com.google.firebase.ErrorCode
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.MessagingErrorCode
import com.yourfinanceapp.backend.notifications.application.Push
import com.yourfinanceapp.backend.notifications.infrastructure.FcmPushSender
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What a push carries and when a phone is forgotten (ADR-0012, ADR-0044). */
class FcmPushSenderTest {
    @Test
    fun `ADR-0044 the texts travel as data, with what they lead to and what can be answered`() {
        val push = Push("n1", "planned_payments", "Rent is due today", "$ 1.500.000 · Do not let it slip today", "occurrence", "o1", "pay,skip")
        assertEquals(
            mapOf(
                "notificationId" to "n1", "type" to "planned_payments", "title" to "Rent is due today", "body" to "$ 1.500.000 · Do not let it slip today",
                "targetType" to "occurrence", "targetId" to "o1", "answers" to "pay,skip",
            ),
            FcmPushSender.dataOf(push),
        )
        assertEquals(setOf("notificationId", "type", "title", "body"), FcmPushSender.dataOf(Push("n1", "usage_reminder", "Title", "Body", null, null)).keys)
    }

    @Test
    fun `ADR-0012 only a token that is of no use is forgotten, never the phone of a refused message`() {
        assertTrue(FcmPushSender.isGone(MessagingErrorCode.UNREGISTERED, "Requested entity was not found."))
        assertTrue(FcmPushSender.isGone(MessagingErrorCode.SENDER_ID_MISMATCH, "SenderId mismatch"))
        assertTrue(FcmPushSender.isGone(MessagingErrorCode.INVALID_ARGUMENT, "The registration token is not a valid FCM registration token"))
        assertFalse(FcmPushSender.isGone(MessagingErrorCode.INVALID_ARGUMENT, "Invalid value at 'message.android.ttl'"))
        assertFalse(FcmPushSender.isGone(MessagingErrorCode.INVALID_ARGUMENT, null))
        for (code in listOf(MessagingErrorCode.UNAVAILABLE, MessagingErrorCode.INTERNAL, MessagingErrorCode.QUOTA_EXCEEDED, null)) assertFalse(FcmPushSender.isGone(code, "registration token"))
    }

    @Test
    fun `NFR-OBS-001 a message that did not arrive leaves its reason in the log, and nothing of the phone nor its text`() {
        assertEquals(
            mapOf("QUOTA_EXCEEDED" to 2, "UNAUTHENTICATED" to 1),
            FcmPushSender.reasonsOf(listOf(MessagingErrorCode.QUOTA_EXCEEDED to ErrorCode.RESOURCE_EXHAUSTED, null to ErrorCode.UNAUTHENTICATED, MessagingErrorCode.QUOTA_EXCEEDED to ErrorCode.RESOURCE_EXHAUSTED)),
        )
    }

    @Test
    fun `FR-NOT-004 without the credentials of the push service nothing else fails, and the next push tries again`() {
        var asked = 0
        val sender = object : FcmPushSender() {
            override fun service(): FirebaseMessaging { asked++; throw IOException("no credentials") }
        }
        assertEquals(emptySet(), sender.send(listOf("token"), Push("n1", "usage_reminder", "Title", "Body", null, null)))
        assertEquals(emptySet(), sender.sendChangeNotice(listOf("token"), "ana"))
        assertEquals(2, asked)
    }
}
