package com.takeres.janus.chat.application

import com.takeres.janus.agent.domain.AgentId
import com.takeres.janus.chat.domain.ExecutionMode

internal data class ValidatedChatMessage(
    val text: String,
    val executionMode: ExecutionMode,
    val agentIds: List<AgentId>,
)

internal object ChatMessageValidator {
    fun validate(
        text: String?,
        executionMode: String?,
        agentIds: List<AgentId>?,
    ): ValidatedChatMessage {
        val validatedText = validatedText(text)
        val validatedMode = validatedExecutionMode(executionMode)
        val validatedAgentIds = validatedAgentIds(agentIds)
        validateAgentCount(validatedMode, validatedAgentIds.size)
        return ValidatedChatMessage(validatedText, validatedMode, validatedAgentIds)
    }

    private fun validatedText(value: String?): String {
        val text = value?.trim().orEmpty()
        if (text.isEmpty()) {
            throw InvalidChatMessageException("Text zprávy je povinný.")
        }
        if (text.length > MAXIMUM_TEXT_LENGTH) {
            throw InvalidChatMessageException("Text zprávy může mít nejvýše 20000 znaků.")
        }
        return text
    }

    private fun validatedExecutionMode(value: String?): ExecutionMode {
        val mode = value?.let(ExecutionMode::parse)
        if (mode == null) {
            throw InvalidChatMessageException(
                "Neznámý execution mode '$value'. Povolené hodnoty jsou SINGLE, PARALLEL a SYNTHESIZE.",
            )
        }
        return mode
    }

    private fun validatedAgentIds(values: List<AgentId>?): List<AgentId> {
        if (values.isNullOrEmpty()) {
            throw InvalidChatMessageException("Vyberte alespoň jednoho agenta.")
        }
        if (values.distinct().size != values.size) {
            throw InvalidChatMessageException("Každého agenta lze vybrat pouze jednou.")
        }
        return values.toList()
    }

    private fun validateAgentCount(
        mode: ExecutionMode,
        agentCount: Int,
    ) {
        val valid =
            when (mode) {
                ExecutionMode.SINGLE -> agentCount == 1
                ExecutionMode.PARALLEL -> agentCount >= 1
                ExecutionMode.SYNTHESIZE -> agentCount >= 2
            }
        if (!valid) {
            val message =
                when (mode) {
                    ExecutionMode.SINGLE -> "SINGLE vyžaduje právě jednoho agenta."
                    ExecutionMode.PARALLEL -> "PARALLEL vyžaduje alespoň jednoho agenta."
                    ExecutionMode.SYNTHESIZE -> "SYNTHESIZE vyžaduje alespoň dva agenty."
                }
            throw InvalidChatMessageException(message)
        }
    }

    private const val MAXIMUM_TEXT_LENGTH = 20_000
}
