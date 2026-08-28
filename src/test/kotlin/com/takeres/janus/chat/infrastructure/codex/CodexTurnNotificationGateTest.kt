package com.takeres.janus.chat.infrastructure.codex

import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CodexTurnNotificationGateTest {
    private val objectMapper = ObjectMapper()

    @Test
    fun `buffers notifications until turn start response and discards stale resumed turn events`() {
        val gate = CodexTurnNotificationGate()
        val consumed = mutableListOf<String>()
        gate.activateThread("thread-resumed")

        gate.accept(notification("old", "stale")) { consumed += it.params.path("delta").asText() }
        gate.accept(notification("new", "first")) { consumed += it.params.path("delta").asText() }

        assertEquals(emptyList<String>(), consumed)
        gate.activateTurn("new") { consumed += it.params.path("delta").asText() }
        gate.accept(notification("old", "late stale")) { consumed += it.params.path("delta").asText() }
        gate.accept(notification("new", "second")) { consumed += it.params.path("delta").asText() }

        assertEquals(listOf("first", "second"), consumed)
    }

    private fun notification(
        turnId: String,
        delta: String,
    ): CodexTurnNotification =
        CodexTurnNotification(
            method = "item/agentMessage/delta",
            params =
                objectMapper
                    .createObjectNode()
                    .put("threadId", "thread-resumed")
                    .put("turnId", turnId)
                    .put("delta", delta),
        )
}
