package com.takeres.janus.chat.presentation.rest.v1

import com.fasterxml.jackson.databind.ObjectMapper
import com.takeres.janus.chat.application.get.GetChat
import com.takeres.janus.chat.application.port.ChatRepository
import com.takeres.janus.chat.domain.Chat
import com.takeres.janus.chat.domain.ChatId
import com.takeres.janus.chat.domain.UserMessage
import com.takeres.janus.chat.infrastructure.stream.AgentRunEventStream
import com.takeres.janus.identity.application.port.AuthenticatedUser
import com.takeres.janus.identity.domain.EmailAddress
import com.takeres.janus.identity.domain.PasswordHash
import com.takeres.janus.identity.domain.UserAccount
import com.takeres.janus.identity.domain.UserId
import com.takeres.janus.ratelimit.application.ApiRateLimiter
import com.takeres.janus.ratelimit.application.RateLimitLease
import com.takeres.janus.ratelimit.application.RateLimitPolicy
import com.takeres.janus.ratelimit.application.RateLimitSubject
import io.smallrye.common.annotation.Blocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class ChatEventResourceTest {
    @Test
    fun `has an unambiguous constructor for CDI injection`() {
        assertEquals(1, ChatEventResource::class.java.declaredConstructors.size)
    }

    @Test
    fun `does not mark the unbounded SSE stream as blocking`() {
        val eventsMethod = ChatEventResource::class.java.getMethod("events", UUID::class.java)

        assertNull(eventsMethod.getAnnotation(Blocking::class.java))
    }

    @Test
    fun `runs only the ownership lookup on the worker pool`() {
        val owner = account()
        val chat = chat(owner.id)
        val lookupThread = AtomicReference<Thread?>()
        val lookupFinished = CountDownLatch(1)
        val repository = RecordingChatRepository(chat, lookupThread, lookupFinished)
        val rateLimiter = RecordingRateLimiter()
        val resource =
            ChatEventResource(
                GetChat(FixedAuthenticatedUser(owner), repository),
                AgentRunEventStream(),
                ObjectMapper(),
                rateLimiter,
                HEARTBEAT_INTERVAL,
            )
        val subscribingThread = Thread.currentThread()

        val stream = resource.events(chat.id.value)

        assertNull(lookupThread.get())
        val subscription = stream.subscribe().with({}, { error -> throw AssertionError(error) })
        assertTrue(lookupFinished.await(5, TimeUnit.SECONDS))
        assertNotNull(lookupThread.get())
        assertNotEquals(subscribingThread, lookupThread.get())
        assertTrue(rateLimiter.acquired.await(5, TimeUnit.SECONDS))
        assertEquals(RateLimitPolicy.SSE_CONNECTION, rateLimiter.acquiredPolicy.get())
        assertEquals("user:${owner.id.value}", rateLimiter.acquiredSubject.get()?.value)
        assertEquals(owner.id.value, rateLimiter.acquiredSubject.get()?.ownerId)
        subscription.cancel()
    }

    @Test
    fun `releases the user SSE lease when the client disconnects`() {
        val owner = account()
        val chat = chat(owner.id)
        val rateLimiter = RecordingRateLimiter()
        val resource = resource(owner, chat, rateLimiter)

        val subscription = resource.events(chat.id.value).subscribe().with({}, { error -> throw AssertionError(error) })

        assertTrue(rateLimiter.acquired.await(5, TimeUnit.SECONDS))
        val cancellationThread = Thread(subscription::cancel, "vert.x-eventloop-test")
        cancellationThread.start()
        cancellationThread.join(TimeUnit.SECONDS.toMillis(5))
        assertTrue(rateLimiter.lease.closed.await(5, TimeUnit.SECONDS))
        assertEquals(1, rateLimiter.lease.closeCount.get())
        assertNotEquals(cancellationThread, rateLimiter.lease.closeThread.get())
    }

    @Test
    fun `renews the user SSE lease on a heartbeat`() {
        val owner = account()
        val chat = chat(owner.id)
        val rateLimiter = RecordingRateLimiter()
        val resource = resource(owner, chat, rateLimiter)
        val heartbeatReceived = CountDownLatch(1)

        val subscription =
            resource
                .leaseRenewals(rateLimiter.lease, Duration.ofMillis(10))
                .subscribe()
                .with({ heartbeatReceived.countDown() }, { error -> throw AssertionError(error) })

        assertTrue(heartbeatReceived.await(5, TimeUnit.SECONDS))
        subscription.cancel()
        assertTrue(rateLimiter.lease.renewCount.get() >= 1)
        assertTrue(
            rateLimiter.lease.renewThread
                .get()
                ?.name
                ?.startsWith("vert.x-eventloop") == false,
        )
    }

    @Test
    fun `runs a blocking lease renewal away from the subscriber thread`() {
        val owner = account()
        val chat = chat(owner.id)
        val rateLimiter = RecordingRateLimiter()
        val resource = resource(owner, chat, rateLimiter)
        val renewed = CountDownLatch(1)
        val renewalTick = AtomicReference<Long?>()
        val subscriberThread = Thread.currentThread()

        resource
            .renewLeaseOnWorker(rateLimiter.lease, 42L)
            .subscribe()
            .with(
                { tick ->
                    renewalTick.set(tick)
                    renewed.countDown()
                },
                { error -> throw AssertionError(error) },
            )

        assertTrue(renewed.await(5, TimeUnit.SECONDS))
        assertEquals(42L, renewalTick.get())
        assertNotEquals(subscriberThread, rateLimiter.lease.renewThread.get())
    }

    private fun resource(
        owner: UserAccount,
        chat: Chat,
        rateLimiter: ApiRateLimiter,
    ): ChatEventResource =
        ChatEventResource(
            GetChat(
                FixedAuthenticatedUser(owner),
                RecordingChatRepository(chat, AtomicReference(), CountDownLatch(0)),
            ),
            AgentRunEventStream(),
            ObjectMapper(),
            rateLimiter,
            HEARTBEAT_INTERVAL,
        )

    private class FixedAuthenticatedUser(
        private val account: UserAccount,
    ) : AuthenticatedUser {
        override fun account(): UserAccount = account
    }

    private class RecordingChatRepository(
        private val chat: Chat,
        private val lookupThread: AtomicReference<Thread?>,
        private val lookupFinished: CountDownLatch,
    ) : ChatRepository {
        override fun findAllByOwnerId(ownerId: UserId): List<Chat> = error("Not used")

        override fun findByIdAndOwnerId(
            id: ChatId,
            ownerId: UserId,
        ): Chat? {
            lookupThread.set(Thread.currentThread())
            lookupFinished.countDown()
            return chat.takeIf { it.id == id && it.ownerId == ownerId }
        }

        override fun create(chat: Chat) = error("Not used")

        override fun rename(chat: Chat): Boolean = error("Not used")

        override fun delete(
            id: ChatId,
            ownerId: UserId,
        ): Boolean = error("Not used")

        override fun addMessage(
            chat: Chat,
            message: UserMessage,
        ): Boolean = error("Not used")
    }

    private class RecordingRateLimiter : ApiRateLimiter {
        val lease = RecordingLease()
        val acquired = CountDownLatch(1)
        val acquiredPolicy = AtomicReference<RateLimitPolicy?>()
        val acquiredSubject = AtomicReference<RateLimitSubject?>()

        override fun consume(
            policy: RateLimitPolicy,
            subject: RateLimitSubject,
        ) = error("Not used")

        override fun ensureAllowed(
            policy: RateLimitPolicy,
            subject: RateLimitSubject,
        ) = error("Not used")

        override fun reset(
            policy: RateLimitPolicy,
            subject: RateLimitSubject,
        ) = error("Not used")

        override fun acquire(
            policy: RateLimitPolicy,
            subject: RateLimitSubject,
        ): RateLimitLease {
            acquiredPolicy.set(policy)
            acquiredSubject.set(subject)
            acquired.countDown()
            return lease
        }
    }

    private class RecordingLease : RateLimitLease {
        val renewCount = AtomicInteger()
        val closeCount = AtomicInteger()
        val closed = CountDownLatch(1)
        val renewThread = AtomicReference<Thread?>()
        val closeThread = AtomicReference<Thread?>()

        override fun renew(): Boolean {
            renewThread.set(Thread.currentThread())
            renewCount.incrementAndGet()
            return true
        }

        override fun close() {
            closeThread.set(Thread.currentThread())
            closeCount.incrementAndGet()
            closed.countDown()
        }
    }

    private companion object {
        val HEARTBEAT_INTERVAL: Duration = Duration.ofSeconds(30)

        fun account(): UserAccount =
            UserAccount(
                id = UserId(UUID.randomUUID()),
                email = requireNotNull(EmailAddress.parse("owner@example.com")),
                passwordHash = PasswordHash("hash"),
                createdAt = Instant.EPOCH,
            )

        fun chat(ownerId: UserId): Chat =
            Chat(
                id = ChatId(UUID.randomUUID()),
                ownerId = ownerId,
                name = "Chat",
                messages = emptyList(),
                createdAt = Instant.EPOCH,
                updatedAt = Instant.EPOCH,
            )
    }
}
