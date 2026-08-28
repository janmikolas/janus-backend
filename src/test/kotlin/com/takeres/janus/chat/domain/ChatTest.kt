package com.takeres.janus.chat.domain

import com.takeres.janus.agent.domain.AgentId
import com.takeres.janus.identity.domain.UserId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

class ChatTest {
    @Test
    fun `requires non blank name`() {
        assertThrows(IllegalArgumentException::class.java) {
            chat(name = "   ")
        }
    }

    @Test
    fun `adds message to history and advances update time`() {
        val existing = chat()
        val message =
            UserMessage(
                id = ChatMessageId(UUID.randomUUID()),
                text = "Porovnej ceny.",
                executionMode = ExecutionMode.SINGLE,
                agentIds = listOf(AgentId(UUID.randomUUID())),
                createdAt = Instant.parse("2026-08-28T10:00:00Z"),
            )

        val updated = existing.addMessage(message)

        assertEquals(listOf(message), updated.messages)
        assertEquals(message.createdAt, updated.updatedAt)
    }

    private companion object {
        fun chat(name: String = "Nákup"): Chat =
            Chat(
                id = ChatId(UUID.randomUUID()),
                ownerId = UserId(UUID.randomUUID()),
                name = name,
                messages = emptyList(),
                createdAt = Instant.EPOCH,
                updatedAt = Instant.EPOCH,
            )
    }
}
