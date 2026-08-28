package com.takeres.janus.agent.application.port

import com.takeres.janus.agent.domain.Agent
import com.takeres.janus.agent.domain.AgentId
import com.takeres.janus.identity.domain.UserId

interface AgentRepository {
    fun findAllByOwnerId(ownerId: UserId): List<Agent>

    fun findAllByIdsAndOwnerId(
        ids: List<AgentId>,
        ownerId: UserId,
    ): List<Agent> = ids.mapNotNull { findByIdAndOwnerId(it, ownerId) }

    fun countByIdsAndOwnerId(
        ids: Set<AgentId>,
        ownerId: UserId,
    ): Long

    fun findByIdAndOwnerId(
        id: AgentId,
        ownerId: UserId,
    ): Agent?

    fun create(agent: Agent)

    fun update(agent: Agent): Boolean
}
