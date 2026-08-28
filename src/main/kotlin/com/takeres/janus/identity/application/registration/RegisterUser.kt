package com.takeres.janus.identity.application.registration

import com.takeres.janus.identity.application.EmailAlreadyRegisteredException
import com.takeres.janus.identity.application.InvalidRegistrationException
import com.takeres.janus.identity.application.port.PasswordHasher
import com.takeres.janus.identity.application.port.StarterAgentProvisioner
import com.takeres.janus.identity.application.port.UserAccountRepository
import com.takeres.janus.identity.domain.EmailAddress
import com.takeres.janus.identity.domain.UserAccount
import com.takeres.janus.identity.domain.UserId
import jakarta.enterprise.context.ApplicationScoped
import jakarta.transaction.Transactional
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.util.UUID

class RegisterUserCommand(
    val email: String?,
    val password: String?,
) {
    override fun toString(): String = "RegisterUserCommand(email=$email, password=<redacted>)"
}

@ApplicationScoped
class RegisterUser(
    private val userAccounts: UserAccountRepository,
    private val passwordHasher: PasswordHasher,
    private val starterAgentProvisioner: StarterAgentProvisioner,
) {
    @Transactional
    fun execute(command: RegisterUserCommand): UserAccount {
        val email = validatedEmail(command.email)
        val password = validatedPassword(command.password)
        if (userAccounts.existsByNormalizedEmail(email.normalized)) {
            throw EmailAlreadyRegisteredException()
        }

        val account =
            UserAccount(
                id = UserId(UUID.randomUUID()),
                email = email,
                passwordHash = passwordHasher.hash(password),
                createdAt = Instant.now(),
            )
        userAccounts.create(account)
        starterAgentProvisioner.provisionFor(account.id)
        return account
    }

    private fun validatedEmail(value: String?): EmailAddress =
        EmailAddress.parse(value)
            ?: throw InvalidRegistrationException("Zadejte platnou e-mailovou adresu.")

    private fun validatedPassword(value: String?): String {
        val password = value ?: throw InvalidRegistrationException("Heslo je povinné.")
        val invalidLength =
            password.length < MINIMUM_PASSWORD_LENGTH ||
                password.toByteArray(StandardCharsets.UTF_8).size > MAXIMUM_PASSWORD_BYTES
        if (invalidLength) {
            throw InvalidRegistrationException("Heslo musí mít alespoň 12 znaků a nejvýše 72 bajtů.")
        }
        return password
    }

    private companion object {
        const val MINIMUM_PASSWORD_LENGTH = 12
        const val MAXIMUM_PASSWORD_BYTES = 72
    }
}
