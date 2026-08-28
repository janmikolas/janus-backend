package com.takeres.janus.identity.application.authentication

import com.takeres.janus.identity.application.port.AuthenticatedUser
import com.takeres.janus.identity.domain.UserAccount
import jakarta.enterprise.context.ApplicationScoped

@ApplicationScoped
class GetCurrentUser(
    private val authenticatedUser: AuthenticatedUser,
) {
    fun execute(): UserAccount = authenticatedUser.account()
}
