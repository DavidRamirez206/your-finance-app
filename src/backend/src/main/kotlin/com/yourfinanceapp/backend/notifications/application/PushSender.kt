package com.yourfinanceapp.backend.notifications.application

import java.time.Instant

/** One push: the inbox entry it announces and the texts already written in the user's language. */
data class Push(
    val notificationId: String,
    val type: String,
    val title: String,
    val body: String,
    val targetType: String?,
    val targetId: String?,
    /** BR-NOT-009: what the user can answer from the notification itself, as the app reads it; null for nothing. */
    val answers: String? = null,
    /** After it the push tells nothing ("due today"): the push service drops it if the phone was not reached. */
    val expiresAt: Instant? = null,
)

/** Sends pushes to devices (ADR-0012). */
interface PushSender {
    /** Sends [push] to every token; returns the tokens the push service says no longer exist. */
    fun send(tokens: List<String>, push: Push): Set<String>

    /**
     * Tells the devices of one user to download, without any text (ADR-0029, BR-NOT-008); messages with the
     * same [collapseKey] replace each other while waiting. Returns the tokens that no longer exist.
     */
    fun sendChangeNotice(tokens: List<String>, collapseKey: String): Set<String>
}
