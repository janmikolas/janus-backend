package com.takeres.janus.chat.infrastructure.persistence

import com.takeres.janus.agent.domain.AgentId
import com.takeres.janus.chat.domain.AgentRun
import com.takeres.janus.chat.domain.Chat
import com.takeres.janus.chat.domain.ChatId
import com.takeres.janus.chat.domain.ChatMessageId
import com.takeres.janus.chat.domain.ExecutionMode
import com.takeres.janus.chat.domain.UserMessage
import com.takeres.janus.identity.domain.UserId

internal object ChatPersistenceMapper {
    fun toEntity(chat: Chat): ChatJpaEntity =
        ChatJpaEntity(
            publicUuid = chat.id.value,
            ownerUserId = chat.ownerId.value,
            name = chat.name,
            createdAt = chat.createdAt,
            updatedAt = chat.updatedAt,
        )

    fun toDomain(
        entity: ChatJpaEntity,
        messages: List<UserMessage> = emptyList(),
    ): Chat =
        Chat(
            id = ChatId(requireNotNull(entity.publicUuid) { "Persisted chat is missing its public UUID" }),
            ownerId = UserId(requireNotNull(entity.ownerUserId) { "Persisted chat is missing its owner" }),
            name = entity.name,
            messages = messages,
            createdAt = entity.createdAt,
            updatedAt = entity.updatedAt,
        )

    fun toMessageEntity(
        message: UserMessage,
        chatInternalId: Long,
        ownerId: UserId,
    ): ChatMessageJpaEntity =
        ChatMessageJpaEntity(
            publicUuid = message.id.value,
            chatInternalId = chatInternalId,
            ownerUserId = ownerId.value,
            text = message.text,
            executionMode = message.executionMode.name,
            createdAt = message.createdAt,
        )

    fun toMessageDomain(
        entity: ChatMessageJpaEntity,
        agentIds: List<AgentId>,
        agentRuns: List<AgentRun>,
    ): UserMessage =
        UserMessage(
            id =
                ChatMessageId(
                    requireNotNull(entity.publicUuid) { "Persisted chat message is missing its public UUID" },
                ),
            text = entity.text,
            executionMode =
                requireNotNull(ExecutionMode.parse(entity.executionMode)) {
                    "Persisted chat message has unknown execution mode '${entity.executionMode}'"
                },
            agentIds = agentIds,
            createdAt = entity.createdAt,
            agentRuns = agentRuns,
        )
}
