package com.yourfinanceapp.backend.counterparties.infrastructure

import com.yourfinanceapp.backend.common.db.UserTransaction
import com.yourfinanceapp.backend.common.security.CurrentUser
import com.yourfinanceapp.backend.counterparties.application.CounterpartyLinks
import com.yourfinanceapp.backend.counterparties.application.LinkOutcome
import jakarta.servlet.http.HttpServletRequest
import java.util.UUID
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

data class LinkRequest(val username: String? = null)

/** FR-CPT-005: linking needs the server, so it is a direct call and not an uploaded command (BR-XCT-009). */
@RestController
class CounterpartiesController(private val userTransaction: UserTransaction, private val links: CounterpartyLinks) {

    @PutMapping("/v1/counterparties/{id}/link")
    fun link(@PathVariable id: UUID, @RequestBody body: LinkRequest, request: HttpServletRequest): ResponseEntity<Any> {
        val userId = CurrentUser.of(request)
        return when (val outcome = userTransaction.run(userId) { db -> links.link(db, userId, id, body.username) }) {
            is LinkOutcome.Linked -> ResponseEntity.ok(mapOf("username" to outcome.username, "version" to outcome.version))
            is LinkOutcome.Refused -> ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).body(
                mapOf(
                    "ruleId" to outcome.ruleId,
                    "messageKey" to "error." + outcome.ruleId.lowercase().replace('-', '_') + "." + outcome.reason,
                ),
            )
        }
    }
}
