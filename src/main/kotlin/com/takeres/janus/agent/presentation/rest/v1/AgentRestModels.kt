package com.takeres.janus.agent.presentation.rest.v1

import com.takeres.janus.agent.domain.Agent
import java.util.UUID

class SaveAgentRequest {
    var name: String? = null
    var instructions: String? = null
    var connectorCodes: List<String>? = null
}

data class AgentResponse(
    val uuid: UUID,
    val name: String,
    val instructions: String,
    val connectorCodes: List<String>,
) {
    companion object {
        fun from(agent: Agent): AgentResponse =
            AgentResponse(
                uuid = agent.id.value,
                name = agent.name,
                instructions = agent.instructions,
                connectorCodes = agent.connectorCodes.map { it.name }.sorted(),
            )
    }
}

data class AgentErrorResponse(
    val code: String,
    val message: String,
)
