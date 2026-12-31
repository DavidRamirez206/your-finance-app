package com.yourfinanceapp.backend.common.commands

import java.util.UUID

/**
 * The command being applied on this thread, with what its commit triggers. A notification it causes is named after it,
 * so the phone that sent it, which may have told the same thing already, recognises it (BR-NOT-010).
 */
object CurrentCommand {
    private val current = ThreadLocal<UUID>()

    /** Null outside a command: a scheduled job, or another user's change. */
    val id: UUID? get() = current.get()

    fun <T> during(commandId: UUID, block: () -> T): T {
        current.set(commandId)
        try {
            return block()
        } finally {
            current.remove()
        }
    }
}
