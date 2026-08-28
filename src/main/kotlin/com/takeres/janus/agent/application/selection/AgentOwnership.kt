package com.takeres.janus.agent.application.selection

import com.takeres.janus.agent.application.port.AgentRepository
import com.takeres.janus.agent.domain.Agent
import com.takeres.janus.agent.domain.AgentId
import com.takeres.janus.identity.domain.UserId
import jakarta.enterprise.context.ApplicationScoped
import jakarta.transaction.Transactional

interface AgentOwnership {
    fun findAllOwnedBy(
        agentIds: List<AgentId>,
        ownerId: UserId,
    ): List<Agent>
}

@ApplicationScoped
class AgentOwnershipChecker(
    private val agents: AgentRepository,
) : AgentOwnership {
    @Transactional(Transactional.TxType.SUPPORTS)
    override fun findAllOwnedBy(
        agentIds: List<AgentId>,
        ownerId: UserId,
    ): List<Agent> = agents.findAllByIdsAndOwnerId(agentIds, ownerId)
}
