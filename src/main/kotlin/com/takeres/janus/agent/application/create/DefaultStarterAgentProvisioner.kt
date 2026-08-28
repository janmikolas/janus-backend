package com.takeres.janus.agent.application.create

import com.takeres.janus.agent.application.port.AgentRepository
import com.takeres.janus.agent.domain.Agent
import com.takeres.janus.agent.domain.AgentId
import com.takeres.janus.agent.domain.ConnectorCode
import com.takeres.janus.identity.application.port.StarterAgentProvisioner
import com.takeres.janus.identity.domain.UserId
import jakarta.enterprise.context.ApplicationScoped
import java.time.Clock
import java.time.Instant
import java.util.UUID

@ApplicationScoped
class DefaultStarterAgentProvisioner(
    private val agents: AgentRepository,
) : StarterAgentProvisioner {
    override fun provisionFor(ownerId: UserId) {
        create(ownerId, "Košík", ConnectorCode.KOSIK)
        create(ownerId, "Rohlík", ConnectorCode.ROHLIK)
    }

    private fun create(
        ownerId: UserId,
        name: String,
        connectorCode: ConnectorCode,
    ) {
        val now = Instant.now(Clock.systemUTC())
        agents.create(
            Agent(
                id = AgentId(UUID.randomUUID()),
                ownerId = ownerId,
                name = name,
                instructions = "",
                connectorCodes = setOf(connectorCode),
                createdAt = now,
                updatedAt = now,
            ),
        )
    }
}
