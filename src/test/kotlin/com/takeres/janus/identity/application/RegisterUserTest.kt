package com.takeres.janus.identity.application

import com.takeres.janus.agent.application.create.DefaultStarterAgentProvisioner
import com.takeres.janus.agent.application.port.AgentRepository
import com.takeres.janus.agent.domain.Agent
import com.takeres.janus.agent.domain.AgentId
import com.takeres.janus.agent.domain.ConnectorCode
import com.takeres.janus.identity.application.port.PasswordHasher
import com.takeres.janus.identity.application.port.UserAccountRepository
import com.takeres.janus.identity.application.registration.RegisterUser
import com.takeres.janus.identity.application.registration.RegisterUserCommand
import com.takeres.janus.identity.domain.PasswordHash
import com.takeres.janus.identity.domain.UserAccount
import com.takeres.janus.identity.domain.UserId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class RegisterUserTest {
    @Test
    fun `registers account with normalized email and hashed password`() {
        val repository = InMemoryUserAccountRepository()
        val agentRepository = InMemoryAgentRepository()
        val registerUser = RegisterUser(repository, StubPasswordHasher, DefaultStarterAgentProvisioner(agentRepository))

        val account = registerUser.execute(RegisterUserCommand("User@Example.COM", "correct horse battery staple"))

        assertEquals("user@example.com", account.email.normalized)
        assertEquals("hashed-password", account.passwordHash.value)
        assertEquals(account, repository.accounts.single())
        assertEquals(listOf("Košík", "Rohlík"), agentRepository.stored.map(Agent::name))
        assertEquals(
            listOf(setOf(ConnectorCode.KOSIK), setOf(ConnectorCode.ROHLIK)),
            agentRepository.stored.map(Agent::connectorCodes),
        )
        assertEquals(listOf(account.id, account.id), agentRepository.stored.map(Agent::ownerId))
    }

    @Test
    fun `rejects duplicate normalized email`() {
        val repository = InMemoryUserAccountRepository()
        val registerUser =
            RegisterUser(
                repository,
                StubPasswordHasher,
                DefaultStarterAgentProvisioner(InMemoryAgentRepository()),
            )
        registerUser.execute(RegisterUserCommand("user@example.com", "correct horse battery staple"))

        assertThrows(EmailAlreadyRegisteredException::class.java) {
            registerUser.execute(RegisterUserCommand("USER@example.com", "another secure password"))
        }
    }

    @Test
    fun `rejects short password`() {
        val registerUser =
            RegisterUser(
                InMemoryUserAccountRepository(),
                StubPasswordHasher,
                DefaultStarterAgentProvisioner(InMemoryAgentRepository()),
            )

        assertThrows(InvalidRegistrationException::class.java) {
            registerUser.execute(RegisterUserCommand("user@example.com", "too-short"))
        }
    }

    private class InMemoryUserAccountRepository : UserAccountRepository {
        val accounts = mutableListOf<UserAccount>()

        override fun existsByNormalizedEmail(email: String): Boolean = accounts.any { it.email.normalized == email }

        override fun findByNormalizedEmail(email: String): UserAccount? = accounts.find { it.email.normalized == email }

        override fun create(account: UserAccount) {
            accounts += account
        }
    }

    private object StubPasswordHasher : PasswordHasher {
        override fun hash(password: String): PasswordHash = PasswordHash("hashed-password")
    }

    private class InMemoryAgentRepository : AgentRepository {
        val stored = mutableListOf<Agent>()

        override fun findAllByOwnerId(ownerId: UserId): List<Agent> = stored.filter { it.ownerId == ownerId }

        override fun countByIdsAndOwnerId(
            ids: Set<AgentId>,
            ownerId: UserId,
        ): Long = stored.count { it.id in ids && it.ownerId == ownerId }.toLong()

        override fun findByIdAndOwnerId(
            id: AgentId,
            ownerId: UserId,
        ): Agent? = stored.find { it.id == id && it.ownerId == ownerId }

        override fun create(agent: Agent) {
            stored += agent
        }

        override fun update(agent: Agent): Boolean = error("Not used")
    }
}
