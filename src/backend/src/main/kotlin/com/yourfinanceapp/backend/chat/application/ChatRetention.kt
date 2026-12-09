package com.yourfinanceapp.backend.chat.application

import com.yourfinanceapp.backend.common.db.SystemDatabase
import com.yourfinanceapp.rules.chat.ChatMessages
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

/**
 * DEC-157, daily: the hidden text of messages deleted more than 30 days ago is erased, except while an open
 * report names the message; it is erased at the first run after the report is resolved.
 */
@Service
class ChatRetention(private val system: SystemDatabase) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun run(): Int = system.run { db ->
        db.sql(
            """
            update app.chat_message m set body = null
            where m.kind = 'text' and m.deleted and m.body is not null and m.deleted_at < now() - make_interval(days => ?)
              and not exists (select 1 from app.user_report r where r.message_id = m.id and r.reviewed_at is null)
            """,
        ).param(ChatMessages.DELETED_TEXT_KEPT.toDays().toInt()).update()
    }.also { log.info("deleted chat texts erased={}", it) }
}
