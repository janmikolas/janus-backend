package com.takeres.janus.identity.application.port

import com.takeres.janus.identity.domain.PasswordHash

interface PasswordHasher {
    fun hash(password: String): PasswordHash
}
