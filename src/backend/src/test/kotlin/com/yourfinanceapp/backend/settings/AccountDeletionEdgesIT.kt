package com.yourfinanceapp.backend.settings

import com.yourfinanceapp.backend.common.security.FakeTokenVerifier
import com.yourfinanceapp.backend.settings.infrastructure.FakeIdentityAccounts
import com.yourfinanceapp.backend.support.FakePhotoStorage
import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestDatabase
import java.time.Instant
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post

/** Deleting the account (ADR-0020): an unknown scope, and a photo the storage cannot delete. */
class AccountDeletionEdgesIT : IntegrationTest() {
    @Autowired private lateinit var photos: FakePhotoStorage
    @Autowired private lateinit var identities: FakeIdentityAccounts

    @AfterTest
    fun storageBack() {
        photos.failDeletes = false
    }

    private fun delete(uid: String, body: String) = mockMvc.perform(
        post("/v1/account-deletion").header(FakeTokenVerifier.HEADER, uid)
            .header(FakeTokenVerifier.SIGNED_IN_AT_HEADER, Instant.now().minusSeconds(60).toString())
            .contentType(MediaType.APPLICATION_JSON).content(body),
    ).andReturn().response

    @Test
    fun `BR-XCT-008 a scope that is neither data nor profile deletes nothing`() {
        val ana = registerUser()
        for (body in listOf("""{"scope":"everything"}""", """{}""", """{"scope":null}""")) {
            assertEquals(400, delete(ana.firebaseUid, body).status, body)
        }
        assertEquals("1", TestDatabase.queryAsOwner("select count(*) from app.app_user where id = '${ana.id}'"))
    }

    @Test
    fun `BR-SET-007 the profile goes even when its photo cannot be deleted now`() {
        val ana = registerUser()
        photos.files[ana.id] = byteArrayOf(1)
        photos.failDeletes = true
        assertEquals(204, delete(ana.firebaseUid, """{"scope":"profile"}""").status)
        assertEquals("0", TestDatabase.queryAsOwner("select count(*) from app.app_user where id = '${ana.id}'"))
        assertTrue(ana.firebaseUid in identities.deleted)
    }
}
