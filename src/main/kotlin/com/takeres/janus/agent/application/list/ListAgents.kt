package com.takeres.janus.agent.application.list

import com.takeres.janus.agent.application.port.AgentRepository
import com.takeres.janus.agent.domain.Agent
import com.takeres.janus.identity.application.port.AuthenticatedUser
import jakarta.enterprise.context.ApplicationScoped
import jakarta.transaction.Transactional

@ApplicationScoped
class ListAgents(
    private val authenticatedUser: AuthenticatedUser,
    private val agents: AgentRepository,
) {
    @Transactional(Transactional.TxType.SUPPORTS)
    fun execute(): List<Agent> = agents.findAllByOwnerId(authenticatedUser.account().id)
}
