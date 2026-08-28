package com.takeres.janus.chat.infrastructure.codex

import com.fasterxml.jackson.databind.ObjectMapper
import com.takeres.janus.agent.domain.ConnectorCode
import com.takeres.janus.chat.application.port.AgentModelRequest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.Duration
import java.util.Optional
import java.util.UUID

class CodexAppServerClientConfigurationTest {
    @Test
    fun `starts a persistent thread for the first agent message`() {
        val command =
            codexThreadOpenRequest(
                request = modelRequest(),
                workspacePath = "/srv/janus-workspace",
            )

        assertEquals("thread/start", command.method)
        assertEquals(false, command.params["ephemeral"])
        assertEquals("janus", command.params["serviceName"])
        assertEquals("/srv/janus-workspace", command.params["cwd"])
        assertFalse(command.params.containsKey("threadId"))
    }

    @Test
    fun `resumes the existing chat agent thread with current run overrides`() {
        val command =
            codexThreadOpenRequest(
                request = modelRequest(resumeThreadId = "thread-existing"),
                workspacePath = "/srv/janus-workspace",
            )

        assertEquals("thread/resume", command.method)
        assertEquals("thread-existing", command.params["threadId"])
        assertEquals("gpt-5.6-luna", command.params["model"])
        assertEquals("Aktuální instrukce agenta", command.params["developerInstructions"])
        assertEquals("/srv/janus-workspace", command.params["cwd"])
        assertEquals("never", command.params["approvalPolicy"])
        assertEquals("read-only", command.params["sandbox"])
        assertEquals(codexThreadConfig(setOf(ConnectorCode.KOSIK)), command.params["config"])
        assertFalse(command.params.containsKey("ephemeral"))
        assertFalse(command.params.containsKey("serviceName"))
    }

    @Test
    fun `enables and requires only the selected MCP server`() {
        assertEquals(
            mapOf(
                "mcp_servers" to
                    mapOf(
                        "kosik" to mapOf("enabled" to true, "required" to true),
                        "rohlik" to mapOf("enabled" to false),
                        "openaiDeveloperDocs" to mapOf("enabled" to false),
                    ),
                "apps" to mapOf("_default" to mapOf("enabled" to false)),
            ),
            codexThreadConfig(setOf(ConnectorCode.KOSIK)),
        )
    }

    @Test
    fun `enables every connector in a multi-connector allow-list`() {
        val config = codexThreadConfig(setOf(ConnectorCode.KOSIK, ConnectorCode.ROHLIK))

        assertEquals(
            mapOf(
                "mcp_servers" to
                    mapOf(
                        "kosik" to mapOf("enabled" to true, "required" to true),
                        "rohlik" to mapOf("enabled" to true, "required" to true),
                        "openaiDeveloperDocs" to mapOf("enabled" to false),
                    ),
                "apps" to mapOf("_default" to mapOf("enabled" to false)),
            ),
            config,
        )
    }

    @Test
    fun `fails before connecting when a run requires disabled MCP execution`() {
        val client =
            CodexAppServerClient(
                objectMapper = ObjectMapper(),
                serverUrl = "ws://127.0.0.1:1",
                configuredTokenFile = Optional.empty(),
                workspacePath = "/tmp/janus-codex-test",
                mcpEnabled = false,
                timeout = Duration.ofSeconds(1),
            )

        val exception =
            assertThrows<CodexConfigurationException> {
                client.execute(
                    AgentModelRequest(
                        runId = UUID.randomUUID(),
                        prompt = "Test",
                        developerInstructions = "Použij MCP kosik.",
                        model = "gpt-5.6-luna",
                        allowedConnectors = setOf(ConnectorCode.KOSIK),
                    ),
                    {},
                )
            }

        assertEquals("Agent Run requires MCP, but MCP execution is disabled", exception.message)
    }

    private fun modelRequest(resumeThreadId: String? = null): AgentModelRequest =
        AgentModelRequest(
            runId = UUID.randomUUID(),
            prompt = "Navazující zpráva",
            developerInstructions = "Aktuální instrukce agenta",
            model = "gpt-5.6-luna",
            allowedConnectors = setOf(ConnectorCode.KOSIK),
            resumeThreadId = resumeThreadId,
        )
}
