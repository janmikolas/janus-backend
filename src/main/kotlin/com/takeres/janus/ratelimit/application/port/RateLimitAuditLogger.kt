package com.takeres.janus.ratelimit.application.port

import com.takeres.janus.ratelimit.application.RateLimitPolicy
import java.time.Instant
import java.util.UUID

enum class RateLimitAuditOperation {
    CONSUME,
    INSPECT,
    RESET,
    ACQUIRE,
    RELEASE,
}

enum class RateLimitAuditOutcome {
    ALLOWED,
    DENIED,
    SUCCEEDED,
    ERROR,
}

data class RateLimitAuditEvent(
    val id: UUID,
    val policy: RateLimitPolicy,
    val operation: RateLimitAuditOperation,
    val outcome: RateLimitAuditOutcome,
    val subjectHash: String,
    val ownerId: UUID?,
    val occurredAt: Instant,
    val limit: Int?,
    val windowSeconds: Long?,
    val remaining: Int?,
    val retryAfterSeconds: Long?,
)

interface RateLimitAuditLogger {
    fun record(event: RateLimitAuditEvent)
}
