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
    name = "chat",
    indexes = [Index(name = "ix_chat_owner_user_id", columnList = "owner_user_id")],
    uniqueConstraints = [UniqueConstraint(name = "uq_chat_id_owner_user_id", columnNames = ["id", "owner_user_id"])],
)
class ChatJpaEntity(
    @field:Id
    @field:GeneratedValue(strategy = GenerationType.IDENTITY)
    @field:Column(name = "id")
    var internalId: Long? = null,
    @field:Column(name = "uuid", nullable = false, unique = true)
    var publicUuid: UUID? = null,
    @field:Column(name = "owner_user_id", nullable = false)
    var ownerUserId: UUID? = null,
    @field:Column(name = "name", nullable = false, length = 100)
    var name: String = "",
    @field:Column(name = "created_at", nullable = false)
    var createdAt: Instant = Instant.EPOCH,
    @field:Column(name = "updated_at", nullable = false)
    var updatedAt: Instant = Instant.EPOCH,
)
