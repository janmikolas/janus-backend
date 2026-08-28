package com.takeres.janus.chat.infrastructure.servicebus

import com.takeres.janus.agent.domain.AgentId
import com.takeres.janus.chat.application.port.PendingAgentRunDispatch
import com.takeres.janus.chat.domain.AgentRunId
import com.takeres.janus.chat.domain.ChatId
import com.takeres.janus.identity.domain.UserId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

class ServiceBusAgentRunRuntimeTest {
    @Test
    fun `uses one stable session for runs of the same agent in the same chat`() {
        val chatId = ChatId(UUID.randomUUID())
        val agentId = AgentId(UUID.randomUUID())

        val first = dispatch(chatId = chatId, agentId = agentId).toServiceBusMessage()
        val second = dispatch(chatId = chatId, agentId = agentId).toServiceBusMessage()

        assertEquals("chat:${chatId.value}:agent:${agentId.value}", first.sessionId)
        assertEquals(first.sessionId, second.sessionId)
    }

    @Test
    fun `separates sessions when either chat or agent differs`() {
        val chatId = ChatId(UUID.randomUUID())
        val agentId = AgentId(UUID.randomUUID())
        val original = dispatch(chatId = chatId, agentId = agentId).toServiceBusMessage()

        val otherChat = dispatch(chatId = ChatId(UUID.randomUUID()), agentId = agentId).toServiceBusMessage()
        val otherAgent = dispatch(chatId = chatId, agentId = AgentId(UUID.randomUUID())).toServiceBusMessage()

        assertNotEquals(original.sessionId, otherChat.sessionId)
        assertNotEquals(original.sessionId, otherAgent.sessionId)
    }

    @Test
    fun `keeps durable run and outbox identifiers on the queued message`() {
        val dispatch = dispatch()

        val message = dispatch.toServiceBusMessage()

        assertEquals(dispatch.agentRunId.value.toString(), message.body.toString())
        assertEquals(dispatch.agentRunId.value.toString(), message.messageId)
        assertEquals(dispatch.eventId.toString(), message.correlationId)
        assertEquals("agent-run.requested.v1", message.subject)
    }

    private fun dispatch(
        chatId: ChatId = ChatId(UUID.randomUUID()),
        agentId: AgentId = AgentId(UUID.randomUUID()),
    ): PendingAgentRunDispatch =
        PendingAgentRunDispatch(
            eventId = UUID.randomUUID(),
            agentRunId = AgentRunId(UUID.randomUUID()),
            chatId = chatId,
            agentId = agentId,
            ownerId = UserId(UUID.randomUUID()),
            createdAt = Instant.parse("2026-08-28T12:00:00Z"),
        )
}
