package com.yourfinanceapp.backend.common.commands

import com.fasterxml.jackson.core.JsonProcessingException
import com.fasterxml.jackson.databind.ObjectMapper
import java.util.UUID

/** Reading a command's payload: anything that does not map to [type] is a bad request, never a server error. */
fun <T> ObjectMapper.payloadOf(context: CommandContext, type: Class<T>): T =
    try {
        treeToValue(context.request.payload, type)
    } catch (e: JsonProcessingException) {
        throw MalformedPayload(e)
    }

/** The id named by [field] of the payload, when it is one: the shared thing whose lock a command takes (ADR-0030). */
fun CommandRequest.idIn(field: String): Collection<UUID> =
    runCatching { UUID.fromString(payload.path(field).asText()) }.getOrNull()?.let(::listOf).orEmpty()
