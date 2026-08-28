package com.takeres.janus.chat.infrastructure.persistence

import com.takeres.janus.agent.domain.AgentId
import com.takeres.janus.chat.application.port.AgentRunRepository
import com.takeres.janus.chat.domain.AgentRun
import com.takeres.janus.chat.domain.AgentRunId
import com.takeres.janus.chat.domain.AgentRunRetryKind
import com.takeres.janus.chat.domain.AgentRunStatus
import com.takeres.janus.chat.domain.ChatId
import com.takeres.janus.chat.domain.ChatMessageId
import com.takeres.janus.identity.domain.UserId
import io.quarkus.hibernate.orm.panache.kotlin.PanacheRepositoryBase
import jakarta.enterprise.context.ApplicationScoped
import jakarta.persistence.EntityManager
import jakarta.persistence.LockModeType
import jakarta.transaction.Transactional
import java.time.Instant
import java.util.UUID

@ApplicationScoped
@Transactional
@Suppress("TooManyFunctions")
class PostgresAgentRunRepository(
    private val entityManager: EntityManager,
) : PanacheRepositoryBase<AgentRunJpaEntity, Long>,
    AgentRunRepository {
    override fun findById(id: AgentRunId): AgentRun? = findEntity(id)?.let(::toDomain)

    override fun findByIdAndOwnerId(
        id: AgentRunId,
        ownerId: UserId,
    ): AgentRun? =
        find("publicUuid = ?1 and ownerUserId = ?2", id.value, ownerId.value)
            .firstResult()
            ?.let(::toDomain)

    override fun findResumableThreadId(
        chatId: ChatId,
        agentId: AgentId,
        ownerId: UserId,
    ): String? =
        entityManager
            .createNativeQuery(
                """
                SELECT ar.provider_thread_id
                FROM agent_run ar
                JOIN chat_message cm
                    ON cm.id = ar.message_id AND cm.owner_user_id = ar.owner_user_id
                JOIN chat c
                    ON c.id = cm.chat_id AND c.owner_user_id = cm.owner_user_id
                WHERE c.uuid = :chatUuid
                  AND ar.agent_uuid = :agentUuid
                  AND ar.owner_user_id = :ownerUserId
                  AND ar.provider_thread_resumable = TRUE
                  AND ar.status IN ('COMPLETED', 'FAILED', 'CANCELLED')
                ORDER BY ar.id DESC
                LIMIT 1
                """.trimIndent(),
            ).setParameter("chatUuid", chatId.value)
            .setParameter("agentUuid", agentId.value)
            .setParameter("ownerUserId", ownerId.value)
            .resultList
            .firstOrNull() as String?

    @Suppress("ReturnCount")
    override fun createRetry(
        sourceId: AgentRunId,
        retry: AgentRun,
        availableAt: Instant,
    ): AgentRun? {
        val source = findEntityForRetry(sourceId) ?: return null
        if (source.ownerUserId != retry.ownerId.value) return null
        val sourceInternalId = requireNotNull(source.internalId) { "Persisted source run is missing its internal ID" }
        val messageInternalId =
            requireNotNull(source.messageInternalId) { "Persisted source run is missing its message ID" }
        val agentInternalId = requireNotNull(source.agentInternalId) { "Persisted source run is missing its agent ID" }
        check(source.publicUuid == retry.retryOfId?.value) { "Retry must reference its persisted source run" }
        check(source.agentPublicUuid == retry.agentId.value) { "Retry must preserve its source agent" }
        if (retry.retryKind == AgentRunRetryKind.AUTOMATIC) {
            find(
                "retryOfAgentRunInternalId = ?1 and retryKind = ?2",
                sourceInternalId,
                AgentRunRetryKind.AUTOMATIC.name,
            ).firstResult()?.let { existing -> return toDomain(existing) }
        }

        val entity =
            AgentRunPersistenceMapper.toEntity(
                run = retry,
                messageInternalId = messageInternalId,
                agentInternalId = agentInternalId,
                retryOfAgentRunInternalId = sourceInternalId,
            )
        persist(entity)
        flush()
        entityManager.persist(
            AgentRunOutboxJpaEntity(
                publicUuid = UUID.randomUUID(),
                agentRunInternalId =
                    requireNotNull(entity.internalId) { "Persisted agent run retry is missing its internal ID" },
                agentRunPublicUuid = retry.id.value,
                ownerUserId = retry.ownerId.value,
                eventType = AGENT_RUN_REQUESTED_EVENT,
                createdAt = retry.createdAt,
                availableAt = availableAt,
            ),
        )
        entityManager.flush()
        return retry
    }

    override fun claimQueued(
        id: AgentRunId,
        startedAt: Instant,
    ): AgentRun? {
        val updated =
            entityManager
                .createQuery(
                    """
                    update AgentRunJpaEntity
                    set status = :running, startedAt = :startedAt
                    where publicUuid = :uuid and status = :queued
                    """.trimIndent(),
                ).setParameter("running", AgentRunStatus.RUNNING.name)
                .setParameter("startedAt", startedAt)
                .setParameter("uuid", id.value)
                .setParameter("queued", AgentRunStatus.QUEUED.name)
                .executeUpdate()
        return updatedRun(id, updated)
    }

    override fun updateOutput(
        id: AgentRunId,
        outputText: String,
    ): AgentRun? {
        val updated =
            entityManager
                .createQuery(
                    """
                    update AgentRunJpaEntity
                    set outputText = :outputText
                    where publicUuid = :uuid and status = :running
                    """.trimIndent(),
                ).setParameter("outputText", outputText)
                .setParameter("uuid", id.value)
                .setParameter("running", AgentRunStatus.RUNNING.name)
                .executeUpdate()
        return updatedRun(id, updated)
    }

    override fun recordProviderExecution(
        id: AgentRunId,
        threadId: String,
        turnId: String,
    ): AgentRun? {
        require(threadId.isNotBlank()) { "Provider thread ID must not be blank" }
        require(turnId.isNotBlank()) { "Provider turn ID must not be blank" }
        val updated =
            entityManager
                .createQuery(
                    """
                    update AgentRunJpaEntity
                    set providerThreadId = :threadId,
                        providerTurnId = :turnId,
                        providerThreadResumable = true
                    where publicUuid = :uuid and status in (:recordable)
                    """.trimIndent(),
                ).setParameter("threadId", threadId)
                .setParameter("turnId", turnId)
                .setParameter("uuid", id.value)
                .setParameter(
                    "recordable",
                    listOf(AgentRunStatus.RUNNING.name, AgentRunStatus.CANCELLED.name),
                ).executeUpdate()
        return updatedRun(id, updated)
    }

    override fun complete(
        id: AgentRunId,
        outputText: String,
        completedAt: Instant,
    ): AgentRun? {
        val updated =
            entityManager
                .createQuery(
                    """
                    update AgentRunJpaEntity
                    set status = :completed, outputText = :outputText, completedAt = :completedAt
                    where publicUuid = :uuid and status = :running
                    """.trimIndent(),
                ).setParameter("completed", AgentRunStatus.COMPLETED.name)
                .setParameter("outputText", outputText)
                .setParameter("completedAt", completedAt)
                .setParameter("uuid", id.value)
                .setParameter("running", AgentRunStatus.RUNNING.name)
                .executeUpdate()
        return updatedRun(id, updated)
    }

    override fun fail(
        id: AgentRunId,
        outputText: String,
        errorCode: String,
        errorMessage: String,
        completedAt: Instant,
    ): AgentRun? {
        require(errorCode.isNotBlank()) { "Agent run error code must not be blank" }
        require(errorMessage.isNotBlank()) { "Agent run error message must not be blank" }
        val updated =
            entityManager
                .createQuery(
                    """
                    update AgentRunJpaEntity
                    set status = :failed,
                        outputText = :outputText,
                        errorCode = :errorCode,
                        errorMessage = :errorMessage,
                        completedAt = :completedAt
                    where publicUuid = :uuid and status = :running
                    """.trimIndent(),
                ).setParameter("failed", AgentRunStatus.FAILED.name)
                .setParameter("outputText", outputText)
                .setParameter("errorCode", errorCode)
                .setParameter("errorMessage", errorMessage)
                .setParameter("completedAt", completedAt)
                .setParameter("uuid", id.value)
                .setParameter("running", AgentRunStatus.RUNNING.name)
                .executeUpdate()
        return updatedRun(id, updated)
    }

    override fun cancel(
        id: AgentRunId,
        completedAt: Instant,
    ): AgentRun? {
        val updated =
            entityManager
                .createQuery(
                    """
                    update AgentRunJpaEntity
                    set status = :cancelled, completedAt = :completedAt
                    where publicUuid = :uuid and status in (:cancellable)
                    """.trimIndent(),
                ).setParameter("cancelled", AgentRunStatus.CANCELLED.name)
                .setParameter("completedAt", completedAt)
                .setParameter("uuid", id.value)
                .setParameter(
                    "cancellable",
                    listOf(AgentRunStatus.QUEUED.name, AgentRunStatus.RUNNING.name),
                ).executeUpdate()
        return updatedRun(id, updated)
    }

    private fun updatedRun(
        id: AgentRunId,
        updated: Int,
    ): AgentRun? {
        if (updated != 1) return null
        entityManager.clear()
        return findById(id)
    }

    private fun findEntity(id: AgentRunId): AgentRunJpaEntity? = find("publicUuid", id.value).firstResult()

    private fun findEntityForRetry(id: AgentRunId): AgentRunJpaEntity? =
        entityManager
            .createQuery(
                "select agentRun from AgentRunJpaEntity agentRun where agentRun.publicUuid = :uuid",
                AgentRunJpaEntity::class.java,
            ).setParameter("uuid", id.value)
            .setLockMode(LockModeType.PESSIMISTIC_WRITE)
            .resultList
            .firstOrNull()

    private fun toDomain(entity: AgentRunJpaEntity): AgentRun {
        val row =
            entityManager
                .createNativeQuery(
                    """
                    SELECT c.uuid AS chat_uuid, cm.uuid AS message_uuid
                    FROM chat_message cm
                    JOIN chat c ON c.id = cm.chat_id AND c.owner_user_id = cm.owner_user_id
                    WHERE cm.id = :messageId AND cm.owner_user_id = :ownerUserId
                    """.trimIndent(),
                ).setParameter("messageId", entity.messageInternalId)
                .setParameter("ownerUserId", entity.ownerUserId)
                .singleResult as Array<*>
        return AgentRunPersistenceMapper.toDomain(
            entity = entity,
            chatId = ChatId(row[0] as UUID),
            messageId = ChatMessageId(row[1] as UUID),
        )
    }

    private companion object {
        const val AGENT_RUN_REQUESTED_EVENT = "AGENT_RUN_REQUESTED"
    }
}
