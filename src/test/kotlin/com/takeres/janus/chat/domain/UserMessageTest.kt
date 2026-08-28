package com.takeres.janus.chat.domain

import com.takeres.janus.agent.domain.AgentId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

class UserMessageTest {
    @Test
    fun `single requires exactly one selected agent`() {
        val selectedAgent = agentId()

        assertEquals(listOf(selectedAgent), message(ExecutionMode.SINGLE, listOf(selectedAgent)).agentIds)
        assertThrows(IllegalArgumentException::class.java) {
            message(ExecutionMode.SINGLE, emptyList())
        }
        assertThrows(IllegalArgumentException::class.java) {
            message(ExecutionMode.SINGLE, listOf(agentId(), agentId()))
        }
    }

    @Test
    fun `parallel requires at least one selected agent`() {
        val selectedAgents = listOf(agentId(), agentId())

        assertEquals(selectedAgents, message(ExecutionMode.PARALLEL, selectedAgents).agentIds)
        assertThrows(IllegalArgumentException::class.java) {
            message(ExecutionMode.PARALLEL, emptyList())
        }
    }

    @Test
    fun `synthesize requires at least two selected agents`() {
        val selectedAgents = listOf(agentId(), agentId())

        assertEquals(selectedAgents, message(ExecutionMode.SYNTHESIZE, selectedAgents).agentIds)
        assertThrows(IllegalArgumentException::class.java) {
            message(ExecutionMode.SYNTHESIZE, listOf(agentId()))
        }
    }

    @Test
    fun `rejects duplicate selected agent`() {
        val selectedAgent = agentId()

        assertThrows(IllegalArgumentException::class.java) {
            message(ExecutionMode.PARALLEL, listOf(selectedAgent, selectedAgent))
        }
    }

    @Test
    fun `requires non blank text`() {
        assertThrows(IllegalArgumentException::class.java) {
            UserMessage(
                id = ChatMessageId(UUID.randomUUID()),
                text = "   ",
                executionMode = ExecutionMode.SINGLE,
                agentIds = listOf(agentId()),
                createdAt = Instant.EPOCH,
            )
        }
    }

    private companion object {
        fun agentId(): AgentId = AgentId(UUID.randomUUID())

        fun message(
            executionMode: ExecutionMode,
            agentIds: List<AgentId>,
        ): UserMessage =
            UserMessage(
                id = ChatMessageId(UUID.randomUUID()),
                text = "Porovnej ceny.",
                executionMode = executionMode,
                agentIds = agentIds,
                createdAt = Instant.EPOCH,
            )
    }
}
