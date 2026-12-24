package com.yourfinanceapp.backend.profile

import com.yourfinanceapp.backend.profile.infrastructure.LocalPhotoStorage
import java.nio.file.Path
import java.time.Duration
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import org.junit.jupiter.api.io.TempDir
import org.springframework.mock.env.MockEnvironment
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.web.context.request.RequestContextHolder
import org.springframework.web.context.request.ServletRequestAttributes

/** Profile photos of a local run: kept on this computer, read only through a link that expires (DEC-134). */
class LocalPhotoStorageTest {
    @TempDir lateinit var folder: Path

    private fun storage(profile: String = "local") = LocalPhotoStorage(MockEnvironment().apply { setActiveProfiles(profile) }, folder.resolve("photos").toString())

    @BeforeTest
    fun request() = RequestContextHolder.setRequestAttributes(ServletRequestAttributes(MockHttpServletRequest().apply { serverName = "localhost"; serverPort = 8080 }))

    @AfterTest
    fun clear() = RequestContextHolder.resetRequestAttributes()

    private fun key(link: String) = UUID.fromString(link.substringAfter("key="))

    @Test
    fun `DEC-134 a photo is read only with its own link, while it lasts`() {
        val photos = storage()
        val (ana, luis) = List(2) { UUID.randomUUID() }
        photos.put(ana, byteArrayOf(1, 2))
        photos.put(ana, byteArrayOf(3))
        photos.put(luis, byteArrayOf(4))
        val link = photos.signedLink(ana, Duration.ofMinutes(5))
        assertTrue(link.startsWith("http://localhost:8080/internal/photos/$ana.webp?key="), link)
        assertContentEquals(byteArrayOf(3), photos.read(ana, key(link)).body)
        assertEquals(404, photos.read(luis, key(link)).statusCode.value())
        assertEquals(404, photos.read(ana, UUID.randomUUID()).statusCode.value())
        assertEquals(404, photos.read(ana, key(photos.signedLink(ana, Duration.ZERO))).statusCode.value())
        photos.delete(ana)
        photos.delete(ana)
        assertEquals(404, photos.read(ana, key(link)).statusCode.value())
        assertFailsWith<IllegalStateException> { photos.signedLink(ana, Duration.ofMinutes(5)) }
    }

    @Test
    fun `it never starts outside a local run`() {
        assertFailsWith<IllegalStateException> { storage("default") }
    }
}
