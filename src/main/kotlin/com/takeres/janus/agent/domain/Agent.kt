package com.takeres.janus.agent.domain

import com.takeres.janus.identity.domain.UserId
import java.time.Instant

data class Agent(
    val id: AgentId,
    val ownerId: UserId,
    val name: String,
    val instructions: String,
    val connectorCodes: Set<ConnectorCode>,
    val createdAt: Instant,
    val updatedAt: Instant,
) {
    init {
        require(name.isNotBlank()) { "Agent name must not be blank" }
        require(connectorCodes.isNotEmpty()) { "Agent must have at least one connector" }
    }

    fun update(
        name: String,
        instructions: String,
        connectorCodes: Set<ConnectorCode>,
        updatedAt: Instant,
    ): Agent =
        copy(
            name = name,
            instructions = instructions,
            connectorCodes = connectorCodes,
            updatedAt = updatedAt,
        )
}
