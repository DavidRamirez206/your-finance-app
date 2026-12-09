package com.yourfinanceapp.backend.chat

import com.yourfinanceapp.backend.chat.application.ChatRetention
import com.yourfinanceapp.backend.chat.infrastructure.ChatSockets
import com.yourfinanceapp.backend.common.db.SystemDatabase
import com.yourfinanceapp.backend.support.FakePushSender
import com.yourfinanceapp.backend.support.TestDatabase
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post

/** Presence that expires and the hidden text of deleted messages (DEC-157). */
class ChatRetentionIT : ChatSupport() {
    @Autowired private lateinit var push: FakePushSender
    @Autowired private lateinit var retention: ChatRetention
    @Autowired private lateinit var system: SystemDatabase

    private fun body(id: UUID): String? = TestDatabase.queryAsOwner("select coalesce(body, '<erased>') from app.chat_message where id = '$id'").takeIf { it != "<erased>" }

    @Test
    fun `AC-CHT-006-05 an open chat whose connection was cut stops counting after 60 seconds`() {
        push.reset()
        val ana = chatter()
        val luis = chatter()
        befriend(ana, luis)
        val phone = device(luis)
        val chat = direct(ana, luis)
        TestDatabase.asOwner("insert into app.chat_presence (user_id, conversation_id, instance_id, seen_at) values ('${luis.id}', '$chat', 'gone', now() - interval '59 seconds')")
        sent(ana, chat, "Still open")
        assertTrue(push.chatsTo(phone).isEmpty())
        TestDatabase.asOwner("update app.chat_presence set seen_at = now() - interval '61 seconds' where user_id = '${luis.id}'")
        sent(ana, chat, "Are you there?")
        assertEquals("Are you there?", push.chatsTo(phone).single().body)
    }

    @Test
    fun `AC-CHT-006-06 a restarted instance deletes the open chats it left`() {
        val ana = chatter()
        val luis = chatter()
        befriend(ana, luis)
        val chat = direct(ana, luis)
        TestDatabase.asOwner("insert into app.chat_presence (user_id, conversation_id, instance_id) values ('${luis.id}', '$chat', 'instance-a'), ('${luis.id}', '$chat', 'instance-b')")
        ChatSockets(system, mapper, "instance-a").started()
        assertEquals("instance-b", TestDatabase.queryAsOwner("select string_agg(instance_id, ',') from app.chat_presence where user_id = '${luis.id}'"))
    }

    @Test
    fun `AC-CHT-004-04 the hidden text stays 30 days, then the daily job erases it`() {
        val ana = chatter()
        val luis = chatter()
        befriend(ana, luis)
        val chat = direct(ana, luis)
        val id = sent(ana, chat, "You owe me")
        assertEquals(200, remove(ana, id).status)
        TestDatabase.asOwner("update app.chat_message set deleted_at = now() - interval '29 days' where id = '$id'")
        retention.run()
        assertEquals("You owe me", body(id))
        TestDatabase.asOwner("update app.chat_message set deleted_at = now() - interval '31 days' where id = '$id'")
        retention.run()
        assertEquals(null, body(id))
        // The chat still shows it as deleted.
        assertTrue(rows(luis, "chat_message").single { it.path("id").asText() == id.toString() }.path("deleted").asBoolean())
    }

    @Test
    fun `AC-CHT-004-05 an open report keeps it until it is resolved`() {
        val ana = chatter()
        val luis = chatter()
        befriend(ana, luis)
        val chat = direct(ana, luis)
        val id = sent(ana, chat, "You owe me")
        assertEquals(204, call(luis, post("/v1/reports"), mapOf("messageId" to id, "reason" to "harassment")).status)
        assertEquals(200, remove(ana, id).status)
        TestDatabase.asOwner("update app.chat_message set deleted_at = now() - interval '31 days' where id = '$id'")
        retention.run()
        assertEquals("You owe me", body(id))
        TestDatabase.asOwner("update app.user_report set reviewed_at = now() where message_id = '$id'")
        val answer = mockMvc.perform(post("/internal/jobs/daily").header("X-Jobs-Token", "test-jobs-token")).andReturn().response
        assertEquals(200, answer.status)
        assertTrue(mapper.readTree(answer.contentAsString).path("deletedChatTextsErased").asInt() >= 1)
        assertEquals(null, body(id))
    }
}
