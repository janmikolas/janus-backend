package com.takeres.janus.ratelimit.application.port

import java.time.Duration

data class RateLimitDecision(
    val allowed: Boolean,
    val limit: Int,
    val remaining: Int,
    val retryAfter: Duration,
)

data class ConnectionLimitDecision(
    val allowed: Boolean,
    val limit: Int,
    val remaining: Int,
    val retryAfter: Duration,
    val leaseId: String?,
)

interface RateLimitStore {
    fun consume(
        key: String,
        limit: Int,
        window: Duration,
    ): RateLimitDecision

    fun inspect(
        key: String,
        limit: Int,
        window: Duration,
    ): RateLimitDecision

    fun reset(key: String)

    fun acquire(
        key: String,
        limit: Int,
        leaseTtl: Duration,
    ): ConnectionLimitDecision

    fun renew(
        key: String,
        leaseId: String,
        leaseTtl: Duration,
    ): Boolean

    fun release(
        key: String,
        leaseId: String,
    )
}
