package com.takeres.janus.agent.infrastructure.persistence

import com.takeres.janus.agent.application.port.AgentRepository
import com.takeres.janus.agent.domain.Agent
import com.takeres.janus.agent.domain.AgentId
import com.takeres.janus.identity.domain.UserId
import io.quarkus.hibernate.orm.panache.kotlin.PanacheRepositoryBase
import jakarta.enterprise.context.ApplicationScoped

@ApplicationScoped
class PostgresAgentRepository :
    PanacheRepositoryBase<AgentJpaEntity, Long>,
    AgentRepository {
    override fun findAllByOwnerId(ownerId: UserId): List<Agent> =
        find("ownerUserId = ?1 order by createdAt, uuid", ownerId.value)
            .list()
            .map(AgentPersistenceMapper::toDomain)

    override fun findAllByIdsAndOwnerId(
        ids: List<AgentId>,
        ownerId: UserId,
    ): List<Agent> {
        if (ids.isEmpty()) return emptyList()
        val agentsById =
            find("ownerUserId = ?1 and uuid in ?2", ownerId.value, ids.map { it.value })
                .list()
                .map(AgentPersistenceMapper::toDomain)
                .associateBy(Agent::id)
        return ids.mapNotNull(agentsById::get)
    }

    override fun countByIdsAndOwnerId(
        ids: Set<AgentId>,
        ownerId: UserId,
    ): Long {
        if (ids.isEmpty()) return 0
        return count("ownerUserId = ?1 and uuid in ?2", ownerId.value, ids.map { it.value })
    }

    override fun findByIdAndOwnerId(
        id: AgentId,
        ownerId: UserId,
    ): Agent? = findEntity(id, ownerId)?.let(AgentPersistenceMapper::toDomain)

    override fun create(agent: Agent) {
        persistAndFlush(AgentPersistenceMapper.toEntity(agent))
    }

    override fun update(agent: Agent): Boolean {
        val entity = findEntity(agent.id, agent.ownerId) ?: return false
        entity.name = agent.name
        entity.instructions = agent.instructions
        entity.connectorCodes.clear()
        entity.connectorCodes.addAll(agent.connectorCodes.map { it.name })
        entity.updatedAt = agent.updatedAt
        flush()
        return true
    }

    private fun findEntity(
        id: AgentId,
        ownerId: UserId,
    ): AgentJpaEntity? = find("uuid = ?1 and ownerUserId = ?2", id.value, ownerId.value).firstResult()
}
