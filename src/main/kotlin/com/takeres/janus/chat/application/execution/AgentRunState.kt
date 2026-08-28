package com.takeres.janus.chat.application.execution

import com.takeres.janus.chat.application.port.AgentRunRepository
import com.takeres.janus.chat.application.port.ChatRepository
import com.takeres.janus.chat.domain.AgentRun
import com.takeres.janus.chat.domain.AgentRunId
import jakarta.enterprise.context.ApplicationScoped
import jakarta.transaction.Transactional
import java.time.Clock
import java.time.Instant

@ApplicationScoped
class AgentRunState(
    private val agentRuns: AgentRunRepository,
    private val chats: ChatRepository,
) {
    @Transactional
    fun claim(id: AgentRunId): AgentRun? = agentRuns.claimQueued(id, now())

    @Transactional
    fun find(id: AgentRunId): AgentRun? = agentRuns.findById(id)

    @Transactional
    fun prompt(run: AgentRun): String? =
        chats
            .findByIdAndOwnerId(run.chatId, run.ownerId)
            ?.messages
            ?.firstOrNull { it.id == run.messageId }
            ?.text

    @Transactional
    fun resumeThreadId(run: AgentRun): String? = agentRuns.findResumableThreadId(run.chatId, run.agentId, run.ownerId)

    @Transactional
    fun recordProviderExecution(
        id: AgentRunId,
        providerThreadId: String,
        providerTurnId: String,
    ): AgentRun? = agentRuns.recordProviderExecution(id, providerThreadId, providerTurnId)

    @Transactional
    fun updateOutput(
        id: AgentRunId,
        outputText: String,
    ): AgentRun? = agentRuns.updateOutput(id, outputText)

    @Transactional
    fun complete(
        id: AgentRunId,
        outputText: String,
    ): AgentRun? = agentRuns.complete(id, outputText, now())

    @Transactional
    fun fail(
        id: AgentRunId,
        outputText: String,
        errorCode: String,
        errorMessage: String,
    ): AgentRun? = agentRuns.fail(id, outputText, errorCode, errorMessage, now())

    private fun now(): Instant = Instant.now(Clock.systemUTC())
}
