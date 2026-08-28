package com.takeres.janus.identity.infrastructure.persistence

import com.takeres.janus.identity.domain.EmailAddress
import com.takeres.janus.identity.domain.PasswordHash
import com.takeres.janus.identity.domain.UserAccount
import com.takeres.janus.identity.domain.UserId

internal object UserAccountPersistenceMapper {
    fun toEntity(account: UserAccount): UserAccountJpaEntity =
        UserAccountJpaEntity(
            id = account.id.value,
            email = account.email.value,
            normalizedEmail = account.email.normalized,
            passwordHash = account.passwordHash.value,
            roles = "user",
            createdAt = account.createdAt,
        )

    fun toDomain(entity: UserAccountJpaEntity): UserAccount {
        val id = requireNotNull(entity.id) { "Persisted user account is missing its ID" }
        val email = requireNotNull(EmailAddress.parse(entity.email)) { "Persisted user account has an invalid email" }
        return UserAccount(
            id = UserId(id),
            email = email,
            passwordHash = PasswordHash(entity.passwordHash),
            createdAt = entity.createdAt,
        )
    }
}
