package com.takeres.janus.agent.infrastructure.persistence

import jakarta.persistence.CollectionTable
import jakarta.persistence.Column
import jakarta.persistence.ElementCollection
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Index
import jakarta.persistence.JoinColumn
import jakarta.persistence.Table
import java.time.Instant
import java.util.UUID

@Entity
@Table(
    name = "agent",
    indexes = [Index(name = "ix_agent_owner_user_id", columnList = "owner_user_id")],
)
class AgentJpaEntity(
    @field:Id
    @field:GeneratedValue(strategy = GenerationType.IDENTITY)
    @field:Column(name = "id")
    var internalId: Long? = null,
    @field:Column(name = "uuid", nullable = false, unique = true)
    var uuid: UUID? = null,
    @field:Column(name = "owner_user_id", nullable = false)
    var ownerUserId: UUID? = null,
    @field:Column(name = "name", nullable = false, length = 100)
    var name: String = "",
    @field:Column(name = "instructions", nullable = false, length = 20_000)
    var instructions: String = "",
    @field:ElementCollection(fetch = FetchType.EAGER)
    @field:CollectionTable(
        name = "agent_connector",
        joinColumns = [JoinColumn(name = "agent_id")],
    )
    @field:Column(name = "connector_code", nullable = false, length = 32)
    var connectorCodes: MutableSet<String> = linkedSetOf(),
    @field:Column(name = "created_at", nullable = false)
    var createdAt: Instant = Instant.EPOCH,
    @field:Column(name = "updated_at", nullable = false)
    var updatedAt: Instant = Instant.EPOCH,
)
