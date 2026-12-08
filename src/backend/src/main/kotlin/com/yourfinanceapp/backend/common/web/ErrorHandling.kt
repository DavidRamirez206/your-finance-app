package com.yourfinanceapp.backend.common.web

import jakarta.servlet.http.HttpServletResponse
import java.util.UUID
import org.slf4j.LoggerFactory
import org.springframework.dao.DataAccessResourceFailureException
import org.springframework.dao.PessimisticLockingFailureException
import org.springframework.dao.QueryTimeoutException
import org.springframework.dao.TransientDataAccessException
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.transaction.CannotCreateTransactionException
import org.springframework.web.HttpMediaTypeNotSupportedException
import org.springframework.web.HttpRequestMethodNotSupportedException
import org.springframework.web.bind.MissingRequestHeaderException
import org.springframework.web.bind.MissingServletRequestParameterException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException
import org.springframework.web.servlet.resource.NoResourceFoundException

/** The body of every error answer: a stable code, and for unexpected errors a reference to find the log entry. */
data class ErrorBody(val error: String, val reference: String? = null)

/** A dependency (the database, an identity provider) cannot answer now; the caller should try again later. */
class ServiceUnavailable(cause: Throwable? = null) : RuntimeException("service unavailable", cause)

/**
 * One answer for every failure outside a business rejection: the caller gets a code, never an exception
 * message, a stack trace or SQL; the log gets the exception class and its frames, never its message, which
 * may carry user data (NFR-SEC). A failure the caller can retry answers `503` with `Retry-After`.
 */
@RestControllerAdvice
class ErrorHandling {
    private val log = LoggerFactory.getLogger(javaClass)

    @ExceptionHandler(
        HttpMessageNotReadableException::class,
        MethodArgumentTypeMismatchException::class,
        MissingServletRequestParameterException::class,
        MissingRequestHeaderException::class,
        RequestTooLarge::class,
    )
    fun badRequest(e: Exception): ResponseEntity<ErrorBody> = answer(HttpStatus.BAD_REQUEST, "bad_request")

    @ExceptionHandler(NoResourceFoundException::class)
    fun notFound(): ResponseEntity<ErrorBody> = answer(HttpStatus.NOT_FOUND, "not_found")

    @ExceptionHandler(HttpRequestMethodNotSupportedException::class)
    fun method(): ResponseEntity<ErrorBody> = answer(HttpStatus.METHOD_NOT_ALLOWED, "method_not_allowed")

    @ExceptionHandler(HttpMediaTypeNotSupportedException::class)
    fun mediaType(): ResponseEntity<ErrorBody> = answer(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "unsupported_media_type")

    @ExceptionHandler(
        ServiceUnavailable::class,
        TransientDataAccessException::class,
        DataAccessResourceFailureException::class,
        PessimisticLockingFailureException::class,
        QueryTimeoutException::class,
        CannotCreateTransactionException::class,
    )
    fun unavailable(e: Exception): ResponseEntity<ErrorBody> {
        log.warn("dependency unavailable error={}", rootClass(e))
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
            .header(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS)
            .body(ErrorBody("unavailable"))
    }

    @ExceptionHandler(Exception::class)
    fun unexpected(e: Exception): ResponseEntity<ErrorBody> {
        val reference = UUID.randomUUID().toString()
        log.error("unexpected error reference={} error={} at={}", reference, rootClass(e), frames(e))
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(ErrorBody("internal", reference))
    }

    private fun answer(status: HttpStatus, code: String) = ResponseEntity.status(status).body(ErrorBody(code))

    companion object {
        const val RETRY_AFTER_SECONDS = "30"

        fun rootClass(e: Throwable): String = generateSequence(e) { it.cause }.last().javaClass.name

        /** Where it failed, without the messages: the first frames of every exception in the chain. */
        fun frames(e: Throwable): String = generateSequence(e) { it.cause }.joinToString(" <- ") { cause ->
            cause.javaClass.simpleName + cause.stackTrace.take(FRAMES).joinToString(",", "[", "]") { "${it.className}.${it.methodName}:${it.lineNumber}" }
        }

        private const val FRAMES = 6

        /** For filters, which answer before any controller runs. */
        fun write(response: HttpServletResponse, status: Int, code: String) {
            response.status = status
            response.contentType = "application/json"
            response.writer.write("""{"error":"$code"}""")
        }
    }
}
