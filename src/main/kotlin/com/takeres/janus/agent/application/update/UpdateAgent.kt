package com.takeres.janus.agent.application.update

import com.takeres.janus.agent.application.AgentDetailsValidator
import com.takeres.janus.agent.application.AgentNotFoundException
import com.takeres.janus.agent.application.port.AgentRepository
import com.takeres.janus.agent.domain.Agent
import com.takeres.janus.agent.domain.AgentId
import com.takeres.janus.identity.application.port.AuthenticatedUser
import jakarta.enterprise.context.ApplicationScoped
import jakarta.transaction.Transactional
import java.time.Clock
import java.time.Instant

data class UpdateAgentCommand(
    val id: AgentId,
    val name: String?,
    val instructions: String?,
    val connectorCodes: List<String>?,
)

@ApplicationScoped
class UpdateAgent(
    private val authenticatedUser: AuthenticatedUser,
    private val agents: AgentRepository,
) {
    @Transactional
    fun execute(command: UpdateAgentCommand): Agent {
        val owner = authenticatedUser.account()
        val existing = agents.findByIdAndOwnerId(command.id, owner.id) ?: throw AgentNotFoundException()
        val details = AgentDetailsValidator.validate(command.name, command.instructions, command.connectorCodes)
        val updated =
            existing.update(
                name = details.name,
                instructions = details.instructions,
                connectorCodes = details.connectorCodes,
                updatedAt = Instant.now(Clock.systemUTC()),
            )
        if (!agents.update(updated)) throw AgentNotFoundException()
        return updated
    }
}
