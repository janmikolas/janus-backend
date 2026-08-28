package com.takeres.janus.identity.infrastructure.security

import com.takeres.janus.identity.application.port.PasswordHasher
import com.takeres.janus.identity.domain.PasswordHash
import io.quarkus.elytron.security.common.BcryptUtil
import jakarta.enterprise.context.ApplicationScoped

@ApplicationScoped
class BcryptPasswordHasher : PasswordHasher {
    override fun hash(password: String): PasswordHash = PasswordHash(BcryptUtil.bcryptHash(password))
}
