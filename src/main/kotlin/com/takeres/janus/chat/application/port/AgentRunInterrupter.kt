package com.takeres.janus.chat.application.port

import com.takeres.janus.chat.domain.AgentRunId

fun interface AgentRunInterrupter {
    fun interrupt(runId: AgentRunId)
}
