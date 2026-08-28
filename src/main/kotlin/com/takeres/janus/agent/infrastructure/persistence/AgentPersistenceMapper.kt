package com.takeres.janus.agent.infrastructure.persistence

import com.takeres.janus.agent.domain.Agent
import com.takeres.janus.agent.domain.AgentId
import com.takeres.janus.agent.domain.ConnectorCode
import com.takeres.janus.identity.domain.UserId

internal object AgentPersistenceMapper {
    fun toEntity(agent: Agent): AgentJpaEntity =
        AgentJpaEntity(
            uuid = agent.id.value,
            ownerUserId = agent.ownerId.value,
            name = agent.name,
            instructions = agent.instructions,
            connectorCodes = agent.connectorCodes.mapTo(linkedSetOf()) { it.name },
            createdAt = agent.createdAt,
            updatedAt = agent.updatedAt,
        )

    fun toDomain(entity: AgentJpaEntity): Agent =
        Agent(
            id = AgentId(requireNotNull(entity.uuid) { "Persisted agent is missing its public UUID" }),
            ownerId = UserId(requireNotNull(entity.ownerUserId) { "Persisted agent is missing its owner" }),
            name = entity.name,
            instructions = entity.instructions,
            connectorCodes =
                entity.connectorCodes.mapTo(linkedSetOf()) { code ->
                    requireNotNull(ConnectorCode.parse(code)) { "Persisted agent has unknown connector '$code'" }
                },
            createdAt = entity.createdAt,
            updatedAt = entity.updatedAt,
        )
}
