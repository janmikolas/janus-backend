package com.takeres.janus.identity.application.port

import com.takeres.janus.identity.domain.UserAccount

interface UserAccountRepository {
    fun existsByNormalizedEmail(email: String): Boolean

    fun findByNormalizedEmail(email: String): UserAccount?

    fun create(account: UserAccount)
}
