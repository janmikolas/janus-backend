package com.takeres.janus.identity.domain

import java.time.Instant

data class UserAccount(
    val id: UserId,
    val email: EmailAddress,
    val passwordHash: PasswordHash,
    val createdAt: Instant,
)
