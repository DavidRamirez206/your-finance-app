package com.yourfinanceapp.backend.currencies

import com.yourfinanceapp.backend.common.db.SystemDatabase
import com.yourfinanceapp.backend.common.events.ChangeNotices
import com.yourfinanceapp.backend.common.security.FakeTokenVerifier
import com.yourfinanceapp.backend.currencies.application.RatesJob
import com.yourfinanceapp.backend.currencies.infrastructure.RatesSchedule
import com.yourfinanceapp.backend.support.FakePushSender
import com.yourfinanceapp.backend.support.FakeRateProvider
import com.yourfinanceapp.backend.support.IntegrationTest
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post

/** ADR-0038: the scheduled rates step stores the rates and tells the devices to download them. */
class RatesScheduleIT : IntegrationTest() {
    @Autowired private lateinit var push: FakePushSender
    @Autowired private lateinit var provider: FakeRateProvider
    @Autowired private lateinit var rates: RatesJob
    @Autowired private lateinit var system: SystemDatabase
    @Autowired private lateinit var notices: ChangeNotices

    @Test
    fun `ADR-0038 new rates reach every registered device, and no new rate tells nobody`() {
        val user = registerUser()
        val token = "token-" + UUID.randomUUID()
        mockMvc.perform(
            post("/v1/devices").header(FakeTokenVerifier.HEADER, user.firebaseUid).contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(mapOf("id" to UUID.randomUUID(), "pushToken" to token, "timeZone" to "America/Bogota"))),
        )
        push.reset()
        provider.reset()
        val schedule = RatesSchedule(rates, system, notices)
        // Without anything to store, nobody is told.
        schedule.run()
        assertEquals(0, push.noticesTo(token))
        provider.publish("2026-12-12", "COP" to "4100")
        schedule.run()
        assertEquals(1, push.noticesTo(token))
    }
}
