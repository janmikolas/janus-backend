package com.takeres.janus.ratelimit.application

import java.time.Duration
import java.util.UUID

enum class RateLimitPolicy(
    val externalName: String,
) {
    REGISTRATION("registration"),
    LOGIN_ATTEMPT("login-attempt"),
    LOGIN_FAILURE("login-failure"),
    AGENT_CREATE("agent-create"),
    AGENT_UPDATE("agent-update"),
    CHAT_MESSAGE("chat-message"),
    SSE_CONNECTION("sse-connection"),
}

data class RateLimitSubject(
    val value: String,
    val ownerId: UUID? = null,
) {
    init {
        require(value.isNotBlank()) { "Rate-limit subject must not be blank" }
    }
}

interface ApiRateLimiter {
    fun consume(
        policy: RateLimitPolicy,
        subject: RateLimitSubject,
    )

    fun ensureAllowed(
        policy: RateLimitPolicy,
        subject: RateLimitSubject,
    )

    fun reset(
        policy: RateLimitPolicy,
        subject: RateLimitSubject,
    )

    fun acquire(
        policy: RateLimitPolicy,
        subject: RateLimitSubject,
    ): RateLimitLease
}

interface RateLimitLease : AutoCloseable {
    fun renew(): Boolean

    override fun close()
}

class RateLimitExceededException(
    val policy: RateLimitPolicy,
    val limit: Int,
    val retryAfter: Duration,
) : RuntimeException("Rate limit '${policy.externalName}' exceeded")

class RateLimitUnavailableException(
    cause: Throwable,
) : RuntimeException("Rate-limit service is unavailable", cause)
