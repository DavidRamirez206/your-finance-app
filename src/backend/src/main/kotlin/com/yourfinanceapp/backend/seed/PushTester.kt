package com.yourfinanceapp.backend.seed

import com.yourfinanceapp.backend.common.db.SystemDatabase
import com.yourfinanceapp.backend.common.db.UserTransaction
import com.yourfinanceapp.backend.notifications.application.NotificationText
import com.yourfinanceapp.backend.notifications.application.Notifier
import com.yourfinanceapp.rules.notification.NotificationType
import java.util.UUID
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.boot.SpringApplication
import org.springframework.context.ApplicationContext
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component
import kotlin.system.exitProcess

/**
 * Sends one test notification to one user, through the same path as every other notification: an inbox
 * entry and a push to each of the user's devices. Used to check delivery while the app is closed or in the
 * background (`scripts/test-push.sh <email>`).
 */
@Component
@Profile("push-test")
class PushTester(
    private val system: SystemDatabase,
    private val users: UserTransaction,
    private val notifier: Notifier,
    private val context: ApplicationContext,
    @Value("\${yfa.push-test.email:}") private val email: String,
    @Value("\${yfa.push-test.label:1}") private val label: String,
) : ApplicationRunner {
    private val log = LoggerFactory.getLogger(javaClass)

    override fun run(args: ApplicationArguments) {
        val code = try {
            require(email.isNotBlank()) { "missing --yfa.push-test.email" }
            val userId = system.run { db ->
                db.sql("select id from app.app_user where email_key = lower(?)").param(email.trim()).query(UUID::class.java).list().firstOrNull()
            } ?: error("no user with that email")
            val id = users.run(userId) { db ->
                notifier.notify(db, userId, NotificationType.ACCOUNTS, null) { reader ->
                    if (reader.language == "es") NotificationText("Prueba de notificaciones $label", "Si ves este aviso, las notificaciones llegan con la app cerrada o en segundo plano")
                    else NotificationText("Notification test $label", "If you see this, notifications arrive while the app is closed or in the background")
                }
            }
            if (id == null) { log.error("push test: account notifications are off for this user"); 2 } else { log.info("push test sent: {}", id); 0 }
        } catch (e: Exception) {
            log.error("push test failed: {}", e.message)
            1
        }
        exitProcess(SpringApplication.exit(context, { code }))
    }
}
