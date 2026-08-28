package com.takeres.janus.agent.domain

import com.takeres.janus.identity.domain.UserId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

class AgentTest {
    @Test
    fun `allows an agent without custom instructions`() {
        val agent =
            Agent(
                id = AgentId(UUID.randomUUID()),
                ownerId = UserId(UUID.randomUUID()),
                name = "Nákupní agent",
                instructions = "",
                connectorCodes = setOf(ConnectorCode.KOSIK),
                createdAt = Instant.EPOCH,
                updatedAt = Instant.EPOCH,
            )

        assertEquals("", agent.instructions)
    }

    @Test
    fun `requires at least one connector`() {
        assertThrows(IllegalArgumentException::class.java) {
            Agent(
                id = AgentId(UUID.randomUUID()),
                ownerId = UserId(UUID.randomUUID()),
                name = "Nákupní agent",
                instructions = "Najdi nejlepší cenu.",
                connectorCodes = emptySet(),
                createdAt = Instant.EPOCH,
                updatedAt = Instant.EPOCH,
            )
        }
    }
}
