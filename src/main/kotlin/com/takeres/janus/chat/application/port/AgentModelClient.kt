package com.takeres.janus.chat.application.port

import com.takeres.janus.agent.domain.ConnectorCode
import java.util.UUID

enum class AgentModelFailurePhase {
    SAFE_BEFORE_TURN_REQUEST,
    TURN_START_UNCERTAIN,
    TURN_STARTED,
}

class AgentModelTransientException(
    val phase: AgentModelFailurePhase,
    cause: Throwable,
) : RuntimeException("Transient agent model transport failure during $phase", cause)

data class AgentModelRequest(
    val runId: UUID,
    val prompt: String,
    val developerInstructions: String,
    val model: String,
    val allowedConnectors: Set<ConnectorCode>,
    val resumeThreadId: String? = null,
)

data class AgentModelResult(
    val providerThreadId: String,
    val providerTurnId: String,
    val outputText: String,
)

fun interface AgentModelProgressListener {
    fun onProgress(progress: AgentModelProgress)
}

sealed interface AgentModelProgress {
    data class Started(
        val providerThreadId: String,
        val providerTurnId: String,
    ) : AgentModelProgress

    data class Output(
        val outputText: String,
    ) : AgentModelProgress
}

interface AgentModelClient {
    fun execute(
        request: AgentModelRequest,
        listener: AgentModelProgressListener,
    ): AgentModelResult
}
