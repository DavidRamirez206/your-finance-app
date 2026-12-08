package com.yourfinanceapp.backend.common.commands

import com.yourfinanceapp.backend.common.security.CurrentUser
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

@RestController
class CommandController(private val processor: CommandProcessor) {

    /** `200 accepted` or `422 rejected` with the rule id; a retry of the same command gets the same answer. */
    @PostMapping("/v1/commands")
    fun post(@RequestBody command: CommandRequest, request: HttpServletRequest): ResponseEntity<CommandResponse> {
        val response = processor.process(CurrentUser.of(request), command)
        val status = if (response.outcome == CommandResponse.ACCEPTED) HttpStatus.OK else HttpStatus.UNPROCESSABLE_ENTITY
        return ResponseEntity.status(status).body(response)
    }

    @ExceptionHandler(UnknownCommandType::class, HttpMessageNotReadableException::class, MalformedPayload::class)
    fun malformed(): ResponseEntity<Map<String, String>> =
        ResponseEntity.badRequest().body(mapOf("error" to "malformed_command"))
}

/** The payload does not have the shape of its command type: a programming error of the caller, not a business rejection. */
class MalformedPayload(cause: Throwable) : RuntimeException("malformed payload", cause)
