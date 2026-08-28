package com.takeres.janus.ratelimit.infrastructure

import com.takeres.janus.ratelimit.application.ApiRateLimiter
import com.takeres.janus.ratelimit.application.RateLimitExceededException
import com.takeres.janus.ratelimit.application.RateLimitLease
import com.takeres.janus.ratelimit.application.RateLimitPolicy
import com.takeres.janus.ratelimit.application.RateLimitSubject
import com.takeres.janus.ratelimit.application.RateLimitUnavailableException
import com.takeres.janus.ratelimit.application.port.RateLimitAuditEvent
import com.takeres.janus.ratelimit.application.port.RateLimitAuditLogger
import com.takeres.janus.ratelimit.application.port.RateLimitAuditOperation
import com.takeres.janus.ratelimit.application.port.RateLimitAuditOutcome
import com.takeres.janus.ratelimit.application.port.RateLimitDecision
import com.takeres.janus.ratelimit.application.port.RateLimitStore
import com.takeres.janus.ratelimit.infrastructure.configuration.ConfiguredRateLimit
import com.takeres.janus.ratelimit.infrastructure.configuration.RateLimitConfiguration
import com.takeres.janus.ratelimit.infrastructure.configuration.limitFor
import com.takeres.janus.ratelimit.infrastructure.security.RateLimitSubjectHasher
import jakarta.enterprise.context.ApplicationScoped
import org.jboss.logging.Logger
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.ceil

@ApplicationScoped
class DefaultApiRateLimiter(
    private val store: RateLimitStore,
    private val auditLogger: RateLimitAuditLogger,
    private val subjectHasher: RateLimitSubjectHasher,
    private val configuration: RateLimitConfiguration,
) : ApiRateLimiter {
    override fun consume(
        policy: RateLimitPolicy,
        subject: RateLimitSubject,
    ) {
        if (!configuration.enabled()) return
        evaluate(policy, subject, RateLimitAuditOperation.CONSUME) { key, configured ->
            store.consume(key, configured.limit, configured.window)
        }
    }

    override fun ensureAllowed(
        policy: RateLimitPolicy,
        subject: RateLimitSubject,
    ) {
        if (!configuration.enabled()) return
        evaluate(policy, subject, RateLimitAuditOperation.INSPECT) { key, configured ->
            store.inspect(key, configured.limit, configured.window)
        }
    }

    override fun reset(
        policy: RateLimitPolicy,
        subject: RateLimitSubject,
    ) {
        if (!configuration.enabled()) return
        val subjectHash = subjectHasher.hash(subject.value)
        val configured = configuration.limitFor(policy)
        try {
            store.reset(redisKey(policy, subjectHash))
            audit(
                policy = policy,
                operation = RateLimitAuditOperation.RESET,
                outcome = RateLimitAuditOutcome.SUCCEEDED,
                subject = subject,
                subjectHash = subjectHash,
                configured = configured,
            )
        } catch (exception: RateLimitUnavailableException) {
            auditError(policy, RateLimitAuditOperation.RESET, subject, subjectHash, configured)
            throw exception
        }
    }

    override fun acquire(
        policy: RateLimitPolicy,
        subject: RateLimitSubject,
    ): RateLimitLease {
        if (!configuration.enabled()) return NoOpRateLimitLease
        require(policy == RateLimitPolicy.SSE_CONNECTION) { "Only an SSE connection policy can acquire a lease" }
        val configured = configuration.limitFor(policy)
        val subjectHash = subjectHasher.hash(subject.value)
        val key = redisKey(policy, subjectHash)
        val decision =
            try {
                store.acquire(key, configured.limit, configured.window)
            } catch (exception: RateLimitUnavailableException) {
                auditError(policy, RateLimitAuditOperation.ACQUIRE, subject, subjectHash, configured)
                throw exception
            }
        audit(
            policy = policy,
            operation = RateLimitAuditOperation.ACQUIRE,
            outcome = if (decision.allowed) RateLimitAuditOutcome.ALLOWED else RateLimitAuditOutcome.DENIED,
            subject = subject,
            subjectHash = subjectHash,
            configured = configured,
            remaining = decision.remaining,
            retryAfter = decision.retryAfter,
        )
        if (!decision.allowed || decision.leaseId == null) {
            throw RateLimitExceededException(policy, configured.limit, decision.retryAfter)
        }
        return RedisRateLimitLease(
            store = store,
            key = key,
            leaseId = decision.leaseId,
            configured = configured,
            policy = policy,
            subject = subject,
            subjectHash = subjectHash,
        )
    }

    private fun evaluate(
        policy: RateLimitPolicy,
        subject: RateLimitSubject,
        operation: RateLimitAuditOperation,
        evaluate: (String, ConfiguredRateLimit) -> RateLimitDecision,
    ) {
        val configured = configuration.limitFor(policy)
        val subjectHash = subjectHasher.hash(subject.value)
        val decision =
            try {
                evaluate(redisKey(policy, subjectHash), configured)
            } catch (exception: RateLimitUnavailableException) {
                auditError(policy, operation, subject, subjectHash, configured)
                throw exception
            }
        audit(
            policy = policy,
            operation = operation,
            outcome = if (decision.allowed) RateLimitAuditOutcome.ALLOWED else RateLimitAuditOutcome.DENIED,
            subject = subject,
            subjectHash = subjectHash,
            configured = configured,
            remaining = decision.remaining,
            retryAfter = decision.retryAfter,
        )
        if (!decision.allowed) {
            throw RateLimitExceededException(policy, configured.limit, decision.retryAfter)
        }
    }

    private fun redisKey(
        policy: RateLimitPolicy,
        subjectHash: String,
    ): String = "${configuration.redis().keyPrefix().trimEnd(':')}:${policy.externalName}:{$subjectHash}"

    private fun auditError(
        policy: RateLimitPolicy,
        operation: RateLimitAuditOperation,
        subject: RateLimitSubject,
        subjectHash: String,
        configured: ConfiguredRateLimit,
    ) {
        audit(
            policy = policy,
            operation = operation,
            outcome = RateLimitAuditOutcome.ERROR,
            subject = subject,
            subjectHash = subjectHash,
            configured = configured,
        )
    }

    private fun audit(
        policy: RateLimitPolicy,
        operation: RateLimitAuditOperation,
        outcome: RateLimitAuditOutcome,
        subject: RateLimitSubject,
        subjectHash: String,
        configured: ConfiguredRateLimit,
        remaining: Int? = null,
        retryAfter: Duration? = null,
    ) {
        auditLogger.record(
            RateLimitAuditEvent(
                id = UUID.randomUUID(),
                policy = policy,
                operation = operation,
                outcome = outcome,
                subjectHash = subjectHash,
                ownerId = subject.ownerId,
                occurredAt = Instant.now(),
                limit = configured.limit,
                windowSeconds = configured.window.ceilSeconds(),
                remaining = remaining,
                retryAfterSeconds = retryAfter?.ceilSeconds(),
            ),
        )
    }

    private inner class RedisRateLimitLease(
        private val store: RateLimitStore,
        private val key: String,
        private val leaseId: String,
        private val configured: ConfiguredRateLimit,
        private val policy: RateLimitPolicy,
        private val subject: RateLimitSubject,
        private val subjectHash: String,
    ) : RateLimitLease {
        private val closed = AtomicBoolean(false)

        override fun renew(): Boolean =
            !closed.get() &&
                try {
                    store.renew(key, leaseId, configured.window)
                } catch (exception: RateLimitUnavailableException) {
                    LOG.warn("Could not renew an SSE rate-limit lease", exception)
                    false
                }

        override fun close() {
            if (!closed.compareAndSet(false, true)) return
            try {
                store.release(key, leaseId)
                audit(
                    policy = policy,
                    operation = RateLimitAuditOperation.RELEASE,
                    outcome = RateLimitAuditOutcome.SUCCEEDED,
                    subject = subject,
                    subjectHash = subjectHash,
                    configured = configured,
                )
            } catch (exception: RateLimitUnavailableException) {
                LOG.warn("Could not release an SSE rate-limit lease; it will expire automatically", exception)
            }
        }
    }

    private fun Duration.ceilSeconds(): Long = ceil(toMillis() / MILLIS_PER_SECOND).toLong().coerceAtLeast(1)

    private object NoOpRateLimitLease : RateLimitLease {
        override fun renew(): Boolean = true

        override fun close() = Unit
    }

    private companion object {
        val LOG: Logger = Logger.getLogger(DefaultApiRateLimiter::class.java)
        const val MILLIS_PER_SECOND = 1000.0
    }
}
