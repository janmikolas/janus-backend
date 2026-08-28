package com.takeres.janus.identity.infrastructure.security

import com.takeres.janus.identity.domain.EmailAddress
import com.takeres.janus.ratelimit.application.ApiRateLimiter
import com.takeres.janus.ratelimit.application.RateLimitPolicy
import com.takeres.janus.ratelimit.application.RateLimitSubject
import jakarta.enterprise.context.ApplicationScoped
import java.util.Locale

@ApplicationScoped
class LoginRateLimitGuard(
    private val rateLimiter: ApiRateLimiter,
) {
    fun onAttempt(clientSubject: RateLimitSubject) {
        rateLimiter.consume(RateLimitPolicy.LOGIN_ATTEMPT, clientSubject)
    }

    fun ensureFailureLimitAllows(username: String): RateLimitSubject {
        val subject = identitySubject(username)
        rateLimiter.ensureAllowed(RateLimitPolicy.LOGIN_FAILURE, subject)
        return subject
    }

    fun onAuthenticationFailure(subject: RateLimitSubject) {
        rateLimiter.consume(RateLimitPolicy.LOGIN_FAILURE, subject)
    }

    fun onAuthenticationSuccess(subject: RateLimitSubject) {
        rateLimiter.reset(RateLimitPolicy.LOGIN_FAILURE, subject)
    }

    internal fun identitySubject(username: String): RateLimitSubject {
        val normalizedIdentity =
            EmailAddress.parse(username)?.normalized
                ?: username.trim().lowercase(Locale.ROOT)
        return RateLimitSubject("identity:$normalizedIdentity")
    }
}
