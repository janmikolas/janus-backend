package com.takeres.janus.chat.application.retry

import com.takeres.janus.chat.application.AgentRunNotFoundException
import com.takeres.janus.chat.application.AgentRunRetryConflictException
import com.takeres.janus.chat.application.port.AgentRunRepository
import com.takeres.janus.chat.domain.AgentRun
import com.takeres.janus.chat.domain.AgentRunId
import com.takeres.janus.chat.domain.AgentRunRetryKind
import com.takeres.janus.chat.domain.AgentRunStatus
import com.takeres.janus.chat.domain.ChatId
import com.takeres.janus.identity.application.port.AuthenticatedUser
import jakarta.enterprise.context.ApplicationScoped
import jakarta.transaction.Transactional
import java.time.Clock
import java.time.Instant
import java.util.UUID

data class RetryAgentRunCommand(
    val chatId: ChatId,
    val sourceRunId: AgentRunId,
)

@ApplicationScoped
class RetryAgentRun(
    private val authenticatedUser: AuthenticatedUser,
    private val agentRuns: AgentRunRepository,
) {
    @Transactional
    @Suppress("ThrowsCount")
    fun execute(command: RetryAgentRunCommand): AgentRun {
        val ownerId = authenticatedUser.account().id
        val source =
            agentRuns
                .findByIdAndOwnerId(command.sourceRunId, ownerId)
                ?.takeIf { it.chatId == command.chatId }
                ?: throw AgentRunNotFoundException()
        if (source.status != AgentRunStatus.FAILED) throw AgentRunRetryConflictException()

        val retry = source.toQueuedRetry(Instant.now(Clock.systemUTC()))
        return agentRuns.createRetry(source.id, retry) ?: throw AgentRunNotFoundException()
    }

    private fun AgentRun.toQueuedRetry(createdAt: Instant): AgentRun =
        copy(
            id = AgentRunId(UUID.randomUUID()),
            status = AgentRunStatus.QUEUED,
            providerThreadId = null,
            providerTurnId = null,
            outputText = "",
            errorCode = null,
            errorMessage = null,
            createdAt = createdAt,
            startedAt = null,
            completedAt = null,
            retryOfId = id,
            retryKind = AgentRunRetryKind.MANUAL,
            automaticRetryAttempt = 0,
        )
}
