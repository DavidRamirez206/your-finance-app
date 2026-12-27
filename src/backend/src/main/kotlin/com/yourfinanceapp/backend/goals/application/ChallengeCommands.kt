package com.yourfinanceapp.backend.goals.application

import com.fasterxml.jackson.databind.ObjectMapper
import com.yourfinanceapp.backend.common.commands.CommandContext
import com.yourfinanceapp.backend.common.commands.CommandHandler
import com.yourfinanceapp.backend.common.commands.CommandObserver
import com.yourfinanceapp.backend.common.commands.CommandRejected
import com.yourfinanceapp.backend.common.commands.CommandRequest
import com.yourfinanceapp.backend.common.commands.idIn
import com.yourfinanceapp.backend.common.commands.payloadOf
import com.yourfinanceapp.backend.common.db.SystemDatabase
import com.yourfinanceapp.backend.common.db.UserTransaction
import com.yourfinanceapp.backend.common.jobs.isolated
import com.yourfinanceapp.backend.common.web.Outcome
import com.yourfinanceapp.backend.currencies.application.StoredRates
import com.yourfinanceapp.backend.notifications.application.NotificationTexts
import com.yourfinanceapp.backend.notifications.application.Notifier
import com.yourfinanceapp.backend.notifications.application.Target
import com.yourfinanceapp.backend.sharing.application.Memberships
import com.yourfinanceapp.backend.sharing.application.Thing
import com.yourfinanceapp.rules.RuleResult
import com.yourfinanceapp.rules.goal.ChallengeEntry
import com.yourfinanceapp.rules.goal.Challenges
import com.yourfinanceapp.rules.goal.Goals
import com.yourfinanceapp.rules.goal.LinkedBalance
import com.yourfinanceapp.rules.notification.NotificationType
import com.yourfinanceapp.rules.sharing.ShareKind
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import org.slf4j.LoggerFactory
import org.springframework.context.ApplicationEventPublisher
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener

/** FR-GOL-009: a new challenge, with the creator's goal and the friends invited. */
data class ChallengePayload(val id: UUID, val name: String = "", val endsOn: LocalDate? = null, val goalId: UUID? = null, val invitees: List<UUID> = emptyList())

data class ChallengeRenamePayload(val id: UUID, val name: String = "")

data class ChallengeIdPayload(val id: UUID)

/** FR-GOL-010: accepting the invitation [invitationId] to [id] with one of the user's goals. */
data class JoinChallengePayload(val id: UUID, val invitationId: UUID, val goalId: UUID? = null)

private fun <T> RuleResult<T>.orRefuse(): T = when (this) {
    is RuleResult.Ok -> value
    is RuleResult.Rejected -> throw CommandRejected(violation.ruleId, violation.detail)
}

/** BR-GOL-003, BR-GOL-008: what a goal has saved and the percentage reached, as its owner sees it. */
@Component
class GoalSavings(private val rates: StoredRates) {
    data class Saved(val targetMinor: Long, val savedMinor: Long) {
        val reached get() = savedMinor >= targetMinor
        val share get() = Challenges.share(savedMinor, targetMinor)
    }

    fun of(db: JdbcClient, goalId: UUID, today: LocalDate): Saved? {
        data class Goal(val target: Long, val currency: String, val manual: Long)
        val goal = db.sql("select target_minor, currency, manual_saved_minor from app.goal where id = ? and user_id = app.current_user_id()").param(goalId)
            .query { rs, _ -> Goal(rs.getLong(1), rs.getString(2).trim(), rs.getLong(3)) }.list().firstOrNull() ?: return null
        val linked = db.sql("select a.balance_minor, a.currency from app.goal_account g join app.account a on a.id = g.account_id where g.goal_id = ?")
            .param(goalId).query { rs, _ -> rs.getLong(1) to rs.getString(2).trim() }.list()
            // An account without a known rate to the goal's currency adds nothing yet (as GoalWatcher).
            .mapNotNull { (balance, currency) -> rates.rate(db, currency, goal.currency, today)?.let { LinkedBalance(balance, it) } }
        return Saved(goal.target, Goals.savedMinor(linked, goal.manual))
    }
}

/** What the challenge commands share. */
@Component
class ChallengeSupport(private val mapper: ObjectMapper, private val savings: GoalSavings, private val events: ApplicationEventPublisher) {
    fun <T> payload(context: CommandContext, type: Class<T>): T = mapper.payloadOf(context, type)

    fun today(context: CommandContext): LocalDate =
        context.receivedAt.atZone(runCatching { ZoneId.of(context.request.recordedZone) }.getOrDefault(ZoneOffset.UTC)).toLocalDate()

    /** BR-GOL-007: one of the user's goals, not reached and in no other open challenge; the part of it already saved. */
    fun goalShare(db: JdbcClient, goalId: UUID?, today: LocalDate): BigDecimal {
        val saved = goalId?.let { savings.of(db, it, today) } ?: throw CommandRejected("BR-XCT-008", "not_found")
        val taken = db.sql(
            "select exists (select 1 from app.challenge_entry e join app.challenge c on c.id = e.challenge_id where e.goal_id = ? and c.closed_at is null)",
        ).param(goalId).query(Boolean::class.java).single()
        Challenges.checkGoal(saved.reached, taken).orRefuse()
        return saved.share
    }

    /** BR-GOL-008: everyone starts at 0 %, whatever their goal already has. */
    fun enter(db: JdbcClient, challengeId: UUID, goalId: UUID, startShare: BigDecimal) {
        db.sql("insert into app.challenge_entry (challenge_id, user_id, goal_id, start_share) values (?, app.current_user_id(), ?, ?)")
            .params(challengeId, goalId, startShare).update()
    }

    /** The challenge as the current user sees it: whether they created it and whether it is closed. */
    fun state(db: JdbcClient, id: UUID): Pair<Boolean, Boolean> =
        db.sql("select owner_id = app.current_user_id(), closed_at is not null from app.challenge where id = ?").param(id)
            .query { rs, _ -> rs.getBoolean(1) to rs.getBoolean(2) }.list().firstOrNull() ?: throw CommandRejected("BR-XCT-008", "not_found")

    fun version(db: JdbcClient, id: UUID): Map<String, Any?> =
        mapOf("version" to db.sql("select version from app.challenge where id = ?").param(id).query(Long::class.java).single())

    fun publish(event: Any) = events.publishEvent(event)
}

/** FR-GOL-009, BR-GOL-007: the creator takes part with a goal and invites 1 to 9 friends; all of them or none. */
@Component
class CreateChallengeHandler(private val support: ChallengeSupport, private val memberships: Memberships) : CommandHandler {
    override val type = "CreateChallenge"

    override fun sharedThings(request: CommandRequest) = request.idIn("id")

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = support.payload(context, ChallengePayload::class.java)
        val db = context.db
        val today = support.today(context)
        val name = Challenges.checkName(payload.name).orRefuse()
        val endsOn = Challenges.checkEndDate(payload.endsOn ?: throw CommandRejected(Challenges.RULE, "end_date"), today).orRefuse()
        val invitees = payload.invitees.distinct().filter { it != context.userId }
        Challenges.checkInvitees(invitees.size).orRefuse()
        val start = support.goalShare(db, payload.goalId, today)
        db.sql("insert into app.challenge (id, owner_id, name, ends_on) values (?, ?, ?, ?)").params(payload.id, context.userId, name, endsOn).update()
        support.enter(db, payload.id, payload.goalId!!, start)
        when (val invited = memberships.invite(db, context.userId, Thing(ShareKind.CHALLENGE.code, payload.id), invitees)) {
            is Outcome.Refused -> throw CommandRejected(invited.refusal.ruleId, invited.refusal.reason)
            is Outcome.Done -> Unit
        }
        return support.version(db, payload.id)
    }
}

/** FR-GOL-010, BR-GOL-007: only the creator renames an open challenge. */
@Component
class RenameChallengeHandler(private val support: ChallengeSupport) : CommandHandler {
    override val type = "RenameChallenge"

    override fun sharedThings(request: CommandRequest) = request.idIn("id")

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = support.payload(context, ChallengeRenamePayload::class.java)
        val db = context.db
        val (creator, closed) = support.state(db, payload.id)
        Challenges.checkCreator(creator, closed).orRefuse()
        val name = Challenges.checkName(payload.name).orRefuse()
        db.sql("update app.challenge set name = ? where id = ?").params(name, payload.id).update()
        return support.version(db, payload.id)
    }
}

/** FR-GOL-010, BR-GOL-007: only the creator cancels an open challenge; everyone else is told. */
@Component
class CancelChallengeHandler(private val support: ChallengeSupport, private val memberships: Memberships) : CommandHandler {
    override val type = "CancelChallenge"

    override fun sharedThings(request: CommandRequest) = request.idIn("id")

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = support.payload(context, ChallengeIdPayload::class.java)
        val db = context.db
        val (creator, closed) = support.state(db, payload.id)
        Challenges.checkCreator(creator, closed).orRefuse()
        val thing = Thing(ShareKind.CHALLENGE.code, payload.id)
        val others = memberships.members(db, thing) - context.userId
        val name = db.sql("select name from app.challenge where id = ?").param(payload.id).query(String::class.java).single()
        // The thing's delete trigger removes its memberships, invitations and activity; each person's devices drop it.
        db.sql("delete from app.challenge where id = ?").param(payload.id).update()
        support.publish(ChallengeCancelled(payload.id, name, others))
        return emptyMap()
    }
}

/** FR-GOL-010: the invitee accepts with one of their goals; declining uses the invitation answer of every shared thing. */
@Component
class JoinChallengeHandler(private val support: ChallengeSupport, private val memberships: Memberships) : CommandHandler {
    override val type = "JoinChallenge"

    override fun sharedThings(request: CommandRequest) = request.idIn("id")

    override fun handle(context: CommandContext): Map<String, Any?> {
        val payload = support.payload(context, JoinChallengePayload::class.java)
        val db = context.db
        val parties = memberships.parties(db, payload.invitationId)
        if (parties == null || parties.thing != Thing(ShareKind.CHALLENGE.code, payload.id) || parties.inviteeId != context.userId) {
            throw CommandRejected("BR-SHR-001", "not_found")
        }
        val open = db.sql("select app.challenge_open(?)").param(payload.id).query(Boolean::class.java).list().firstOrNull()
            ?: throw CommandRejected("BR-SHR-001", "not_found")
        if (!open) throw CommandRejected(Challenges.RULE, "closed")
        val start = support.goalShare(db, payload.goalId, support.today(context))
        when (val answered = memberships.answer(db, context.userId, payload.invitationId, accept = true, joining = true)) {
            is Outcome.Refused -> throw CommandRejected(answered.refusal.ruleId, answered.refusal.reason)
            is Outcome.Done -> Unit
        }
        support.enter(db, payload.id, payload.goalId!!, start)
        return support.version(db, payload.id)
    }
}

/**
 * BR-GOL-008: after every change that can move a goal, the user's percentage in each open challenge is
 * written again, so everyone in it sees the new value through the change feed.
 */
@Component
class ChallengeProgress(private val savings: GoalSavings) : CommandObserver {
    private data class Entry(val id: UUID, val goalId: UUID, val percent: Int, val startShare: BigDecimal)

    override val types = setOf(
        "RecordTransaction", "EditTransaction", "DeleteTransaction", "ConfirmOccurrence", "PrepayOccurrences", "CreateDebt", "AddDebtRecord", "DeleteDebtMovement",
        "UpdateGoal", "UpdateAccount",
    )

    override fun after(context: CommandContext) {
        val db = context.db
        val today = context.receivedAt.atZone(ZoneOffset.UTC).toLocalDate()
        val entries = db.sql(
            "select e.id, e.goal_id, e.percent, e.start_share from app.challenge_entry e join app.challenge c on c.id = e.challenge_id " +
                "where e.user_id = app.current_user_id() and c.closed_at is null order by e.id",
        ).query { rs, _ -> Entry(rs.getObject(1, UUID::class.java), rs.getObject(2, UUID::class.java), rs.getInt(3), rs.getBigDecimal(4)) }.list()
        for ((id, goal, old, start) in entries) {
            val percent = savings.of(db, goal, today)?.let { Challenges.progress(it.savedMinor, it.targetMinor, start) } ?: continue
            if (percent != old) db.sql("update app.challenge_entry set percent = ? where id = ?").params(percent, id).update()
        }
    }
}

/** FR-GOL-011: once its end date is over a challenge closes; the places are kept and everyone is told the result. */
@Component
class ChallengesJob(private val system: SystemDatabase, private val publisher: ApplicationEventPublisher, private val clock: Clock) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun run(now: Instant = clock.instant()): Int {
        val today = now.atZone(ZoneOffset.UTC).toLocalDate()
        val due = system.run { db ->
            db.sql("select id, ends_on from app.challenge where closed_at is null order by id")
                .query { rs, _ -> rs.getObject(1, UUID::class.java) to rs.getObject(2, LocalDate::class.java) }.list()
                .filter { (_, endsOn) -> Challenges.closes(endsOn, today) }.map { it.first }
        }
        return due.sumOf { id -> isolated(log, "challenges job", null, 0) { system.run { db -> close(db, id) }; 1 } }
    }

    private fun close(db: JdbcClient, id: UUID) {
        val name = db.sql("select name from app.challenge where id = ? and closed_at is null for update").param(id).query(String::class.java).list().firstOrNull() ?: return
        val entries = db.sql("select user_id, percent from app.challenge_entry where challenge_id = ?").param(id)
            .query { rs, _ -> ChallengeEntry(rs.getObject(1, UUID::class.java).toString(), rs.getInt(2)) }.list()
        val standings = Challenges.standings(entries)
        for (s in standings) {
            db.sql("update app.challenge_entry set place = ? where challenge_id = ? and user_id = ?").params(s.place, id, UUID.fromString(s.userId)).update()
        }
        db.sql("update app.challenge set closed_at = now() where id = ?").param(id).update()
        val winners = standings.filter { it.place == 1 }.map { UUID.fromString(it.userId) }.toSet()
        val people = db.sql("select user_id from app.membership where kind = 'challenge' and thing_id = ?").param(id).query(UUID::class.java).set()
        publisher.publishEvent(ChallengeClosed(id, name, people, winners))
    }
}

/** FR-GOL-011: [challengeId] closed; [winners] share the first place. */
data class ChallengeClosed(val challengeId: UUID, val name: String, val people: Set<UUID>, val winners: Set<UUID>)

/** FR-GOL-010: the creator cancelled [challengeId]; [people] were in it or invited. */
data class ChallengeCancelled(val challengeId: UUID, val name: String, val people: Set<UUID>)

/** Observer of challenges (ADR-0029): each person is told in their own transaction and language. */
@Component
class ChallengeNotifications(private val userTransaction: UserTransaction, private val notifier: Notifier) {
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun on(event: ChallengeClosed) {
        val winner = event.winners.singleOrNull()
        for (user in event.people) {
            userTransaction.runSeparately(user) { db ->
                val name = winner?.takeIf { it != user }?.let { w ->
                    db.sql("select first_name || ' ' || last_name from app.related_user(?)").param(w).query(String::class.java).list().firstOrNull()
                }
                notifier.notify(db, user, NotificationType.GOALS, Target("challenge", event.challengeId)) {
                    NotificationTexts.challengeClosed(it, event.name, won = user in event.winners, shared = event.winners.size > 1, winner = name)
                }
            }
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun on(event: ChallengeCancelled) {
        for (user in event.people) {
            userTransaction.runSeparately(user) { db ->
                notifier.notify(db, user, NotificationType.GOALS, null) { NotificationTexts.challengeCancelled(it, event.name) }
            }
        }
    }
}
