package com.yourfinanceapp.backend.security

import com.yourfinanceapp.backend.common.security.FakeTokenVerifier
import com.yourfinanceapp.backend.common.security.FirebaseTokenVerifier
import com.yourfinanceapp.backend.common.security.TokenVerifier
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** ADR-0010: which token verifier starts, what it logs, and that fake authentication needs the profile `local`. */
@ExtendWith(OutputCaptureExtension::class)
class TokenVerifierChoiceTest {
    private val runner = ApplicationContextRunner().withUserConfiguration(FakeTokenVerifier::class.java, FirebaseTokenVerifier::class.java)

    @Test
    fun `fake authentication with the profile local starts and says so`(output: CapturedOutput) {
        runner.withPropertyValues("yfa.auth.mode=fake", "spring.profiles.active=local").run { context ->
            assertTrue(context.startupFailure == null)
            assertIs<FakeTokenVerifier>(context.getBean(TokenVerifier::class.java))
        }
        assertContains(output.out, "Token verifier: fake")
    }

    @Test
    fun `fake authentication with any other profile does not start`() {
        for (profiles in listOf("prod", "test", "")) {
            runner.withPropertyValues("yfa.auth.mode=fake", "spring.profiles.active=$profiles").run { context ->
                val failure = context.startupFailure
                assertNotNull(failure, "profiles '$profiles'")
                assertTrue(generateSequence(failure as Throwable) { it.cause }.any { "allowed only with the profile 'local'" in it.message.orEmpty() })
            }
        }
    }

    @Test
    fun `firebase is the default and is logged without credentials`(output: CapturedOutput) {
        runner.withPropertyValues("spring.profiles.active=prod").run { context ->
            assertIs<FirebaseTokenVerifier>(context.getBean(TokenVerifier::class.java))
        }
        assertContains(output.out, "Token verifier: firebase")
        assertFalse("GOOGLE_APPLICATION_CREDENTIALS" in output.out)
    }
}
