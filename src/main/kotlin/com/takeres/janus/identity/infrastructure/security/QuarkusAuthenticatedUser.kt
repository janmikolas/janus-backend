package com.takeres.janus.identity.infrastructure.security

import com.takeres.janus.identity.application.port.AuthenticatedUser
import com.takeres.janus.identity.application.port.UserAccountRepository
import com.takeres.janus.identity.domain.UserAccount
import io.quarkus.security.UnauthorizedException
import io.quarkus.security.identity.SecurityIdentity
import jakarta.enterprise.context.RequestScoped

@RequestScoped
class QuarkusAuthenticatedUser(
    private val securityIdentity: SecurityIdentity,
    private val userAccounts: UserAccountRepository,
) : AuthenticatedUser {
    override fun account(): UserAccount {
        if (securityIdentity.isAnonymous) throw UnauthorizedException()
        return userAccounts.findByNormalizedEmail(securityIdentity.principal.name)
            ?: throw UnauthorizedException()
    }
}
