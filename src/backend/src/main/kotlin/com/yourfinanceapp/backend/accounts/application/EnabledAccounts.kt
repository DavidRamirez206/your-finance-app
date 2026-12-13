package com.yourfinanceapp.backend.accounts.application

import com.yourfinanceapp.backend.common.commands.CommandRejected
import java.util.UUID
import org.springframework.jdbc.core.simple.JdbcClient

/** DEC-195: a disabled account is as if it did not exist for anything new. */
object EnabledAccounts {
    fun require(db: JdbcClient, ids: Collection<UUID?>) {
        val wanted = ids.filterNotNull().distinct()
        if (wanted.isEmpty()) return
        val disabled = db.sql("select count(*) from app.account where id = any(?) and disabled").param(wanted.toTypedArray()).query(Long::class.java).single()
        if (disabled > 0) throw CommandRejected("BR-ACC-026", "disabled")
    }
}
