package com.takeres.janus.ratelimit.integration

import com.takeres.janus.ratelimit.application.port.ConnectionLimitDecision
import com.takeres.janus.ratelimit.application.port.RateLimitDecision
import com.takeres.janus.ratelimit.application.port.RateLimitStore
import io.quarkus.redis.datasource.RedisDataSource
import io.quarkus.test.common.QuarkusTestResource
import io.quarkus.test.junit.QuarkusTest
import jakarta.inject.Inject
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@Tag("integration")
@QuarkusTest
@QuarkusTestResource(value = RateLimitInfrastructureTestResource::class, restrictToAnnotatedClass = true)
class RedisRateLimitStoreTest {
    @Inject
    lateinit var store: RateLimitStore

    @Inject
    lateinit var redis: RedisDataSource

    private val executor = Executors.newFixedThreadPool(CONCURRENT_REQUESTS)

    @BeforeEach
    fun clearRedis() {
        redis.execute("FLUSHDB")
    }

    @AfterEach
    fun stopExecutor() {
        executor.shutdownNow()
    }

    @Test
    fun `sliding window expires and allows a new request`() {
        val key = uniqueKey("expiry")
        val window = Duration.ofMillis(300)

        assertTrue(store.consume(key, 2, window).allowed)
        assertTrue(store.consume(key, 2, window).allowed)
        val denied = store.consume(key, 2, window)

        assertFalse(denied.allowed)
        assertEquals(0, denied.remaining)
        assertTrue(denied.retryAfter > Duration.ZERO)
        assertTrue(denied.retryAfter <= window)

        val afterExpiry = awaitAllowed { store.inspect(key, 2, window) }
        assertEquals(2, afterExpiry.remaining)
        assertTrue(store.consume(key, 2, window).allowed)
    }

    @Test
    fun `concurrent requests atomically allow exactly the configured limit`() {
        val key = uniqueKey("atomic")
        val start = CountDownLatch(1)
        val futures =
            (1..CONCURRENT_REQUESTS).map {
                executor.submit(
                    Callable {
                        check(start.await(5, TimeUnit.SECONDS))
                        store.consume(key, CONCURRENT_LIMIT, Duration.ofSeconds(5))
                    },
                )
            }

        start.countDown()
        val decisions = futures.map { it.get(10, TimeUnit.SECONDS) }

        assertEquals(CONCURRENT_LIMIT, decisions.count(RateLimitDecision::allowed))
        assertTrue(decisions.filterNot(RateLimitDecision::allowed).all { it.remaining == 0 })
        assertTrue(decisions.filterNot(RateLimitDecision::allowed).all { it.retryAfter > Duration.ZERO })
    }

    @Test
    fun `connection leases use opaque tokens and release only their own slot`() {
        val key = uniqueKey("leases")
        val ttl = Duration.ofSeconds(2)
        val leases = (1..3).map { store.acquire(key, 3, ttl) }

        assertTrue(leases.all { it.allowed })
        assertTrue(leases.all { it.leaseId != null })
        assertEquals(3, leases.map { it.leaseId }.toSet().size)
        assertFalse(store.acquire(key, 3, ttl).allowed)

        val releasedLease = requireNotNull(leases.first().leaseId)
        store.release(key, releasedLease)
        store.release(key, releasedLease)

        val replacement = store.acquire(key, 3, ttl)
        assertTrue(replacement.allowed)
        assertNotNull(replacement.leaseId)
        assertNotEquals(releasedLease, replacement.leaseId)
        assertFalse(store.renew(key, releasedLease, ttl))
        assertTrue(store.renew(key, requireNotNull(replacement.leaseId), ttl))
    }

    @Test
    fun `expired and renewed connection leases are reclaimed atomically`() {
        val key = uniqueKey("lease-expiry")
        val ttl = Duration.ofMillis(400)
        val firstLease = requireNotNull(store.acquire(key, 1, ttl).leaseId)

        assertFalse(store.acquire(key, 1, ttl).allowed)
        Thread.sleep(200)
        assertTrue(store.renew(key, firstLease, ttl))
        Thread.sleep(250)
        assertFalse(store.acquire(key, 1, ttl).allowed)

        val afterRenewedExpiry = awaitConnectionAllowed { store.acquire(key, 1, ttl) }
        assertTrue(afterRenewedExpiry.allowed)
        assertFalse(store.renew(key, firstLease, ttl))
    }

    private fun awaitAllowed(decision: () -> RateLimitDecision): RateLimitDecision {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
        var current = decision()
        while (!current.allowed && System.nanoTime() < deadline) {
            Thread.sleep(20)
            current = decision()
        }
        assertTrue(current.allowed, "Rate-limit window did not expire")
        return current
    }

    private fun awaitConnectionAllowed(decision: () -> ConnectionLimitDecision): ConnectionLimitDecision {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
        var current = decision()
        while (!current.allowed && System.nanoTime() < deadline) {
            Thread.sleep(20)
            current = decision()
        }
        assertTrue(current.allowed, "Connection lease did not expire")
        return current
    }

    private fun uniqueKey(label: String): String = "integration:$label:${UUID.randomUUID()}"

    private companion object {
        const val CONCURRENT_REQUESTS = 32
        const val CONCURRENT_LIMIT = 7
    }
}
