package com.takeres.janus.chat.infrastructure.persistence

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Index
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import java.time.Instant
import java.util.UUID

@Entity
@Table(
    name = "agent_run_outbox",
    indexes = [Index(name = "ix_agent_run_outbox_due", columnList = "available_at, id")],
    uniqueConstraints = [
        UniqueConstraint(name = "uq_agent_run_outbox_run_event", columnNames = ["agent_run_id", "event_type"]),
    ],
)
class AgentRunOutboxJpaEntity(
    @field:Id
    @field:GeneratedValue(strategy = GenerationType.IDENTITY)
    @field:Column(name = "id")
    var internalId: Long? = null,
    @field:Column(name = "uuid", nullable = false, unique = true)
    var publicUuid: UUID? = null,
    @field:Column(name = "agent_run_id", nullable = false)
    var agentRunInternalId: Long? = null,
    @field:Column(name = "agent_run_uuid", nullable = false)
    var agentRunPublicUuid: UUID? = null,
    @field:Column(name = "owner_user_id", nullable = false)
    var ownerUserId: UUID? = null,
    @field:Column(name = "event_type", nullable = false, length = 64)
    var eventType: String = "",
    @field:Column(name = "created_at", nullable = false)
    var createdAt: Instant = Instant.EPOCH,
    @field:Column(name = "available_at", nullable = false)
    var availableAt: Instant = createdAt,
    @field:Column(name = "published_at")
    var publishedAt: Instant? = null,
)
