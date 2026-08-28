package com.takeres.janus.chat.domain

import java.util.UUID

@JvmInline
value class AgentRunId(
    val value: UUID,
) {
    override fun toString(): String = value.toString()
}
