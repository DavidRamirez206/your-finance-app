package com.yourfinanceapp.backend.goals

import com.fasterxml.jackson.databind.JsonNode
import com.yourfinanceapp.backend.common.security.FakeTokenVerifier
import com.yourfinanceapp.backend.goals.application.ChallengesJob
import com.yourfinanceapp.backend.support.CommandAnswer
import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestDatabase
import com.yourfinanceapp.backend.support.TestUser
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post

/** Savings challenges between friends (DEC-210, FR-GOL-009 to FR-GOL-011). */
class ChallengesIT : IntegrationTest() {
    @Autowired private lateinit var job: ChallengesJob

    private var clock: Instant = Instant.now().minusSeconds(3_600)
    private val today: LocalDate get() = LocalDate.now(ZoneOffset.UTC)

    private fun tick(): Instant = clock.plusSeconds(10).also { clock = it }

    private fun call(user: TestUser, builder: MockHttpServletRequestBuilder, body: Any? = null): MockHttpServletResponse {
        val request = builder.header(FakeTokenVerifier.HEADER, user.firebaseUid)
        if (body != null) request.contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(body))
        return mockMvc.perform(request).andReturn().response
    }

    private fun run(user: TestUser, type: String, payload: Map<String, Any?>): CommandAnswer = command(user, type, payload, recordedAt = tick())

    private fun ok(answer: CommandAnswer): CommandAnswer = answer.also { assertEquals("accepted", it.outcome, it.body.toString()) }

    private fun refused(answer: CommandAnswer): String = answer.also { assertEquals("rejected", it.outcome, it.body.toString()) }.body.path("messageKey").asText()

    private fun goal(user: TestUser, saved: Long, target: Long, name: String = "Trip"): UUID = UUID.randomUUID().also { id ->
        ok(run(user, "CreateGoal", mapOf(
            "id" to id, "name" to name, "targetMinor" to target, "currency" to "COP", "manualSavedMinor" to saved,
            "desiredDate" to today.plusYears(1).toString(), "color" to "#2e7d32", "icon" to "cat_food_groceries", "accountIds" to emptyList<UUID>(),
        )))
    }

    /** Changes what a goal without linked accounts has saved. */
    private fun save(user: TestUser, id: UUID, name: String, saved: Long, target: Long): CommandAnswer = run(user, "UpdateGoal", mapOf(
        "id" to id, "name" to name, "targetMinor" to target, "currency" to "COP", "manualSavedMinor" to saved,
        "desiredDate" to today.plusYears(1).toString(), "color" to "#2e7d32", "icon" to "cat_food_groceries", "accountIds" to emptyList<UUID>(),
    ))

    private fun create(user: TestUser, goal: UUID, vararg friends: TestUser, endsOn: LocalDate = today.plusDays(30), id: UUID = UUID.randomUUID()): CommandAnswer =
        run(user, "CreateChallenge", mapOf("id" to id, "name" to " December saving ", "endsOn" to endsOn.toString(), "goalId" to goal, "invitees" to friends.map { it.id }))

    private fun invitation(user: TestUser, challenge: UUID): UUID =
        UUID.fromString(TestDatabase.queryAsOwner("select id from app.invitation where kind = 'challenge' and thing_id = '$challenge' and invitee_id = '${user.id}' and state = 'pending'"))

    private fun join(user: TestUser, challenge: UUID, goal: UUID): CommandAnswer =
        run(user, "JoinChallenge", mapOf("id" to challenge, "invitationId" to invitation(user, challenge), "goalId" to goal))

    private fun rows(user: TestUser, table: String): List<JsonNode> {
        val response = call(user, get("/v1/changes?since=0&limit=1000"))
        return mapper.readTree(response.contentAsString).path("changes").filter { it.path("table").asText() == table }.map { it.path("row") }
    }

    /** What [user] reads of [challenge]: each person's percentage, highest first. */
    private fun standings(user: TestUser, challenge: UUID): List<Pair<String, Int>> =
        rows(user, "challenge_entry").filter { it.path("challenge_id").asText() == challenge.toString() }
            .sortedByDescending { it.path("percent").asInt() }.map { it.path("user_id").asText() to it.path("percent").asInt() }

    private fun notices(user: TestUser): List<String> =
        TestDatabase.queryAsOwner("select coalesce(string_agg(body, '|' order by created_at), '') from app.notification where user_id = '${user.id}' and type = 'goals'")
            .split('|').filter { it.isNotEmpty() }

    @Test
    fun `AC-GOL-009-01 AC-GOL-010-01 AC-GOL-011-01 a challenge shows each person's percentage, never amounts nor goal names`() {
        val ana = registerUser()
        val luis = registerUser()
        befriend(ana, luis)
        val id = UUID.randomUUID()
        val trip = goal(ana, 400_000_00, 1_000_000_00)
        ok(create(ana, trip, luis, id = id))
        val challenge = rows(ana, "challenge").single()
        assertEquals("December saving", challenge.path("name").asText())
        assertEquals(listOf(ana.id.toString() to 0), standings(ana, id))
        // Luis is invited and reads the challenge's name in the invitation only.
        assertEquals(1, rows(luis, "invitation").count { it.path("thing_id").asText() == id.toString() })
        assertTrue(rows(luis, "challenge").isEmpty())
        val bike = goal(luis, 50_000_00, 300_000_00, "Bike")
        ok(join(luis, id, bike))
        assertEquals(setOf(0), standings(luis, id).map { it.second }.toSet())
        // Of the 600,000.00 and the 250,000.00 that were missing, each saves 100,000.00: Luis made the bigger effort.
        ok(save(ana, trip, "Trip", 500_000_00, 1_000_000_00))
        ok(save(luis, bike, "Bike", 150_000_00, 300_000_00))
        val expected = listOf(luis.id.toString() to 40, ana.id.toString() to 16)
        assertEquals(expected, standings(ana, id))
        assertEquals(expected, standings(luis, id))
        // Nobody reads the other's goal.
        assertEquals(1, rows(luis, "goal").size)
        assertFalse(rows(luis, "challenge_entry").any { it.has("target_minor") || it.has("name") || it.has("start_share") })
    }

    @Test
    fun `AC-GOL-009-02 AC-GOL-009-03 the end date and a goal in another open challenge are refused`() {
        val ana = registerUser()
        val luis = registerUser()
        befriend(ana, luis)
        val trip = goal(ana, 0, 100_00)
        assertEquals("error.br_gol_007.end_date", refused(create(ana, trip, luis, endsOn = today.plusDays(3))))
        assertEquals("error.br_gol_007.end_date", refused(create(ana, trip, luis, endsOn = today.plusMonths(13))))
        assertEquals("error.br_gol_007.nobody", refused(create(ana, trip)))
        assertTrue(refused(create(ana, trip, registerUser())).startsWith("error.br_shr_003"))
        assertEquals(0L, TestDatabase.queryAsOwner("select count(*) from app.challenge where owner_id = '${ana.id}'").toLong())
        ok(create(ana, trip, luis))
        assertEquals("error.br_gol_007.goal_taken", refused(create(ana, trip, luis)))
        assertEquals("error.br_gol_007.goal_reached", refused(create(ana, goal(ana, 100_00, 100_00, "Done"), luis)))
    }

    @Test
    fun `AC-GOL-010-02 a reached goal does not join, and the invitation is accepted only with a goal`() {
        val ana = registerUser()
        val luis = registerUser()
        befriend(ana, luis)
        val id = UUID.randomUUID()
        ok(create(ana, goal(ana, 0, 100_00), luis, id = id))
        assertEquals("error.br_gol_007.goal_reached", refused(join(luis, id, goal(luis, 500_00, 100_00))))
        val answered = call(luis, post("/v1/invitations/${invitation(luis, id)}/answer"), mapOf("accept" to true))
        assertEquals(422, answered.status)
        assertEquals("0", TestDatabase.queryAsOwner("select count(*) from app.membership where kind = 'challenge' and thing_id = '$id' and user_id = '${luis.id}'"))
    }

    @Test
    fun `BR-GOL-008 the percentage follows the goal, and deleting the goal leaves the challenge`() {
        val ana = registerUser()
        val luis = registerUser()
        befriend(ana, luis)
        val id = UUID.randomUUID()
        val trip = goal(ana, 100_00, 1_000_00)
        ok(create(ana, trip, luis, id = id))
        val bike = goal(luis, 0, 1_000_00, "Bike")
        ok(join(luis, id, bike))
        ok(save(luis, bike, "Bike", 999_00, 1_000_00))
        assertEquals(listOf(luis.id.toString() to 99, ana.id.toString() to 0), standings(ana, id))
        ok(run(luis, "DeleteGoal", mapOf("id" to bike)))
        assertEquals(listOf(ana.id.toString() to 0), standings(ana, id))
        assertEquals("0", TestDatabase.queryAsOwner("select count(*) from app.membership where kind = 'challenge' and thing_id = '$id' and user_id = '${luis.id}'"))
    }

    @Test
    fun `BR-GOL-007 only the creator renames or cancels, the others leave`() {
        val ana = registerUser()
        val luis = registerUser()
        befriend(ana, luis)
        val id = UUID.randomUUID()
        ok(create(ana, goal(ana, 0, 100_00), luis, id = id))
        ok(join(luis, id, goal(luis, 0, 100_00)))
        assertEquals("error.br_gol_007.not_creator", refused(run(luis, "RenameChallenge", mapOf("id" to id, "name" to "Mine"))))
        ok(run(ana, "RenameChallenge", mapOf("id" to id, "name" to "January saving")))
        assertEquals("January saving", rows(luis, "challenge").single().path("name").asText())
        assertEquals(422, call(ana, delete("/v1/memberships/challenge/$id")).status)
        assertEquals(204, call(luis, delete("/v1/memberships/challenge/$id")).status)
        assertTrue(standings(ana, id).none { it.first == luis.id.toString() })
        assertEquals("error.br_xct_008.not_found", refused(run(luis, "CancelChallenge", mapOf("id" to id))))
        ok(run(ana, "CancelChallenge", mapOf("id" to id)))
        assertEquals("0", TestDatabase.queryAsOwner("select count(*) from app.challenge where id = '$id'"))
    }

    @Test
    fun `AC-GOL-011-02 once the end date is over the challenge closes, ties share first place and everyone is told`() {
        val ana = registerUser()
        val luis = registerUser()
        befriend(ana, luis)
        val id = UUID.randomUUID()
        ok(create(ana, goal(ana, 55_00, 100_00), luis, id = id))
        ok(join(luis, id, goal(luis, 55_00, 100_00)))
        TestDatabase.queryAsOwner("update app.challenge set ends_on = current_date - 1 where id = '$id' returning id")
        job.run()
        assertTrue(rows(ana, "challenge").single().path("closed_at").isTextual)
        assertEquals(setOf(1), rows(ana, "challenge_entry").map { it.path("place").asInt() }.toSet())
        assertEquals(listOf("You share first place in the challenge December saving"), notices(ana))
        assertEquals(listOf("You share first place in the challenge December saving"), notices(luis))
        // Closed: the percentages no longer move and nobody renames it.
        assertEquals("error.br_gol_007.closed", refused(run(ana, "RenameChallenge", mapOf("id" to id, "name" to "Again"))))
        job.run()
        assertEquals(1, notices(ana).size)
    }

    @Test
    fun `AC-GOL-011-02 the one who won is told so, and the others who did`() {
        val ana = registerUser()
        val luis = registerUser()
        befriend(ana, luis)
        val id = UUID.randomUUID()
        val trip = goal(ana, 0, 100_00)
        ok(create(ana, trip, luis, id = id))
        ok(join(luis, id, goal(luis, 55_00, 100_00)))
        // What counts is what each one saves from the day they join.
        ok(save(ana, trip, "Trip", 30_00, 100_00))
        val before = notices(luis).size
        TestDatabase.queryAsOwner("update app.challenge set ends_on = current_date - 1 where id = '$id' returning id")
        job.run()
        val name = TestDatabase.queryAsOwner("select first_name || ' ' || last_name from app.app_user where id = '${ana.id}'")
        assertEquals("You won the challenge December saving", notices(ana).last())
        assertEquals(listOf("$name won the challenge December saving"), notices(luis).drop(before))
    }

    @Test
    fun `BR-GOL-007 a challenge cancelled is told to who was in it, and it can no longer be joined`() {
        val ana = registerUser()
        val luis = registerUser()
        val marta = registerUser()
        befriend(ana, luis)
        befriend(ana, marta)
        val id = UUID.randomUUID()
        ok(create(ana, goal(ana, 0, 100_00), luis, marta, id = id))
        ok(join(luis, id, goal(luis, 0, 100_00)))
        val invited = invitation(marta, id)
        // Someone else's invitation joins nobody.
        assertEquals("error.br_shr_001.not_found", refused(run(ana, "JoinChallenge", mapOf("id" to id, "invitationId" to invited, "goalId" to goal(ana, 0, 100_00, "Car")))))
        assertEquals("error.br_shr_001.not_found", refused(run(marta, "JoinChallenge", mapOf("id" to id, "invitationId" to UUID.randomUUID(), "goalId" to goal(marta, 0, 100_00)))))
        ok(run(ana, "CancelChallenge", mapOf("id" to id)))
        assertEquals("The challenge December saving was cancelled", notices(luis).last())
        assertEquals("error.br_shr_001.not_found", refused(run(marta, "JoinChallenge", mapOf("id" to id, "invitationId" to invited, "goalId" to goal(marta, 0, 100_00, "Car")))))
    }
}
