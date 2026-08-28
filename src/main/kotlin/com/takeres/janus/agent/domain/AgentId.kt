package com.takeres.janus.agent.domain

import java.util.UUID

@JvmInline
value class AgentId(
    val value: UUID,
) {
    override fun toString(): String = value.toString()
}
