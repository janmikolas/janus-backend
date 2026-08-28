package com.takeres.janus.agent.application

import com.takeres.janus.agent.application.create.CreateAgent
import com.takeres.janus.agent.application.create.CreateAgentCommand
import com.takeres.janus.agent.application.list.ListAgents
import com.takeres.janus.agent.application.port.AgentRepository
import com.takeres.janus.agent.application.update.UpdateAgent
import com.takeres.janus.agent.application.update.UpdateAgentCommand
import com.takeres.janus.agent.domain.Agent
import com.takeres.janus.agent.domain.AgentId
import com.takeres.janus.agent.domain.ConnectorCode
import com.takeres.janus.identity.application.port.AuthenticatedUser
import com.takeres.janus.identity.domain.EmailAddress
import com.takeres.janus.identity.domain.PasswordHash
import com.takeres.janus.identity.domain.UserAccount
import com.takeres.janus.identity.domain.UserId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

class AgentUseCasesTest {
    @Test
    fun `creates an agent owned by current user with multiple connectors`() {
        val owner = account("owner@example.com")
        val repository = InMemoryAgentRepository()
        val createAgent = CreateAgent(AuthenticatedAs(owner), repository)

        val created =
            createAgent.execute(
                CreateAgentCommand(
                    name = "  Můj nákup  ",
                    instructions = "Preferuj levnější variantu.",
                    connectorCodes = listOf("KOSIK", "ROHLIK"),
                ),
            )

        assertEquals(owner.id, created.ownerId)
        assertEquals("Můj nákup", created.name)
        assertEquals(setOf(ConnectorCode.KOSIK, ConnectorCode.ROHLIK), created.connectorCodes)
        assertEquals(created, repository.stored.single())
    }

    @Test
    fun `rejects unsupported connector without persisting agent`() {
        val repository = InMemoryAgentRepository()
        val createAgent = CreateAgent(AuthenticatedAs(account("owner@example.com")), repository)

        assertThrows(InvalidAgentException::class.java) {
            createAgent.execute(CreateAgentCommand("Agent", "Instrukce", listOf("UNKNOWN")))
        }

        assertEquals(emptyList<Agent>(), repository.stored)
    }

    @Test
    fun `creates an agent without custom instructions`() {
        val repository = InMemoryAgentRepository()
        val createAgent = CreateAgent(AuthenticatedAs(account("owner@example.com")), repository)

        val created = createAgent.execute(CreateAgentCommand("Agent", null, listOf("KOSIK")))

        assertEquals("", created.instructions)
        assertEquals(listOf(created), repository.stored)
    }

    @Test
    fun `updates complete connector set of own agent`() {
        val owner = account("owner@example.com")
        val repository = InMemoryAgentRepository()
        val existing = agent(owner.id, setOf(ConnectorCode.KOSIK))
        repository.stored += existing
        val updateAgent = UpdateAgent(AuthenticatedAs(owner), repository)

        val updated =
            updateAgent.execute(
                UpdateAgentCommand(
                    id = existing.id,
                    name = "Oba obchody",
                    instructions = "   ",
                    connectorCodes = listOf("KOSIK", "ROHLIK"),
                ),
            )

        assertEquals(setOf(ConnectorCode.KOSIK, ConnectorCode.ROHLIK), updated.connectorCodes)
        assertEquals("", updated.instructions)
        assertEquals(updated, repository.stored.single())
    }

    @Test
    fun `does not reveal or update another users agent`() {
        val owner = account("owner@example.com")
        val otherUser = account("other@example.com")
        val repository = InMemoryAgentRepository()
        val existing = agent(owner.id, setOf(ConnectorCode.KOSIK))
        repository.stored += existing
        val updateAgent = UpdateAgent(AuthenticatedAs(otherUser), repository)

        assertThrows(AgentNotFoundException::class.java) {
            updateAgent.execute(
                UpdateAgentCommand(existing.id, "Cizí", "Instrukce", listOf("ROHLIK")),
            )
        }

        assertEquals(existing, repository.stored.single())
    }

    @Test
    fun `lists only current users agents`() {
        val owner = account("owner@example.com")
        val otherUser = account("other@example.com")
        val repository = InMemoryAgentRepository()
        val ownAgent = agent(owner.id, setOf(ConnectorCode.KOSIK))
        repository.stored += ownAgent
        repository.stored += agent(otherUser.id, setOf(ConnectorCode.ROHLIK))

        val result = ListAgents(AuthenticatedAs(owner), repository).execute()

        assertEquals(listOf(ownAgent), result)
    }

    private class AuthenticatedAs(
        private val user: UserAccount,
    ) : AuthenticatedUser {
        override fun account(): UserAccount = user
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

        override fun update(agent: Agent): Boolean {
            val index = stored.indexOfFirst { it.id == agent.id && it.ownerId == agent.ownerId }
            if (index < 0) return false
            stored[index] = agent
            return true
        }
    }

    private companion object {
        fun account(email: String): UserAccount =
            UserAccount(
                id = UserId(UUID.randomUUID()),
                email = requireNotNull(EmailAddress.parse(email)),
                passwordHash = PasswordHash("hash"),
                createdAt = Instant.EPOCH,
            )

        fun agent(
            ownerId: UserId,
            connectorCodes: Set<ConnectorCode>,
        ): Agent =
            Agent(
                id = AgentId(UUID.randomUUID()),
                ownerId = ownerId,
                name = "Agent",
                instructions = "Původní instrukce.",
                connectorCodes = connectorCodes,
                createdAt = Instant.EPOCH,
                updatedAt = Instant.EPOCH,
            )
    }
}
