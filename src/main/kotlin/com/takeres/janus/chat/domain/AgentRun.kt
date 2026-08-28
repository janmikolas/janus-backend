package com.takeres.janus.chat.domain

import com.takeres.janus.agent.domain.AgentId
import com.takeres.janus.agent.domain.ConnectorCode
import com.takeres.janus.identity.domain.UserId
import java.time.Instant

data class AgentRun(
    val id: AgentRunId,
    val chatId: ChatId,
    val messageId: ChatMessageId,
    val ownerId: UserId,
    val agentId: AgentId,
    val agentName: String,
    val agentInstructions: String,
    val connectorCodes: Set<ConnectorCode>,
    val selectionOrder: Int,
    val status: AgentRunStatus,
    val model: String,
    val toolPolicy: AgentRunToolPolicy,
    val providerThreadId: String?,
    val providerTurnId: String?,
    val outputText: String,
    val errorCode: String?,
    val errorMessage: String?,
    val createdAt: Instant,
    val startedAt: Instant?,
    val completedAt: Instant?,
    val retryOfId: AgentRunId? = null,
    val retryKind: AgentRunRetryKind? = null,
    val automaticRetryAttempt: Int = 0,
) {
    init {
        require(agentName.isNotBlank()) { "Agent run name snapshot must not be blank" }
        require(selectionOrder >= 0) { "Agent run selection order must not be negative" }
        require(model.isNotBlank()) { "Agent run model must not be blank" }
        when (toolPolicy) {
            AgentRunToolPolicy.DISABLED -> {
                require(connectorCodes.isEmpty()) { "Disabled agent run must not allow connectors" }
            }

            AgentRunToolPolicy.MCP_ALLOWLIST -> {
                require(connectorCodes.isNotEmpty()) { "MCP allow-list agent run must allow at least one connector" }
            }
        }
        requireLifecycleIsConsistent()
        requireRetryMetadataIsConsistent()
    }

    private fun requireLifecycleIsConsistent() {
        when (status) {
            AgentRunStatus.QUEUED -> {
                require(startedAt == null) { "Queued agent run must not have a start time" }
                require(completedAt == null) { "Queued agent run must not have a completion time" }
                require(errorCode == null && errorMessage == null) { "Queued agent run must not have an error" }
                require(providerThreadId == null && providerTurnId == null) {
                    "Queued agent run must not have provider execution identifiers"
                }
            }

            AgentRunStatus.RUNNING -> {
                require(startedAt != null) { "Running agent run must have a start time" }
                require(completedAt == null) { "Running agent run must not have a completion time" }
                require(errorCode == null && errorMessage == null) { "Running agent run must not have an error" }
            }

            AgentRunStatus.COMPLETED -> {
                require(startedAt != null) { "Completed agent run must have a start time" }
                require(completedAt != null) { "Completed agent run must have a completion time" }
                require(errorCode == null && errorMessage == null) { "Completed agent run must not have an error" }
            }

            AgentRunStatus.FAILED -> {
                require(startedAt != null) { "Failed agent run must have a start time" }
                require(completedAt != null) { "Failed agent run must have a completion time" }
                require(!errorCode.isNullOrBlank()) { "Failed agent run must have an error code" }
                require(!errorMessage.isNullOrBlank()) { "Failed agent run must have an error message" }
            }

            AgentRunStatus.CANCELLED -> {
                require(completedAt != null) { "Cancelled agent run must have a completion time" }
                require(errorCode == null && errorMessage == null) { "Cancelled agent run must not have an error" }
            }
        }
        require(providerThreadId == null || providerThreadId.isNotBlank()) {
            "Provider thread ID must not be blank"
        }
        require(providerTurnId == null || providerTurnId.isNotBlank()) {
            "Provider turn ID must not be blank"
        }
        require((providerThreadId == null) == (providerTurnId == null)) {
            "Provider execution identifiers must be recorded together"
        }
    }

    private fun requireRetryMetadataIsConsistent() {
        require(retryOfId != id) { "Agent run must not retry itself" }
        when (retryKind) {
            null -> {
                require(retryOfId == null) { "Original agent run must not reference a retry source" }
                require(automaticRetryAttempt == 0) { "Original agent run must not have an automatic retry attempt" }
            }

            AgentRunRetryKind.MANUAL -> {
                require(retryOfId != null) { "Manual retry must reference its source run" }
                require(automaticRetryAttempt == 0) { "Manual retry must start a fresh automatic retry cycle" }
            }

            AgentRunRetryKind.AUTOMATIC -> {
                require(retryOfId != null) { "Automatic retry must reference its source run" }
                require(automaticRetryAttempt in 1..MAXIMUM_AUTOMATIC_RETRY_ATTEMPTS) {
                    "Automatic retry attempt must be between 1 and $MAXIMUM_AUTOMATIC_RETRY_ATTEMPTS"
                }
            }
        }
    }

    private companion object {
        const val MAXIMUM_AUTOMATIC_RETRY_ATTEMPTS = 3
    }
}
