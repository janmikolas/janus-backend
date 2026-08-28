package com.takeres.janus.chat.domain

import com.takeres.janus.agent.domain.AgentId
import com.takeres.janus.agent.domain.ConnectorCode
import com.takeres.janus.identity.domain.UserId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

class AgentRunTest {
    @Test
    fun `accepts independently completed and failed terminal runs`() {
        val completed =
            run(
                status = AgentRunStatus.COMPLETED,
                outputText = "Hotovo",
                completedAt = NOW.plusSeconds(1),
            )
        val failed =
            run(
                status = AgentRunStatus.FAILED,
                outputText = "Částečný výstup",
                errorCode = "provider_error",
                errorMessage = "Provider selhal.",
                completedAt = NOW.plusSeconds(2),
            )

        assertEquals(AgentRunStatus.COMPLETED, completed.status)
        assertEquals(AgentRunStatus.FAILED, failed.status)
        assertEquals("Částečný výstup", failed.outputText)
    }

    @Test
    fun `rejects inconsistent lifecycle data`() {
        assertThrows(IllegalArgumentException::class.java) {
            run(status = AgentRunStatus.RUNNING, startedAt = null)
        }
        assertThrows(IllegalArgumentException::class.java) {
            run(status = AgentRunStatus.FAILED, completedAt = NOW.plusSeconds(1))
        }
        assertThrows(IllegalArgumentException::class.java) {
            run(status = AgentRunStatus.QUEUED, providerThreadId = "thread-1", startedAt = null)
        }
    }

    @Test
    fun `requires connector provenance to match the tool policy`() {
        val allowlisted =
            run(
                status = AgentRunStatus.RUNNING,
                toolPolicy = AgentRunToolPolicy.MCP_ALLOWLIST,
                connectorCodes = setOf(ConnectorCode.KOSIK, ConnectorCode.ROHLIK),
            )

        assertEquals(setOf(ConnectorCode.KOSIK, ConnectorCode.ROHLIK), allowlisted.connectorCodes)
        assertThrows(IllegalArgumentException::class.java) {
            run(status = AgentRunStatus.RUNNING, toolPolicy = AgentRunToolPolicy.MCP_ALLOWLIST)
        }
        assertThrows(IllegalArgumentException::class.java) {
            run(status = AgentRunStatus.RUNNING, connectorCodes = setOf(ConnectorCode.KOSIK))
        }
    }

    private companion object {
        val NOW: Instant = Instant.parse("2026-08-28T10:00:00Z")

        fun run(
            status: AgentRunStatus,
            outputText: String = "",
            errorCode: String? = null,
            errorMessage: String? = null,
            providerThreadId: String? = null,
            startedAt: Instant? = NOW,
            completedAt: Instant? = null,
            toolPolicy: AgentRunToolPolicy = AgentRunToolPolicy.DISABLED,
            connectorCodes: Set<ConnectorCode> = emptySet(),
        ): AgentRun =
            AgentRun(
                id = AgentRunId(UUID.randomUUID()),
                chatId = ChatId(UUID.randomUUID()),
                messageId = ChatMessageId(UUID.randomUUID()),
                ownerId = UserId(UUID.randomUUID()),
                agentId = AgentId(UUID.randomUUID()),
                agentName = "Agent",
                agentInstructions = "Instrukce",
                connectorCodes = connectorCodes,
                selectionOrder = 0,
                status = status,
                model = "gpt-5.6-luna",
                toolPolicy = toolPolicy,
                providerThreadId = providerThreadId,
                providerTurnId = null,
                outputText = outputText,
                errorCode = errorCode,
                errorMessage = errorMessage,
                createdAt = NOW,
                startedAt = startedAt,
                completedAt = completedAt,
            )
    }
}
