package com.takeres.janus.chat.infrastructure.codex

import com.fasterxml.jackson.databind.ObjectMapper
import io.quarkus.runtime.Startup
import org.junit.jupiter.api.Assertions.assertDoesNotThrow
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.Optional

class CodexAppServerClientStartupTest {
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
}
