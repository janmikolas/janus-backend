package com.takeres.janus.agent.application.create

import com.takeres.janus.agent.application.AgentDetailsValidator
import com.takeres.janus.agent.application.port.AgentRepository
import com.takeres.janus.agent.domain.Agent
import com.takeres.janus.agent.domain.AgentId
import com.takeres.janus.identity.application.port.AuthenticatedUser
import jakarta.enterprise.context.ApplicationScoped
import jakarta.transaction.Transactional
import java.time.Clock
import java.time.Instant
import java.util.UUID

data class CreateAgentCommand(
    val name: String?,
    val instructions: String?,
    val connectorCodes: List<String>?,
)

@ApplicationScoped
class CreateAgent(
    private val authenticatedUser: AuthenticatedUser,
    private val agents: AgentRepository,
) {
    @Transactional
    fun execute(command: CreateAgentCommand): Agent {
        val owner = authenticatedUser.account()
        val details = AgentDetailsValidator.validate(command.name, command.instructions, command.connectorCodes)
        val now = Instant.now(Clock.systemUTC())
        val agent =
            Agent(
                id = AgentId(UUID.randomUUID()),
                ownerId = owner.id,
                name = details.name,
                instructions = details.instructions,
                connectorCodes = details.connectorCodes,
                createdAt = now,
                updatedAt = now,
            )
        agents.create(agent)
        return agent
    }
}
