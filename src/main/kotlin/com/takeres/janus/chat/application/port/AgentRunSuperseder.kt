package com.takeres.janus.chat.application.port

import com.takeres.janus.chat.domain.AgentRunId
import java.time.Instant

fun interface AgentRunSuperseder {
    fun supersede(
        runIds: List<AgentRunId>,
        completedAt: Instant,
    )
}
