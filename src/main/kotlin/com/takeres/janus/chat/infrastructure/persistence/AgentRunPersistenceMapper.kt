package com.takeres.janus.chat.infrastructure.persistence

import com.takeres.janus.agent.domain.AgentId
import com.takeres.janus.agent.domain.ConnectorCode
import com.takeres.janus.chat.domain.AgentRun
import com.takeres.janus.chat.domain.AgentRunId
import com.takeres.janus.chat.domain.AgentRunRetryKind
import com.takeres.janus.chat.domain.AgentRunStatus
import com.takeres.janus.chat.domain.AgentRunToolPolicy
import com.takeres.janus.chat.domain.ChatId
import com.takeres.janus.chat.domain.ChatMessageId
import com.takeres.janus.identity.domain.UserId

internal object AgentRunPersistenceMapper {
    fun toEntity(
        run: AgentRun,
        messageInternalId: Long,
        agentInternalId: Long,
        retryOfAgentRunInternalId: Long? = null,
    ): AgentRunJpaEntity =
        AgentRunJpaEntity(
            publicUuid = run.id.value,
            messageInternalId = messageInternalId,
            ownerUserId = run.ownerId.value,
            agentInternalId = agentInternalId,
            agentPublicUuid = run.agentId.value,
            agentName = run.agentName,
            agentInstructions = run.agentInstructions,
            connectorCodes = run.connectorCodes.mapTo(linkedSetOf()) { it.name },
            selectionOrder = run.selectionOrder,
            status = run.status.name,
            model = run.model,
            toolPolicy = run.toolPolicy.name,
            providerThreadId = run.providerThreadId,
            providerTurnId = run.providerTurnId,
            outputText = run.outputText,
            errorCode = run.errorCode,
            errorMessage = run.errorMessage,
            createdAt = run.createdAt,
            startedAt = run.startedAt,
            completedAt = run.completedAt,
            retryOfAgentRunInternalId = retryOfAgentRunInternalId,
            retryKind = run.retryKind?.name,
            automaticRetryAttempt = run.automaticRetryAttempt,
        )

    fun toDomain(
        entity: AgentRunJpaEntity,
        chatId: ChatId,
        messageId: ChatMessageId,
    ): AgentRun =
        AgentRun(
            id = AgentRunId(requireNotNull(entity.publicUuid) { "Persisted agent run is missing its public UUID" }),
            chatId = chatId,
            messageId = messageId,
            ownerId = UserId(requireNotNull(entity.ownerUserId) { "Persisted agent run is missing its owner" }),
            agentId =
                AgentId(
                    requireNotNull(entity.agentPublicUuid) {
                        "Persisted agent run is missing its agent UUID"
                    },
                ),
            agentName = entity.agentName,
            agentInstructions = entity.agentInstructions,
            connectorCodes =
                entity.connectorCodes.mapTo(linkedSetOf()) { code ->
                    requireNotNull(ConnectorCode.parse(code)) {
                        "Persisted agent run has unknown connector '$code'"
                    }
                },
            selectionOrder = entity.selectionOrder,
            status =
                requireNotNull(AgentRunStatus.parse(entity.status)) {
                    "Persisted agent run has unknown status '${entity.status}'"
                },
            model = entity.model,
            toolPolicy =
                requireNotNull(AgentRunToolPolicy.parse(entity.toolPolicy)) {
                    "Persisted agent run has unknown tool policy '${entity.toolPolicy}'"
                },
            providerThreadId = entity.providerThreadId,
            providerTurnId = entity.providerTurnId,
            outputText = entity.outputText,
            errorCode = entity.errorCode,
            errorMessage = entity.errorMessage,
            createdAt = entity.createdAt,
            startedAt = entity.startedAt,
            completedAt = entity.completedAt,
            retryOfId = entity.retryOfAgentRun?.publicUuid?.let(::AgentRunId),
            retryKind =
                entity.retryKind?.let { value ->
                    requireNotNull(AgentRunRetryKind.parse(value)) {
                        "Persisted agent run has unknown retry kind '$value'"
                    }
                },
            automaticRetryAttempt = entity.automaticRetryAttempt,
        )
}
