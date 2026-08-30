package com.takeres.janus.chat.infrastructure.codex

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions

class CodexAppServerLauncherTest {
    @TempDir
    lateinit var temporaryDirectory: Path

    @Test
    fun `disables only MCP servers reported by Codex before starting app server`() {
        val fakeBin = Files.createDirectory(temporaryDirectory.resolve("bin"))
        val capturedArguments = temporaryDirectory.resolve("codex-arguments")
        val tokenFile = temporaryDirectory.resolve("capability-token")
        val workspace = temporaryDirectory.resolve("workspace")

        createFakeExecutables(fakeBin)
        val output = startLauncher(fakeBin, capturedArguments, tokenFile, workspace)
        val arguments = Files.readAllLines(capturedArguments)

        assertEquals(0, output.exitCode, output.text)
        assertEquals(
            listOf(
                "app-server",
                "--listen",
                "ws://0.0.0.0:4510",
                "--ws-auth",
                "capability-token",
                "--ws-token-file",
                tokenFile.toString(),
                "-c",
                "model=\"test-model\"",
                "-c",
                "mcp_servers.kosik.enabled=false",
                "-c",
                "mcp_servers.custom-tools.enabled=false",
                "-c",
                "apps._default.enabled=false",
            ),
            arguments,
        )
        assertFalse(arguments.any { it.contains("openaiDeveloperDocs") })
    }

    private fun createFakeExecutables(fakeBin: Path) {
        writeExecutable(
            fakeBin.resolve("codex"),
            """
            #!/usr/bin/env sh
            if [ "${'$'}1" = "mcp" ] && [ "${'$'}2" = "list" ] && [ "${'$'}3" = "--json" ]; then
                printf '%s\n' '[{"name":"kosik"},{"name":"custom-tools"}]'
                exit 0
            fi

            : > "${'$'}JANUS_TEST_CODEX_ARGUMENTS"
            for argument in "${'$'}@"; do
                printf '%s\n' "${'$'}argument" >> "${'$'}JANUS_TEST_CODEX_ARGUMENTS"
            done
            """.trimIndent(),
        )
        writeExecutable(
            fakeBin.resolve("jq"),
            """
            #!/usr/bin/env sh
            while IFS= read -r line; do
                :
            done
            printf '%s\n' 'mcp_servers.kosik.enabled=false'
            printf '%s\n' 'mcp_servers.custom-tools.enabled=false'
            """.trimIndent(),
        )
        writeExecutable(
            fakeBin.resolve("openssl"),
            """
            #!/usr/bin/env sh
            printf '%s\n' 'test-capability-token'
            """.trimIndent(),
        )
    }

    private fun startLauncher(
        fakeBin: Path,
        capturedArguments: Path,
        tokenFile: Path,
        workspace: Path,
    ): ProcessOutput {
        val process =
            ProcessBuilder(Path.of("infra/codex/start-app-server.sh").toAbsolutePath().toString())
                .redirectErrorStream(true)
        process.environment()["PATH"] = "$fakeBin:${System.getenv("PATH")}"
        process.environment()["JANUS_CODEX_TOKEN_FILE"] = tokenFile.toString()
        process.environment()["JANUS_CODEX_WORKSPACE_PATH"] = workspace.toString()
        process.environment()["JANUS_CODEX_MODEL"] = "test-model"
        process.environment()["JANUS_CODEX_APP_SERVER_PORT"] = "4510"
        process.environment()["JANUS_TEST_CODEX_ARGUMENTS"] = capturedArguments.toString()

        val runningProcess = process.start()
        val output = runningProcess.inputStream.bufferedReader().use { it.readText() }
        return ProcessOutput(runningProcess.waitFor(), output)
    }

    private fun writeExecutable(
        path: Path,
        contents: String,
    ) {
        Files.writeString(path, "$contents\n")
        Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rwx------"))
    }

    private data class ProcessOutput(
        val exitCode: Int,
        val text: String,
    )
}
