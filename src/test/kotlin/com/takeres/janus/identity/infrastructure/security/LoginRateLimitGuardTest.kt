package com.takeres.janus.identity.infrastructure.security

import com.takeres.janus.ratelimit.application.ApiRateLimiter
import com.takeres.janus.ratelimit.application.RateLimitLease
import com.takeres.janus.ratelimit.application.RateLimitPolicy
import com.takeres.janus.ratelimit.application.RateLimitSubject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class LoginRateLimitGuardTest {
    private val rateLimiter = RecordingRateLimiter()
    private val guard = LoginRateLimitGuard(rateLimiter)

    @Test
    fun `counts a login attempt against its client IP subject`() {
        val clientSubject = RateLimitSubject("ip:192.0.2.10")

        guard.onAttempt(clientSubject)

        assertEquals(
            listOf(RateLimitCall("consume", RateLimitPolicy.LOGIN_ATTEMPT, clientSubject)),
            rateLimiter.calls,
        )
    }

    @Test
    fun `normalizes identity before inspecting and recording a failed password`() {
        val subject = guard.ensureFailureLimitAllows("  User@Example.COM ")
        guard.onAuthenticationFailure(subject)

        val expectedSubject = RateLimitSubject("identity:user@example.com")
        assertEquals(expectedSubject, subject)
        assertEquals(
            listOf(
                RateLimitCall("ensure", RateLimitPolicy.LOGIN_FAILURE, expectedSubject),
                RateLimitCall("consume", RateLimitPolicy.LOGIN_FAILURE, expectedSubject),
            ),
            rateLimiter.calls,
        )
    }

    @Test
    fun `resets failed password counter after successful authentication`() {
        val subject = guard.ensureFailureLimitAllows("user@example.com")
        guard.onAuthenticationSuccess(subject)

        assertEquals(
            listOf(
                RateLimitCall("ensure", RateLimitPolicy.LOGIN_FAILURE, subject),
                RateLimitCall("reset", RateLimitPolicy.LOGIN_FAILURE, subject),
            ),
            rateLimiter.calls,
        )
    }
}

private data class RateLimitCall(
    val operation: String,
    val policy: RateLimitPolicy,
    val subject: RateLimitSubject,
)

private class RecordingRateLimiter : ApiRateLimiter {
    val calls = mutableListOf<RateLimitCall>()

    override fun consume(
        policy: RateLimitPolicy,
        subject: RateLimitSubject,
    ) {
        calls += RateLimitCall("consume", policy, subject)
    }

    override fun ensureAllowed(
        policy: RateLimitPolicy,
        subject: RateLimitSubject,
    ) {
        calls += RateLimitCall("ensure", policy, subject)
    }

    override fun reset(
        policy: RateLimitPolicy,
        subject: RateLimitSubject,
    ) {
        calls += RateLimitCall("reset", policy, subject)
    }

    override fun acquire(
        policy: RateLimitPolicy,
        subject: RateLimitSubject,
    ): RateLimitLease = error("Not used")
}
