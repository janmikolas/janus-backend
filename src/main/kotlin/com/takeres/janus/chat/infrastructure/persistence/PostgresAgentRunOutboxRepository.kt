package com.takeres.janus.chat.infrastructure.persistence

import com.takeres.janus.agent.domain.AgentId
import com.takeres.janus.chat.application.port.AgentRunOutboxRepository
import com.takeres.janus.chat.application.port.PendingAgentRunDispatch
import com.takeres.janus.chat.domain.AgentRunId
import com.takeres.janus.chat.domain.ChatId
import com.takeres.janus.identity.domain.UserId
import io.quarkus.hibernate.orm.panache.kotlin.PanacheRepositoryBase
import jakarta.enterprise.context.ApplicationScoped
import jakarta.persistence.EntityManager
import jakarta.persistence.Tuple
import jakarta.transaction.Transactional
import java.time.Instant
import java.util.UUID

@ApplicationScoped
@Transactional
class PostgresAgentRunOutboxRepository(
    private val entityManager: EntityManager,
) : PanacheRepositoryBase<AgentRunOutboxJpaEntity, Long>,
    AgentRunOutboxRepository {
    override fun findDue(
        availableAt: Instant,
        limit: Int,
    ): List<PendingAgentRunDispatch> {
        require(limit in 1..MAXIMUM_BATCH_SIZE) { "Outbox batch size must be between 1 and $MAXIMUM_BATCH_SIZE" }
        return entityManager
            .createQuery(
                """
                select
                    outbox as outboxEvent,
                    chat.publicUuid as chatId,
                    agentRun.agentPublicUuid as agentId
                from AgentRunOutboxJpaEntity outbox,
                    AgentRunJpaEntity agentRun,
                    ChatMessageJpaEntity message,
                    ChatJpaEntity chat
                where outbox.publishedAt is null
                    and outbox.availableAt <= :availableAt
                    and agentRun.internalId = outbox.agentRunInternalId
                    and message.internalId = agentRun.messageInternalId
                    and chat.internalId = message.chatInternalId
                order by outbox.availableAt, outbox.internalId
                """.trimIndent(),
                Tuple::class.java,
            ).setParameter("availableAt", availableAt)
            .setMaxResults(limit)
            .resultList
            .map(::toDispatch)
    }

    override fun markPublished(
        eventId: UUID,
        publishedAt: Instant,
    ): Boolean =
        entityManager
            .createQuery(
                """
                update AgentRunOutboxJpaEntity
                set publishedAt = :publishedAt
                where publicUuid = :uuid and publishedAt is null
                """.trimIndent(),
            ).setParameter("publishedAt", publishedAt)
            .setParameter("uuid", eventId)
            .executeUpdate() == 1

    private fun toDispatch(row: Tuple): PendingAgentRunDispatch {
        val entity = row.get("outboxEvent", AgentRunOutboxJpaEntity::class.java)
        return PendingAgentRunDispatch(
            eventId = requireNotNull(entity.publicUuid) { "Persisted outbox event is missing its UUID" },
            agentRunId =
                AgentRunId(
                    requireNotNull(entity.agentRunPublicUuid) {
                        "Persisted outbox event is missing its agent run UUID"
                    },
                ),
            chatId =
                ChatId(
                    requireNotNull(row.get("chatId", UUID::class.java)) {
                        "Persisted outbox event is missing its chat UUID"
                    },
                ),
            agentId =
                AgentId(
                    requireNotNull(row.get("agentId", UUID::class.java)) {
                        "Persisted outbox event is missing its agent UUID"
                    },
                ),
            ownerId =
                UserId(
                    requireNotNull(entity.ownerUserId) {
                        "Persisted outbox event is missing its owner"
                    },
                ),
            createdAt = entity.createdAt,
        )
    }

    private companion object {
        const val MAXIMUM_BATCH_SIZE = 1_000
    }
}
