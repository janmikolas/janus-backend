package com.takeres.janus.identity.application.port

import com.takeres.janus.identity.domain.UserAccount

interface AuthenticatedUser {
    fun account(): UserAccount
}
