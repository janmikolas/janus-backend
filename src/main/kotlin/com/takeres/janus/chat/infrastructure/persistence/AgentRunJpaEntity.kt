package com.takeres.janus.chat.infrastructure.persistence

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
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import java.time.Instant
import java.util.UUID

@Entity
@Table(
    name = "agent_run",
    indexes = [
        Index(
            name = "ix_agent_run_message_id_selection_order",
            columnList = "message_id, selection_order, created_at, uuid",
        ),
        Index(name = "ix_agent_run_agent_uuid", columnList = "agent_uuid"),
        Index(name = "ix_agent_run_status_created_at", columnList = "status, created_at, uuid"),
    ],
    uniqueConstraints = [
        UniqueConstraint(
            name = "uq_agent_run_id_owner_user_id",
            columnNames = ["id", "owner_user_id"],
        ),
    ],
)
class AgentRunJpaEntity(
    @field:Id
    @field:GeneratedValue(strategy = GenerationType.IDENTITY)
    @field:Column(name = "id")
    var internalId: Long? = null,
    @field:Column(name = "uuid", nullable = false, unique = true)
    var publicUuid: UUID? = null,
    @field:Column(name = "message_id", nullable = false)
    var messageInternalId: Long? = null,
    @field:Column(name = "owner_user_id", nullable = false)
    var ownerUserId: UUID? = null,
    @field:Column(name = "agent_id", nullable = false)
    var agentInternalId: Long? = null,
    @field:Column(name = "agent_uuid", nullable = false)
    var agentPublicUuid: UUID? = null,
    @field:Column(name = "agent_name", nullable = false, length = 100)
    var agentName: String = "",
    @field:Column(name = "agent_instructions", nullable = false)
    var agentInstructions: String = "",
    @field:ElementCollection(fetch = FetchType.EAGER)
    @field:CollectionTable(
        name = "agent_run_connector_snapshot",
        joinColumns = [JoinColumn(name = "agent_run_id")],
    )
    @field:Column(name = "connector_code", nullable = false, length = 32)
    var connectorCodes: MutableSet<String> = linkedSetOf(),
    @field:Column(name = "selection_order", nullable = false)
    var selectionOrder: Int = 0,
    @field:Column(name = "status", nullable = false, length = 16)
    var status: String = "",
    @field:Column(name = "model", nullable = false, length = 100)
    var model: String = "",
    @field:Column(name = "tool_policy", nullable = false, length = 16)
    var toolPolicy: String = "",
    @field:Column(name = "provider_thread_id", length = 255)
    var providerThreadId: String? = null,
    @field:Column(name = "provider_turn_id", length = 255)
    var providerTurnId: String? = null,
    @field:Column(name = "provider_thread_resumable", nullable = false)
    var providerThreadResumable: Boolean = false,
    @field:Column(name = "output_text", nullable = false)
    var outputText: String = "",
    @field:Column(name = "error_code", length = 100)
    var errorCode: String? = null,
    @field:Column(name = "error_message")
    var errorMessage: String? = null,
    @field:Column(name = "created_at", nullable = false)
    var createdAt: Instant = Instant.EPOCH,
    @field:Column(name = "started_at")
    var startedAt: Instant? = null,
    @field:Column(name = "completed_at")
    var completedAt: Instant? = null,
    @field:Column(name = "retry_of_agent_run_id")
    var retryOfAgentRunInternalId: Long? = null,
    @field:ManyToOne(fetch = FetchType.LAZY)
    @field:JoinColumn(
        name = "retry_of_agent_run_id",
        insertable = false,
        updatable = false,
    )
    var retryOfAgentRun: AgentRunJpaEntity? = null,
    @field:Column(name = "retry_kind", length = 16)
    var retryKind: String? = null,
    @field:Column(name = "automatic_retry_attempt", nullable = false)
    var automaticRetryAttempt: Int = 0,
)
