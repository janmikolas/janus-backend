package com.takeres.janus.chat.infrastructure.persistence

import com.takeres.janus.agent.domain.AgentId
import com.takeres.janus.chat.application.port.ChatRepository
import com.takeres.janus.chat.domain.AgentRun
import com.takeres.janus.chat.domain.Chat
import com.takeres.janus.chat.domain.ChatId
import com.takeres.janus.chat.domain.ChatMessageId
import com.takeres.janus.chat.domain.UserMessage
import com.takeres.janus.identity.domain.UserId
import io.quarkus.hibernate.orm.panache.kotlin.PanacheRepositoryBase
import jakarta.enterprise.context.ApplicationScoped
import jakarta.persistence.EntityManager
import java.util.UUID

@ApplicationScoped
class PostgresChatRepository(
    private val entityManager: EntityManager,
) : PanacheRepositoryBase<ChatJpaEntity, Long>,
    ChatRepository {
    override fun findAllByOwnerId(ownerId: UserId): List<Chat> =
        find("ownerUserId = ?1 order by createdAt, publicUuid", ownerId.value)
            .list()
            .map(ChatPersistenceMapper::toDomain)

    override fun findByIdAndOwnerId(
        id: ChatId,
        ownerId: UserId,
    ): Chat? {
        val entity = findEntity(id, ownerId) ?: return null
        val internalId = requireNotNull(entity.internalId) { "Persisted chat is missing its internal ID" }
        val recipients = findMessageRecipients(internalId, ownerId)
        val messageEntities =
            entityManager
                .createQuery(
                    """
                    from ChatMessageJpaEntity
                    where chatInternalId = :chatId and ownerUserId = :ownerUserId
                    order by createdAt, publicUuid
                    """.trimIndent(),
                    ChatMessageJpaEntity::class.java,
                ).setParameter("chatId", internalId)
                .setParameter("ownerUserId", ownerId.value)
                .resultList
        val messageIds =
            messageEntities.associate { message ->
                requireNotNull(message.internalId) { "Persisted chat message is missing its internal ID" } to
                    ChatMessageId(
                        requireNotNull(message.publicUuid) { "Persisted chat message is missing its public UUID" },
                    )
            }
        val runs = findMessageRuns(id, messageIds, ownerId)
        val messages =
            messageEntities.map { message ->
                val messageId =
                    requireNotNull(message.internalId) {
                        "Persisted chat message is missing its internal ID"
                    }
                ChatPersistenceMapper.toMessageDomain(
                    message,
                    recipients[messageId].orEmpty(),
                    runs[messageId].orEmpty(),
                )
            }
        return ChatPersistenceMapper.toDomain(entity, messages)
    }

    override fun create(chat: Chat) {
        persistAndFlush(ChatPersistenceMapper.toEntity(chat))
    }

    override fun rename(chat: Chat): Boolean {
        val entity = findEntity(chat.id, chat.ownerId) ?: return false
        entity.name = chat.name
        entity.updatedAt = chat.updatedAt
        flush()
        return true
    }

    override fun delete(
        id: ChatId,
        ownerId: UserId,
    ): Boolean = delete("publicUuid = ?1 and ownerUserId = ?2", id.value, ownerId.value) > 0

    override fun addMessage(
        chat: Chat,
        message: UserMessage,
    ): Boolean {
        val chatEntity = findEntity(chat.id, chat.ownerId) ?: return false
        val chatInternalId = requireNotNull(chatEntity.internalId) { "Persisted chat is missing its internal ID" }
        val messageEntity = ChatPersistenceMapper.toMessageEntity(message, chatInternalId, chat.ownerId)
        entityManager.persist(messageEntity)
        entityManager.flush()
        val messageInternalId =
            requireNotNull(messageEntity.internalId) { "Persisted chat message is missing its internal ID" }

        val agentInternalIds =
            message.agentIds.associateWith { agentId ->
                findAgentInternalId(agentId, chat.ownerId)
                    ?: error("Authorized selected agent is unavailable while persisting chat message")
            }
        message.agentIds.forEachIndexed { selectionOrder, agentId ->
            val inserted =
                insertRecipient(messageInternalId, chat.ownerId, agentInternalIds.getValue(agentId), selectionOrder)
            check(inserted == 1) { "Authorized selected agent is unavailable while persisting chat message" }
        }
        message.agentRuns.forEach { run ->
            val runEntity =
                AgentRunPersistenceMapper.toEntity(
                    run = run,
                    messageInternalId = messageInternalId,
                    agentInternalId = agentInternalIds.getValue(run.agentId),
                )
            entityManager.persist(runEntity)
            entityManager.flush()
            entityManager.persist(
                AgentRunOutboxJpaEntity(
                    publicUuid = UUID.randomUUID(),
                    agentRunInternalId =
                        requireNotNull(runEntity.internalId) { "Persisted agent run is missing its internal ID" },
                    agentRunPublicUuid = run.id.value,
                    ownerUserId = run.ownerId.value,
                    eventType = AGENT_RUN_REQUESTED_EVENT,
                    createdAt = run.createdAt,
                ),
            )
        }
        chatEntity.updatedAt = chat.updatedAt
        entityManager.flush()
        return true
    }

    private fun findEntity(
        id: ChatId,
        ownerId: UserId,
    ): ChatJpaEntity? = find("publicUuid = ?1 and ownerUserId = ?2", id.value, ownerId.value).firstResult()

    private fun insertRecipient(
        messageInternalId: Long,
        ownerId: UserId,
        agentInternalId: Long,
        selectionOrder: Int,
    ): Int =
        entityManager
            .createNativeQuery(
                """
                INSERT INTO chat_message_agent (message_id, agent_id, owner_user_id, selection_order)
                VALUES (:messageId, :agentId, :ownerUserId, :selectionOrder)
                """.trimIndent(),
            ).setParameter("messageId", messageInternalId)
            .setParameter("agentId", agentInternalId)
            .setParameter("ownerUserId", ownerId.value)
            .setParameter("selectionOrder", selectionOrder)
            .executeUpdate()

    private fun findAgentInternalId(
        agentId: AgentId,
        ownerId: UserId,
    ): Long? =
        entityManager
            .createNativeQuery(
                "SELECT id FROM agent WHERE uuid = :agentUuid AND owner_user_id = :ownerUserId",
            ).setParameter("agentUuid", agentId.value)
            .setParameter("ownerUserId", ownerId.value)
            .resultList
            .firstOrNull()
            ?.let { (it as Number).toLong() }

    private fun findMessageRecipients(
        chatInternalId: Long,
        ownerId: UserId,
    ): Map<Long, List<AgentId>> {
        val result = linkedMapOf<Long, MutableList<AgentId>>()
        entityManager
            .createNativeQuery(
                """
                SELECT cma.message_id, a.uuid
                FROM chat_message_agent cma
                JOIN chat_message cm
                    ON cm.id = cma.message_id AND cm.owner_user_id = cma.owner_user_id
                JOIN agent a
                    ON a.id = cma.agent_id AND a.owner_user_id = cma.owner_user_id
                WHERE cm.chat_id = :chatId AND cm.owner_user_id = :ownerUserId
                ORDER BY cm.created_at, cm.uuid, cma.selection_order
                """.trimIndent(),
            ).setParameter("chatId", chatInternalId)
            .setParameter("ownerUserId", ownerId.value)
            .resultList
            .forEach { rawRow ->
                val row = rawRow as Array<*>
                val messageId = (row[0] as Number).toLong()
                val agentUuid = row[1] as UUID
                result.getOrPut(messageId, ::mutableListOf).add(AgentId(agentUuid))
            }
        return result
    }

    private fun findMessageRuns(
        chatId: ChatId,
        messageIds: Map<Long, ChatMessageId>,
        ownerId: UserId,
    ): Map<Long, List<AgentRun>> {
        if (messageIds.isEmpty()) return emptyMap()
        return entityManager
            .createQuery(
                """
                from AgentRunJpaEntity
                where messageInternalId in :messageIds and ownerUserId = :ownerUserId
                order by messageInternalId, selectionOrder, createdAt, publicUuid
                """.trimIndent(),
                AgentRunJpaEntity::class.java,
            ).setParameter("messageIds", messageIds.keys)
            .setParameter("ownerUserId", ownerId.value)
            .resultList
            .groupBy { requireNotNull(it.messageInternalId) { "Persisted agent run is missing its message ID" } }
            .mapValues { (messageInternalId, entities) ->
                entities.map { run ->
                    AgentRunPersistenceMapper.toDomain(run, chatId, messageIds.getValue(messageInternalId))
                }
            }
    }

    private companion object {
        const val AGENT_RUN_REQUESTED_EVENT = "AGENT_RUN_REQUESTED"
    }
}
