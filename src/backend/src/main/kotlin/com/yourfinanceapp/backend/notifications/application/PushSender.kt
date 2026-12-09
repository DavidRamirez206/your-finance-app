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

/**
 * A chat message for the participants without that chat open (FR-CHT-006, DEC-156): a high-priority data
 * message; pushes of one chat replace each other ([conversationId] is the collapse key).
 */
data class ChatPush(
    val conversationId: String,
    val messageId: String,
    /** The author's name, or the group chat's name with the author's. */
    val title: String,
    val body: String,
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

    /** The only high-priority push (DEC-155): a chat message. Returns the tokens that no longer exist. */
    fun sendChat(tokens: List<String>, push: ChatPush): Set<String>
}
