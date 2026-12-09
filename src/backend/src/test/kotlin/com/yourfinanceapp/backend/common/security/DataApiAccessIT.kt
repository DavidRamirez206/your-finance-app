package com.yourfinanceapp.backend.common.security

import com.yourfinanceapp.backend.support.TestDatabase
import java.sql.DriverManager
import java.sql.SQLException
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import kotlin.test.assertEquals

/**
 * ADR-0022: the roles of Supabase's Data API reach nothing in schema `app`, even after someone granted
 * them everything (the test database does so between its two runs of data.sql). The social functions
 * run with the owner's rights, so only the backend role may call them.
 */
class DataApiAccessIT {
    private val socialFunctions = listOf(
        "app.is_blocked_between(uuid, uuid)", "app.is_friend(uuid)", "app.public_user(uuid)", "app.related_user(uuid)",
        "app.search_users(text[], integer, integer)", "app.username_of(uuid)",
    )

    private fun privilege(sql: String) = TestDatabase.queryAsOwner(sql)

    @Test
    fun `ADR-0022 only the backend executes the social functions`() {
        for (function in socialFunctions) {
            for (role in listOf("public", "anon", "authenticated", "service_role", "yfa_system")) {
                val granted = if (role == "public") {
                    privilege("select exists (select 1 from pg_proc p, aclexplode(coalesce(p.proacl, acldefault('f', p.proowner))) a " +
                        "where p.oid = '$function'::regprocedure and a.grantee = 0 and a.privilege_type = 'EXECUTE')")
                } else {
                    privilege("select has_function_privilege('$role', '$function', 'execute')")
                }
                assertEquals("f", granted, "$role can execute $function")
            }
            assertEquals("t", privilege("select has_function_privilege('yfa_backend', '$function', 'execute')"), function)
            // Owner's rights always come with a fixed, empty search path.
            assertEquals("t", privilege("select prosecdef and 'search_path=\"\"' = any(proconfig) from pg_proc where oid = '$function'::regprocedure"), function)
        }
    }

    @Test
    fun `ADR-0022 anon and authenticated cannot call them or read user_search`() {
        DriverManager.getConnection(TestDatabase.container.jdbcUrl, TestDatabase.container.username, TestDatabase.container.password).use { connection ->
            connection.createStatement().use { statement ->
                for (role in listOf("anon", "authenticated")) {
                    statement.execute("set role $role")
                    for (call in listOf(
                        "select app.search_users(array['a'], 20, 0)", "select app.username_of(gen_random_uuid())",
                        "select app.is_blocked_between(gen_random_uuid(), gen_random_uuid())", "select * from app.user_search",
                    )) {
                        val refused = assertThrows<SQLException>(call) { statement.executeQuery(call).close() }
                        assertEquals("42501", refused.sqlState, "$role: $call")
                    }
                    statement.execute("reset role")
                }
            }
        }
        for (role in listOf("anon", "authenticated", "service_role")) {
            assertEquals("f", privilege("select has_schema_privilege('$role', 'app', 'usage')"), role)
            assertEquals("f", privilege("select has_table_privilege('$role', 'app.user_search', 'select')"), role)
        }
    }

    @Test
    fun `ADR-0022 no function of app is executable by PUBLIC or the Data API roles`() {
        val open = TestDatabase.queryAsOwner(
            "select coalesce(string_agg(p.oid::regprocedure::text || ' ' || r.role, ', '), '') " +
                "from pg_proc p join pg_namespace n on n.oid = p.pronamespace " +
                "cross join (values ('anon'), ('authenticated'), ('service_role')) r(role) " +
                "where n.nspname = 'app' and has_function_privilege(r.role, p.oid, 'execute')",
        )
        assertEquals("", open)
        val public = TestDatabase.queryAsOwner(
            "select count(*) from pg_proc p join pg_namespace n on n.oid = p.pronamespace, " +
                "aclexplode(coalesce(p.proacl, acldefault('f', p.proowner))) a " +
                "where n.nspname = 'app' and a.grantee = 0 and a.privilege_type = 'EXECUTE'",
        )
        assertEquals("0", public)
    }

    @Test
    fun `ADR-0022 every security definer function of app has an empty search_path`() {
        // An owner's-rights function that resolved names through the caller's search_path could be tricked
        // into running objects the caller created.
        val loose = privilege(
            """
            select coalesce(string_agg(p.proname, ', ' order by p.proname), '') from pg_proc p join pg_namespace n on n.oid = p.pronamespace
            where n.nspname = 'app' and p.prosecdef and not ('search_path=""' = any(coalesce(p.proconfig, '{}')))
            """,
        )
        assertEquals("", loose)
    }

    @Test
    fun `ADR-0022 row level security is on for every table of app`() {
        val open = privilege(
            """
            select coalesce(string_agg(c.relname, ', ' order by c.relname), '') from pg_class c join pg_namespace n on n.oid = c.relnamespace
            where n.nspname = 'app' and c.relkind = 'r' and not c.relrowsecurity
            """,
        )
        assertEquals("", open)
    }
}
