package com.takeres.janus.identity.infrastructure.persistence

import io.quarkus.security.jpa.Password
import io.quarkus.security.jpa.Roles
import io.quarkus.security.jpa.UserDefinition
import io.quarkus.security.jpa.Username
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant
import java.util.UUID

@Entity
@Table(name = "user_accounts")
@UserDefinition
class UserAccountJpaEntity(
    @field:Id
    var id: UUID? = null,
    @field:Column(name = "email", nullable = false, length = 320)
    var email: String = "",
    @field:Username
    @field:Column(name = "normalized_email", nullable = false, unique = true, length = 320)
    var normalizedEmail: String = "",
    @field:Password
    @field:Column(name = "password_hash", nullable = false, length = 255)
    var passwordHash: String = "",
    @field:Roles
    @field:Column(name = "roles", nullable = false, length = 255)
    var roles: String = "user",
    @field:Column(name = "created_at", nullable = false)
    var createdAt: Instant = Instant.EPOCH,
)
