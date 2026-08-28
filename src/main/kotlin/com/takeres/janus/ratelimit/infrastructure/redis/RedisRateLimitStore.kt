package com.takeres.janus.ratelimit.infrastructure.redis

import com.takeres.janus.ratelimit.application.RateLimitUnavailableException
import com.takeres.janus.ratelimit.application.port.ConnectionLimitDecision
import com.takeres.janus.ratelimit.application.port.RateLimitDecision
import com.takeres.janus.ratelimit.application.port.RateLimitStore
import io.quarkus.redis.datasource.RedisDataSource
import io.vertx.mutiny.redis.client.Response
import jakarta.enterprise.context.ApplicationScoped
import java.time.Duration
import java.util.UUID

@ApplicationScoped
class RedisRateLimitStore(
    private val redis: RedisDataSource,
) : RateLimitStore {
    override fun consume(
        key: String,
        limit: Int,
        window: Duration,
    ): RateLimitDecision = slidingWindow(key, limit, window, consume = true)

    override fun inspect(
        key: String,
        limit: Int,
        window: Duration,
    ): RateLimitDecision = slidingWindow(key, limit, window, consume = false)

    override fun reset(key: String) {
        execute("DEL", key)
    }

    override fun acquire(
        key: String,
        limit: Int,
        leaseTtl: Duration,
    ): ConnectionLimitDecision {
        validate(limit, leaseTtl)
        val leaseId = UUID.randomUUID().toString()
        val response =
            execute(
                "EVAL",
                ACQUIRE_SCRIPT,
                SINGLE_KEY,
                key,
                limit.toString(),
                leaseTtl.toMillis().toString(),
                leaseId,
            )
        val allowed = response.longAt(ALLOWED_INDEX) == ALLOWED
        return ConnectionLimitDecision(
            allowed = allowed,
            limit = limit,
            remaining = response.longAt(REMAINING_INDEX).toInt(),
            retryAfter = Duration.ofMillis(response.longAt(RETRY_AFTER_INDEX).coerceAtLeast(0)),
            leaseId = if (allowed) response.get(LEASE_ID_INDEX).toString() else null,
        )
    }

    override fun renew(
        key: String,
        leaseId: String,
        leaseTtl: Duration,
    ): Boolean {
        require(!leaseTtl.isNegative && !leaseTtl.isZero) { "Lease TTL must be positive" }
        val response =
            execute(
                "EVAL",
                RENEW_SCRIPT,
                SINGLE_KEY,
                key,
                leaseTtl.toMillis().toString(),
                leaseId,
            )
        return response.toLong() == ALLOWED
    }

    override fun release(
        key: String,
        leaseId: String,
    ) {
        execute("EVAL", RELEASE_SCRIPT, SINGLE_KEY, key, leaseId)
    }

    private fun slidingWindow(
        key: String,
        limit: Int,
        window: Duration,
        consume: Boolean,
    ): RateLimitDecision {
        validate(limit, window)
        val response =
            execute(
                "EVAL",
                SLIDING_WINDOW_SCRIPT,
                SINGLE_KEY,
                key,
                limit.toString(),
                window.toMillis().toString(),
                UUID.randomUUID().toString(),
                if (consume) "1" else "0",
            )
        return RateLimitDecision(
            allowed = response.longAt(ALLOWED_INDEX) == ALLOWED,
            limit = limit,
            remaining = response.longAt(REMAINING_INDEX).toInt(),
            retryAfter = Duration.ofMillis(response.longAt(RETRY_AFTER_INDEX).coerceAtLeast(0)),
        )
    }

    private fun validate(
        limit: Int,
        duration: Duration,
    ) {
        require(limit > 0) { "Rate limit must be positive" }
        require(!duration.isNegative && !duration.isZero) { "Rate-limit duration must be positive" }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun execute(
        command: String,
        vararg arguments: String,
    ): Response =
        try {
            redis.execute(command, *arguments)
        } catch (exception: RuntimeException) {
            throw RateLimitUnavailableException(exception)
        }

    private fun Response.longAt(index: Int): Long = get(index).toLong()

    private companion object {
        const val SINGLE_KEY = "1"
        const val ALLOWED = 1L
        const val ALLOWED_INDEX = 0
        const val REMAINING_INDEX = 1
        const val RETRY_AFTER_INDEX = 2
        const val LEASE_ID_INDEX = 3

        val SLIDING_WINDOW_SCRIPT =
            """
            local time = redis.call('TIME')
            local now = (tonumber(time[1]) * 1000) + math.floor(tonumber(time[2]) / 1000)
            local limit = tonumber(ARGV[1])
            local window = tonumber(ARGV[2])
            redis.call('ZREMRANGEBYSCORE', KEYS[1], '-inf', now - window)
            local count = redis.call('ZCARD', KEYS[1])
            if count >= limit then
                local oldest = redis.call('ZRANGE', KEYS[1], 0, 0, 'WITHSCORES')
                local retryAfter = math.max(1, tonumber(oldest[2]) + window - now)
                return {0, 0, retryAfter}
            end
            if ARGV[4] == '1' then
                redis.call('ZADD', KEYS[1], now, ARGV[3])
                redis.call('PEXPIRE', KEYS[1], window)
                count = count + 1
            end
            return {1, limit - count, 0}
            """.trimIndent()

        val ACQUIRE_SCRIPT =
            """
            local time = redis.call('TIME')
            local now = (tonumber(time[1]) * 1000) + math.floor(tonumber(time[2]) / 1000)
            local limit = tonumber(ARGV[1])
            local leaseTtl = tonumber(ARGV[2])
            redis.call('ZREMRANGEBYSCORE', KEYS[1], '-inf', now)
            local count = redis.call('ZCARD', KEYS[1])
            if count >= limit then
                local oldest = redis.call('ZRANGE', KEYS[1], 0, 0, 'WITHSCORES')
                local retryAfter = math.max(1, tonumber(oldest[2]) - now)
                return {0, 0, retryAfter, ''}
            end
            redis.call('ZADD', KEYS[1], now + leaseTtl, ARGV[3])
            redis.call('PEXPIRE', KEYS[1], leaseTtl)
            return {1, limit - count - 1, 0, ARGV[3]}
            """.trimIndent()

        val RENEW_SCRIPT =
            """
            local time = redis.call('TIME')
            local now = (tonumber(time[1]) * 1000) + math.floor(tonumber(time[2]) / 1000)
            local leaseTtl = tonumber(ARGV[1])
            redis.call('ZREMRANGEBYSCORE', KEYS[1], '-inf', now)
            if not redis.call('ZSCORE', KEYS[1], ARGV[2]) then
                return 0
            end
            redis.call('ZADD', KEYS[1], now + leaseTtl, ARGV[2])
            redis.call('PEXPIRE', KEYS[1], leaseTtl)
            return 1
            """.trimIndent()

        val RELEASE_SCRIPT =
            """
            redis.call('ZREM', KEYS[1], ARGV[1])
            if redis.call('ZCARD', KEYS[1]) == 0 then
                redis.call('DEL', KEYS[1])
            end
            return 1
            """.trimIndent()
    }
}
