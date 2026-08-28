package com.takeres.janus.chat.application.message

import com.takeres.janus.agent.application.selection.AgentOwnership
import com.takeres.janus.agent.domain.AgentId
import com.takeres.janus.chat.application.ChatMessageValidator
import com.takeres.janus.chat.application.ChatNotFoundException
import com.takeres.janus.chat.application.InvalidChatMessageException
import com.takeres.janus.chat.application.port.AgentExecutionDefaults
import com.takeres.janus.chat.application.port.AgentRunSuperseder
import com.takeres.janus.chat.application.port.ChatRepository
import com.takeres.janus.chat.domain.AgentRun
import com.takeres.janus.chat.domain.AgentRunId
import com.takeres.janus.chat.domain.AgentRunStatus
import com.takeres.janus.chat.domain.AgentRunToolPolicy
import com.takeres.janus.chat.domain.Chat
import com.takeres.janus.chat.domain.ChatId
import com.takeres.janus.chat.domain.ChatMessageId
import com.takeres.janus.chat.domain.ExecutionMode
import com.takeres.janus.chat.domain.UserMessage
import com.takeres.janus.identity.application.port.AuthenticatedUser
import com.takeres.janus.identity.domain.UserId
import jakarta.enterprise.context.ApplicationScoped
import jakarta.transaction.Transactional
import java.time.Clock
import java.time.Instant
import java.util.UUID

data class AddUserMessageCommand(
    val chatId: ChatId,
    val text: String?,
    val executionMode: String?,
    val agentIds: List<AgentId>?,
)

@ApplicationScoped
class AddUserMessage(
    private val authenticatedUser: AuthenticatedUser,
    private val chats: ChatRepository,
    private val agentOwnership: AgentOwnership,
    private val executionDefaults: AgentExecutionDefaults,
    private val agentRunSuperseder: AgentRunSuperseder,
) {
    @Transactional
    fun execute(command: AddUserMessageCommand): UserMessage {
        val ownerId = authenticatedUser.account().id
        val chat = findOwnedChat(command.chatId, ownerId)
        val details = ChatMessageValidator.validate(command.text, command.executionMode, command.agentIds)
        requireExecutableMode(details.executionMode)
        val selectedAgents = findAvailableAgents(details.agentIds, ownerId)
        val messageId = ChatMessageId(UUID.randomUUID())
        val createdAt = Instant.now(Clock.systemUTC())
        val message =
            UserMessage(
                id = messageId,
                text = details.text,
                executionMode = details.executionMode,
                agentIds = details.agentIds,
                createdAt = createdAt,
                agentRuns =
                    selectedAgents.mapIndexed { selectionOrder, agent ->
                        AgentRun(
                            id = AgentRunId(UUID.randomUUID()),
                            chatId = chat.id,
                            messageId = messageId,
                            ownerId = ownerId,
                            agentId = agent.id,
                            agentName = agent.name,
                            agentInstructions = agent.instructions,
                            connectorCodes = agent.connectorCodes,
                            selectionOrder = selectionOrder,
                            status = AgentRunStatus.QUEUED,
                            model = executionDefaults.model(),
                            toolPolicy = AgentRunToolPolicy.MCP_ALLOWLIST,
                            providerThreadId = null,
                            providerTurnId = null,
                            outputText = "",
                            errorCode = null,
                            errorMessage = null,
                            createdAt = createdAt,
                            startedAt = null,
                            completedAt = null,
                        )
                    },
            )
        persistMessage(chat.addMessage(message), message)
        agentRunSuperseder.supersede(supersededRunIds(chat, details.agentIds), createdAt)
        return message
    }

    private fun supersededRunIds(
        chat: Chat,
        selectedAgentIds: List<AgentId>,
    ): List<AgentRunId> =
        chat.messages
            .flatMap(UserMessage::agentRuns)
            .filter { run ->
                run.agentId in selectedAgentIds &&
                    run.status in setOf(AgentRunStatus.QUEUED, AgentRunStatus.RUNNING)
            }.map(AgentRun::id)

    private fun findOwnedChat(
        chatId: ChatId,
        ownerId: UserId,
    ) = chats.findByIdAndOwnerId(chatId, ownerId) ?: throw ChatNotFoundException()

    private fun findAvailableAgents(
        agentIds: List<AgentId>,
        ownerId: UserId,
    ) = agentOwnership.findAllOwnedBy(agentIds, ownerId).also { agents ->
        if (agents.map { it.id } != agentIds) {
            throw InvalidChatMessageException("Jeden nebo více vybraných agentů není dostupných.")
        }
    }

    private fun requireExecutableMode(executionMode: ExecutionMode) {
        if (executionMode == ExecutionMode.SYNTHESIZE) {
            throw InvalidChatMessageException(
                "SYNTHESIZE zatím nelze spustit, protože samostatný Synthesis Run ještě není implementovaný.",
            )
        }
    }

    private fun persistMessage(
        chat: Chat,
        message: UserMessage,
    ) {
        if (!chats.addMessage(chat, message)) throw ChatNotFoundException()
    }
}
