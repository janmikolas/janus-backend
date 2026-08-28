package com.takeres.janus.chat.domain

import com.takeres.janus.agent.domain.AgentId
import java.time.Instant

data class UserMessage(
    val id: ChatMessageId,
    val text: String,
    val executionMode: ExecutionMode,
    val agentIds: List<AgentId>,
    val createdAt: Instant,
    val agentRuns: List<AgentRun> = emptyList(),
) {
    init {
        require(text.isNotBlank()) { "User message text must not be blank" }
        require(agentIds.isNotEmpty()) { "User message must select at least one agent" }
        require(agentIds.distinct().size == agentIds.size) { "User message must not select an agent more than once" }
        require(executionMode.accepts(agentIds.size)) {
            "Execution mode $executionMode does not accept ${agentIds.size} selected agents"
        }
        require(agentRuns.all { it.messageId == id }) { "Every agent run must belong to this message" }
        require(
            agentRuns.all { run ->
                run.selectionOrder in agentIds.indices && agentIds[run.selectionOrder] == run.agentId
            },
        ) {
            "Every agent run must match its selected recipient"
        }
    }

    private fun ExecutionMode.accepts(agentCount: Int): Boolean =
        when (this) {
            ExecutionMode.SINGLE -> agentCount == 1
            ExecutionMode.PARALLEL -> agentCount >= 1
            ExecutionMode.SYNTHESIZE -> agentCount >= 2
        }
}
