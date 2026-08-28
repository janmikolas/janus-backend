package com.takeres.janus.chat.application.port

import com.takeres.janus.agent.domain.AgentId
import com.takeres.janus.chat.domain.AgentRun
import com.takeres.janus.chat.domain.AgentRunId
import com.takeres.janus.chat.domain.ChatId
import com.takeres.janus.identity.domain.UserId
import java.time.Instant

interface AgentRunRepository {
    fun findById(id: AgentRunId): AgentRun?

    fun findByIdAndOwnerId(
        id: AgentRunId,
        ownerId: UserId,
    ): AgentRun?

    fun findResumableThreadId(
        chatId: ChatId,
        agentId: AgentId,
        ownerId: UserId,
    ): String?

    fun createRetry(
        sourceId: AgentRunId,
        retry: AgentRun,
        availableAt: Instant = retry.createdAt,
    ): AgentRun?

    fun claimQueued(
        id: AgentRunId,
        startedAt: Instant,
    ): AgentRun?

    fun updateOutput(
        id: AgentRunId,
        outputText: String,
    ): AgentRun?

    fun recordProviderExecution(
        id: AgentRunId,
        threadId: String,
        turnId: String,
    ): AgentRun?

    fun complete(
        id: AgentRunId,
        outputText: String,
        completedAt: Instant,
    ): AgentRun?

    fun fail(
        id: AgentRunId,
        outputText: String,
        errorCode: String,
        errorMessage: String,
        completedAt: Instant,
    ): AgentRun?

    fun cancel(
        id: AgentRunId,
        completedAt: Instant,
    ): AgentRun?
}
