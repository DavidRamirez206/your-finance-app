package com.yourfinanceapp.backend.notifications.application

/** One push: the inbox entry it announces and the texts already written in the user's language. */
data class Push(
    val notificationId: String,
    val type: String,
    val title: String,
    val body: String,
    val targetType: String?,
    val targetId: String?,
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
