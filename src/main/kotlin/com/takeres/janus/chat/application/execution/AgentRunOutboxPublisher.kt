package com.takeres.janus.chat.application.execution

import com.takeres.janus.chat.application.port.AgentRunOutboxRepository
import com.takeres.janus.chat.application.port.PendingAgentRunDispatch
import jakarta.enterprise.context.ApplicationScoped
import jakarta.transaction.Transactional
import java.time.Clock
import java.time.Instant

@ApplicationScoped
class AgentRunOutboxPublisher(
    private val outbox: AgentRunOutboxRepository,
) {
    @Transactional
    fun pending(limit: Int): List<PendingAgentRunDispatch> =
        outbox.findDue(
            availableAt = Instant.now(Clock.systemUTC()),
            limit = limit,
        )

    @Transactional
    fun markPublished(event: PendingAgentRunDispatch): Boolean {
        val publishedAt = Instant.now(Clock.systemUTC())
        return outbox.markPublished(event.eventId, publishedAt)
    }
}
