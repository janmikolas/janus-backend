package com.takeres.janus.chat.presentation.rest.v1

import com.fasterxml.jackson.databind.ObjectMapper
import com.takeres.janus.chat.application.get.GetChat
import com.takeres.janus.chat.domain.ChatId
import com.takeres.janus.chat.infrastructure.stream.AgentRunEventStream
import com.takeres.janus.identity.domain.UserId
import com.takeres.janus.ratelimit.application.ApiRateLimiter
import com.takeres.janus.ratelimit.application.RateLimitLease
import com.takeres.janus.ratelimit.application.RateLimitPolicy
import com.takeres.janus.ratelimit.application.RateLimitSubject
import io.quarkus.security.Authenticated
import io.smallrye.mutiny.Multi
import io.smallrye.mutiny.Uni
import io.smallrye.mutiny.infrastructure.Infrastructure
import jakarta.ws.rs.GET
import jakarta.ws.rs.Path
import jakarta.ws.rs.PathParam
import jakarta.ws.rs.Produces
import jakarta.ws.rs.core.Context
import jakarta.ws.rs.core.MediaType
import jakarta.ws.rs.sse.OutboundSseEvent
import jakarta.ws.rs.sse.Sse
import org.eclipse.microprofile.config.inject.ConfigProperty
import java.time.Duration
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

@Path("/v1/chats/{uuid}/events")
class ChatEventResource(
    private val getChat: GetChat,
    private val eventStream: AgentRunEventStream,
    private val objectMapper: ObjectMapper,
    private val rateLimiter: ApiRateLimiter,
    @ConfigProperty(name = "janus.rate-limit.sse.heartbeat-interval", defaultValue = "PT30S")
    private val heartbeatInterval: Duration,
) {
    @Context
    lateinit var sse: Sse

    @GET
    @Authenticated
    @Produces(MediaType.SERVER_SENT_EVENTS)
    fun events(
        @PathParam("uuid") uuid: UUID,
    ): Multi<OutboundSseEvent> {
        val leaseLifecycle = LeaseLifecycle()
        return Uni
            .createFrom()
            .item {
                val chat = getChat.execute(ChatId(uuid))
                val ownerId = chat.ownerId.value
                val lease =
                    rateLimiter.acquire(
                        RateLimitPolicy.SSE_CONNECTION,
                        RateLimitSubject(value = "user:$ownerId", ownerId = ownerId),
                    )
                leaseLifecycle.register(lease)
                RateLimitedChat(
                    chat.id,
                    chat.ownerId,
                    lease,
                )
            }.runSubscriptionOn(Infrastructure.getDefaultWorkerPool())
            .onItem()
            .transformToMulti { limitedChat ->
                Multi
                    .createBy()
                    .merging()
                    .streams(agentRunEvents(limitedChat), leaseHeartbeats(limitedChat.lease))
            }.onTermination()
            .call { closeLeaseOnWorker(leaseLifecycle) }
    }

    private fun agentRunEvents(limitedChat: RateLimitedChat): Multi<OutboundSseEvent> =
        eventStream.subscribe(limitedChat.chatId, limitedChat.ownerId).map { run ->
            sse
                .newEventBuilder()
                .name("agent-run")
                .mediaType(MediaType.APPLICATION_JSON_TYPE)
                .data(String::class.java, objectMapper.writeValueAsString(AgentRunResponse.from(run)))
                .build()
        }

    private fun leaseHeartbeats(lease: RateLimitLease): Multi<OutboundSseEvent> =
        leaseRenewals(lease, heartbeatInterval).map {
            sse.newEventBuilder().comment("keep-alive").build()
        }

    internal fun leaseRenewals(
        lease: RateLimitLease,
        interval: Duration,
    ): Multi<Long> =
        Multi
            .createFrom()
            .ticks()
            .every(interval)
            .onItem()
            .transformToUniAndConcatenate { tick -> renewLeaseOnWorker(lease, tick) }

    internal fun renewLeaseOnWorker(
        lease: RateLimitLease,
        tick: Long,
    ): Uni<Long> =
        Uni
            .createFrom()
            .item {
                check(lease.renew()) { "The SSE rate-limit lease could not be renewed." }
                tick
            }.runSubscriptionOn(Infrastructure.getDefaultWorkerPool())

    private fun closeLeaseOnWorker(leaseLifecycle: LeaseLifecycle): Uni<Void> =
        Uni
            .createFrom()
            .item { leaseLifecycle.close() }
            .runSubscriptionOn(Infrastructure.getDefaultWorkerPool())
            .replaceWithVoid()

    private data class RateLimitedChat(
        val chatId: ChatId,
        val ownerId: UserId,
        val lease: RateLimitLease,
    )

    private class LeaseLifecycle {
        private val terminated = AtomicBoolean()
        private val lease = AtomicReference<RateLimitLease?>()

        fun register(acquiredLease: RateLimitLease) {
            check(lease.compareAndSet(null, acquiredLease)) { "An SSE rate-limit lease is already registered." }
            if (terminated.get()) {
                lease.getAndSet(null)?.close()
            }
        }

        fun close() {
            terminated.set(true)
            lease.getAndSet(null)?.close()
        }
    }
}
