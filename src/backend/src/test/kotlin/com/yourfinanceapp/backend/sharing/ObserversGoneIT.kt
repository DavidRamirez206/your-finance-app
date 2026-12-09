package com.yourfinanceapp.backend.sharing

import com.yourfinanceapp.backend.accounts.application.AlertWatcher
import com.yourfinanceapp.backend.groups.application.GroupBudgetAlert
import com.yourfinanceapp.backend.groups.application.GroupNotifications
import com.yourfinanceapp.backend.groups.application.SplitAnswered
import com.yourfinanceapp.backend.groups.application.SplitCancelled
import com.yourfinanceapp.backend.groups.application.SplitProposed
import com.yourfinanceapp.backend.joint.application.JointAccountMoved
import com.yourfinanceapp.backend.joint.application.JointAccountNotifications
import com.yourfinanceapp.backend.shopping.application.ListItemsChanged
import com.yourfinanceapp.backend.shopping.application.ShoppingNotifications
import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestDatabase
import com.yourfinanceapp.rules.account.JointActivity
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import org.springframework.beans.factory.annotation.Autowired

/**
 * ADR-0029: observers run after commit, each reader in their own transaction. By then the thing or the
 * person may be gone (deleted, left, blocked): nobody is told, and nothing fails.
 */
class ObserversGoneIT : IntegrationTest() {
    @Autowired lateinit var groups: GroupNotifications

    @Autowired lateinit var joint: JointAccountNotifications

    @Autowired lateinit var shopping: ShoppingNotifications

    @Autowired lateinit var alerts: AlertWatcher

    private fun notifications(user: UUID) = TestDatabase.queryAsOwner("select count(*) from app.notification where user_id = '$user'").toLong()

    @Test
    fun `ADR-0029 nobody is told about a group, an account or a list that is no longer there`() {
        val ana = registerUser()
        val luis = registerUser()
        val gone = UUID.randomUUID()
        groups.on(SplitProposed(gone, luis.id, "COP", mapOf(ana.id to 100L)))
        groups.on(SplitAnswered(gone, luis.id, ana.id, accepted = true))
        groups.on(SplitCancelled(gone, luis.id, setOf(ana.id)))
        groups.on(GroupBudgetAlert(gone, UUID.randomUUID(), "Food", exceeded = true, members = setOf(ana.id)))
        joint.on(JointAccountMoved(gone, luis.id, JointActivity.OUTFLOW, null, 100, "COP", setOf(ana.id)))
        shopping.on(ListItemsChanged(gone, luis.id, setOf(ana.id)))
        asUser(ana) { alerts.memberBalanceChanged(it, ana.id, gone) }
        assertEquals(0, notifications(ana.id))
    }

    @Test
    fun `ADR-0029 nobody is told about a person they no longer see`() {
        val ana = registerUser()
        val stranger = registerUser()
        val home = UUID.randomUUID()
        command(ana, "CreateGroup", mapOf("id" to home, "name" to "Home", "color" to "#000000"))
        val house = UUID.randomUUID()
        command(ana, "CreateAccount", mapOf("id" to house, "name" to "House", "description" to "x", "type" to "checking", "currency" to "COP", "color" to "#2E7D32", "initialBalanceMinor" to 0))
        val list = UUID.randomUUID()
        command(ana, "CreateShoppingList", mapOf("id" to list, "name" to "Party", "currency" to "COP"))
        groups.on(SplitAnswered(home, stranger.id, ana.id, accepted = false))
        joint.on(JointAccountMoved(house, stranger.id, JointActivity.INFLOW, null, 100, "COP", setOf(ana.id)))
        shopping.on(ListItemsChanged(list, stranger.id, setOf(ana.id)))
        assertEquals(0, notifications(ana.id))
    }
}
