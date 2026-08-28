package com.takeres.janus.chat.application.port

import com.takeres.janus.agent.domain.AgentId
import com.takeres.janus.chat.domain.AgentRunId
import com.takeres.janus.chat.domain.ChatId
import com.takeres.janus.identity.domain.UserId
import java.time.Instant
import java.util.UUID

data class PendingAgentRunDispatch(
    val eventId: UUID,
    val agentRunId: AgentRunId,
    val chatId: ChatId,
    val agentId: AgentId,
    val ownerId: UserId,
    val createdAt: Instant,
)

interface AgentRunOutboxRepository {
    fun findDue(
        availableAt: Instant,
        limit: Int,
    ): List<PendingAgentRunDispatch>

    fun markPublished(
        eventId: UUID,
        publishedAt: Instant,
    ): Boolean
}
