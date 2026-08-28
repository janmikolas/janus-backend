package com.takeres.janus.chat.infrastructure.codex

import com.fasterxml.jackson.databind.ObjectMapper
import com.takeres.janus.chat.application.port.AgentModelFailurePhase
import com.takeres.janus.chat.application.port.AgentModelRequest
import com.takeres.janus.chat.application.port.AgentModelTransientException
import io.quarkus.runtime.Startup
import org.junit.jupiter.api.Assertions.assertDoesNotThrow
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.net.ServerSocket
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.util.Optional

class CodexAppServerClientStartupTest {
    @TempDir
    lateinit var temporaryDirectory: Path

    @Test
    fun `initializes eagerly without opening a server connection`() {
        assertNotNull(CodexAppServerClient::class.java.getAnnotation(Startup::class.java))

        assertDoesNotThrow {
            CodexAppServerClient(
                objectMapper = ObjectMapper(),
                serverUrl = "ws://127.0.0.1:1",
                configuredTokenFile = Optional.empty(),
                workspacePath = "/tmp/janus-codex-test",
                mcpEnabled = false,
                timeout = Duration.ofSeconds(1),
            )
        }
    }

    @Test
    fun `marks a connection failure before turn start as safe for retry`() {
        val tokenFile = temporaryDirectory.resolve("capability-token")
        Files.writeString(tokenFile, "test-token")
        val closedPort = ServerSocket(0).use { it.localPort }
        val client =
            CodexAppServerClient(
                objectMapper = ObjectMapper(),
                serverUrl = "ws://127.0.0.1:$closedPort",
                configuredTokenFile = Optional.of(tokenFile.toString()),
                workspacePath = temporaryDirectory.toString(),
                mcpEnabled = false,
                timeout = Duration.ofSeconds(1),
            )

        val failure =
            assertThrows(AgentModelTransientException::class.java) {
                client.execute(
                    AgentModelRequest(
                        runId = java.util.UUID.randomUUID(),
                        prompt = "test",
                        developerInstructions = "",
                        model = "gpt-5.6-luna",
                        allowedConnectors = emptySet(),
                    ),
                ) {}
            }

        assertEquals(AgentModelFailurePhase.SAFE_BEFORE_TURN_REQUEST, failure.phase)
    }
}
