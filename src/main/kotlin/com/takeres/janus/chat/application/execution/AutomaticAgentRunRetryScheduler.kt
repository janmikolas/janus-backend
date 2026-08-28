package com.takeres.janus.chat.application.execution

import com.takeres.janus.chat.application.port.AgentModelFailurePhase
import com.takeres.janus.chat.application.port.AgentRunRepository
import com.takeres.janus.chat.domain.AgentRun
import com.takeres.janus.chat.domain.AgentRunId
import com.takeres.janus.chat.domain.AgentRunRetryKind
import com.takeres.janus.chat.domain.AgentRunStatus
import jakarta.enterprise.context.ApplicationScoped
import jakarta.transaction.Transactional
import java.util.UUID

data class FailedAgentRunResult(
    val failedRun: AgentRun?,
    val automaticRetry: AgentRun?,
)

@ApplicationScoped
class AutomaticAgentRunRetryScheduler(
    private val state: AgentRunState,
    private val agentRuns: AgentRunRepository,
) {
    @Transactional
    @Suppress("ReturnCount")
    fun failAndSchedule(
        runId: AgentRunId,
        outputText: String,
        errorCode: String,
        errorMessage: String,
        failurePhase: AgentModelFailurePhase?,
    ): FailedAgentRunResult {
        val failed =
            state.fail(runId, outputText, errorCode, errorMessage)
                ?: return FailedAgentRunResult(null, null)
        if (failurePhase != AgentModelFailurePhase.SAFE_BEFORE_TURN_REQUEST || outputText.isNotEmpty()) {
            return FailedAgentRunResult(failed, null)
        }

        val nextAttempt =
            if (failed.retryKind == AgentRunRetryKind.AUTOMATIC) {
                failed.automaticRetryAttempt + 1
            } else {
                1
            }
        if (nextAttempt > MAXIMUM_AUTOMATIC_RETRY_ATTEMPTS) {
            return FailedAgentRunResult(failed, null)
        }

        val retry = failed.toAutomaticRetry(nextAttempt)
        val availableAt = retry.createdAt.plusSeconds(backoffSeconds(nextAttempt))
        val persistedRetry =
            checkNotNull(agentRuns.createRetry(failed.id, retry, availableAt)) {
                "Failed agent run disappeared while scheduling its automatic retry"
            }
        return FailedAgentRunResult(
            failedRun = failed,
            automaticRetry = persistedRetry,
        )
    }

    private fun AgentRun.toAutomaticRetry(attempt: Int): AgentRun {
        val retryCreatedAt = requireNotNull(completedAt) { "Failed agent run must have a completion time" }
        return copy(
            id = AgentRunId(UUID.randomUUID()),
            status = AgentRunStatus.QUEUED,
            providerThreadId = null,
            providerTurnId = null,
            outputText = "",
            errorCode = null,
            errorMessage = null,
            createdAt = retryCreatedAt,
            startedAt = null,
            completedAt = null,
            retryOfId = id,
            retryKind = AgentRunRetryKind.AUTOMATIC,
            automaticRetryAttempt = attempt,
        )
    }

    private fun backoffSeconds(attempt: Int): Long = 1L shl attempt

    private companion object {
        const val MAXIMUM_AUTOMATIC_RETRY_ATTEMPTS = 3
    }
}
