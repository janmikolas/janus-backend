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
    name = "chat_message",
    indexes = [Index(name = "ix_chat_message_chat_id_created_at", columnList = "chat_id, created_at, uuid")],
    uniqueConstraints = [
        UniqueConstraint(name = "uq_chat_message_id_owner_user_id", columnNames = ["id", "owner_user_id"]),
    ],
)
class ChatMessageJpaEntity(
    @field:Id
    @field:GeneratedValue(strategy = GenerationType.IDENTITY)
    @field:Column(name = "id")
    var internalId: Long? = null,
    @field:Column(name = "uuid", nullable = false, unique = true)
    var publicUuid: UUID? = null,
    @field:Column(name = "chat_id", nullable = false)
    var chatInternalId: Long? = null,
    @field:Column(name = "owner_user_id", nullable = false)
    var ownerUserId: UUID? = null,
    @field:Column(name = "text", nullable = false, length = 20_000)
    var text: String = "",
    @field:Column(name = "execution_mode", nullable = false, length = 16)
    var executionMode: String = "",
    @field:Column(name = "created_at", nullable = false)
    var createdAt: Instant = Instant.EPOCH,
)
