package com.takeres.janus.chat.presentation.rest.v1

import com.takeres.janus.agent.domain.AgentId
import com.takeres.janus.agent.domain.ConnectorCode
import com.takeres.janus.chat.domain.AgentRun
import com.takeres.janus.chat.domain.AgentRunId
import com.takeres.janus.chat.domain.AgentRunRetryKind
import com.takeres.janus.chat.domain.AgentRunStatus
import com.takeres.janus.chat.domain.AgentRunToolPolicy
import com.takeres.janus.chat.domain.ChatId
import com.takeres.janus.chat.domain.ChatMessageId
import com.takeres.janus.identity.domain.UserId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

class ChatRestModelsTest {
    @Test
    fun `never exposes an unknown persisted failure code or message`() {
        val response =
            AgentRunResponse.from(
                failedRun().copy(
                    errorCode = "PROVIDER_INTERNAL_FAILURE",
                    errorMessage = "Raw provider detail that must stay private",
                ),
            )

        assertEquals("AGENT_EXECUTION_FAILED", response.errorCode)
        assertEquals("Agent odpověď nedokončil. Zkuste to prosím znovu.", response.errorMessage)
    }

    @Test
    fun `maps historical provider-specific failure and retry provenance to the public contract`() {
        val sourceId = AgentRunId(UUID.randomUUID())
        val response =
            AgentRunResponse.from(
                failedRun().copy(
                    errorCode = "codex_disconnected",
                    errorMessage = "Spojení s Codexem bylo přerušeno.",
                    retryOfId = sourceId,
                    retryKind = AgentRunRetryKind.MANUAL,
                ),
            )

        assertEquals("AGENT_UNAVAILABLE", response.errorCode)
        assertEquals("Agent je dočasně nedostupný. Zkuste to prosím znovu.", response.errorMessage)
        assertFalse(response.errorMessage.orEmpty().contains("Codex", ignoreCase = true))
        assertEquals(sourceId.value, response.retryOfUuid)
        assertEquals("MANUAL", response.retryKind)
        assertEquals(0, response.automaticRetryAttempt)
    }

    private fun failedRun(): AgentRun =
        AgentRun(
            id = AgentRunId(UUID.randomUUID()),
            chatId = ChatId(UUID.randomUUID()),
            messageId = ChatMessageId(UUID.randomUUID()),
            ownerId = UserId(UUID.randomUUID()),
            agentId = AgentId(UUID.randomUUID()),
            agentName = "Poradce",
            agentInstructions = "",
            connectorCodes = setOf(ConnectorCode.KOSIK),
            selectionOrder = 0,
            status = AgentRunStatus.FAILED,
            model = "gpt-5.6-luna",
            toolPolicy = AgentRunToolPolicy.MCP_ALLOWLIST,
            providerThreadId = null,
            providerTurnId = null,
            outputText = "",
            errorCode = "AGENT_EXECUTION_FAILED",
            errorMessage = "Agent odpověď nedokončil.",
            createdAt = Instant.parse("2026-08-28T10:00:00Z"),
            startedAt = Instant.parse("2026-08-28T10:00:01Z"),
            completedAt = Instant.parse("2026-08-28T10:00:02Z"),
        )
}
