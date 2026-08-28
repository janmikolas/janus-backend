package com.takeres.janus.chat.application.execution

import com.takeres.janus.chat.application.port.AgentRunEventPublisher
import com.takeres.janus.chat.application.port.AgentRunInterrupter
import com.takeres.janus.chat.application.port.AgentRunRepository
import com.takeres.janus.chat.application.port.AgentRunSuperseder
import com.takeres.janus.chat.domain.AgentRunId
import jakarta.enterprise.context.ApplicationScoped
import jakarta.transaction.Transactional
import java.time.Instant

@ApplicationScoped
class SupersedeAgentRuns(
    private val agentRuns: AgentRunRepository,
    private val interrupter: AgentRunInterrupter,
    private val events: AgentRunEventPublisher,
) : AgentRunSuperseder {
    @Transactional
    override fun supersede(
        runIds: List<AgentRunId>,
        completedAt: Instant,
    ) {
        runIds.forEach { runId ->
            agentRuns.cancel(runId, completedAt)?.let { cancelled ->
                if (cancelled.startedAt != null) {
                    interrupter.interrupt(cancelled.id)
                }
                events.publish(cancelled)
            }
        }
    }
}
