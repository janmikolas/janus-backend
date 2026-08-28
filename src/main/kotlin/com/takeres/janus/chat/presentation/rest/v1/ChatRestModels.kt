package com.takeres.janus.chat.presentation.rest.v1

import com.takeres.janus.chat.domain.AgentRun
import com.takeres.janus.chat.domain.Chat
import com.takeres.janus.chat.domain.UserMessage
import java.time.Instant
import java.util.UUID

class SaveChatRequest {
    var name: String? = null
}

class AddUserMessageRequest {
    var text: String? = null
    var executionMode: String? = null
    var agentUuids: List<UUID>? = null
}

data class ChatResponse(
    val uuid: UUID,
    val name: String,
    val createdAt: Instant,
    val updatedAt: Instant,
) {
    companion object {
        fun from(chat: Chat): ChatResponse =
            ChatResponse(
                uuid = chat.id.value,
                name = chat.name,
                createdAt = chat.createdAt,
                updatedAt = chat.updatedAt,
            )
    }
}

data class ChatDetailResponse(
    val uuid: UUID,
    val name: String,
    val messages: List<UserMessageResponse>,
    val createdAt: Instant,
    val updatedAt: Instant,
) {
    companion object {
        fun from(chat: Chat): ChatDetailResponse =
            ChatDetailResponse(
                uuid = chat.id.value,
                name = chat.name,
                messages = chat.messages.map(UserMessageResponse::from),
                createdAt = chat.createdAt,
                updatedAt = chat.updatedAt,
            )
    }
}

data class UserMessageResponse(
    val uuid: UUID,
    val text: String,
    val executionMode: String,
    val agentUuids: List<UUID>,
    val createdAt: Instant,
    val agentRuns: List<AgentRunResponse>,
) {
    companion object {
        fun from(message: UserMessage): UserMessageResponse =
            UserMessageResponse(
                uuid = message.id.value,
                text = message.text,
                executionMode = message.executionMode.name,
                agentUuids = message.agentIds.map { it.value },
                createdAt = message.createdAt,
                agentRuns = message.agentRuns.map(AgentRunResponse::from),
            )
    }
}

data class AgentRunResponse(
    val uuid: UUID,
    val messageUuid: UUID,
    val agentUuid: UUID,
    val agentName: String,
    val selectionOrder: Int,
    val status: String,
    val model: String,
    val toolPolicy: String,
    val connectorCodes: List<String>,
    val outputText: String,
    val errorCode: String?,
    val errorMessage: String?,
    val createdAt: Instant,
    val startedAt: Instant?,
    val completedAt: Instant?,
    val retryOfUuid: UUID?,
    val retryKind: String?,
    val automaticRetryAttempt: Int,
) {
    companion object {
        fun from(run: AgentRun): AgentRunResponse {
            val failure = publicFailure(run)
            return AgentRunResponse(
                uuid = run.id.value,
                messageUuid = run.messageId.value,
                agentUuid = run.agentId.value,
                agentName = run.agentName,
                selectionOrder = run.selectionOrder,
                status = run.status.name,
                model = run.model,
                toolPolicy = run.toolPolicy.name,
                connectorCodes = run.connectorCodes.map { it.name }.sorted(),
                outputText = run.outputText,
                errorCode = failure.code,
                errorMessage = failure.message,
                createdAt = run.createdAt,
                startedAt = run.startedAt,
                completedAt = run.completedAt,
                retryOfUuid = run.retryOfId?.value,
                retryKind = run.retryKind?.name,
                automaticRetryAttempt = run.automaticRetryAttempt,
            )
        }

        private fun publicFailure(run: AgentRun): PublicAgentRunFailure {
            val code = run.errorCode ?: return PublicAgentRunFailure(null, null)
            return when {
                code == "MCP_AUTH_REQUIRED" -> {
                    PublicAgentRunFailure(code, "Připojení nástroje vyžaduje nové přihlášení.")
                }

                code == "AGENT_TIMEOUT" || code.contains("TIMEOUT", ignoreCase = true) -> {
                    PublicAgentRunFailure(
                        "AGENT_TIMEOUT",
                        "Odpověď agenta trvala příliš dlouho. Zkuste to prosím znovu.",
                    )
                }

                code == "AGENT_UNAVAILABLE" ||
                    code.contains("UNAVAILABLE", ignoreCase = true) ||
                    code.contains("DISCONNECTED", ignoreCase = true) -> {
                    PublicAgentRunFailure(
                        "AGENT_UNAVAILABLE",
                        "Agent je dočasně nedostupný. Zkuste to prosím znovu.",
                    )
                }

                code == "MESSAGE_NOT_FOUND" -> {
                    PublicAgentRunFailure(code, "Zdrojová zpráva pro tento běh už není dostupná.")
                }

                else -> {
                    PublicAgentRunFailure(
                        "AGENT_EXECUTION_FAILED",
                        "Agent odpověď nedokončil. Zkuste to prosím znovu.",
                    )
                }
            }
        }
    }
}

private data class PublicAgentRunFailure(
    val code: String?,
    val message: String?,
)

data class ChatErrorResponse(
    val code: String,
    val message: String,
)
