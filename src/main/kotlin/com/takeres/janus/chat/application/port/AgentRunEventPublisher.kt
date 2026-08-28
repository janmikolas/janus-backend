package com.takeres.janus.chat.application.port

import com.takeres.janus.chat.domain.AgentRun

fun interface AgentRunEventPublisher {
    fun publish(run: AgentRun)
}
