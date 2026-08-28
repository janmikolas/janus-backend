package com.takeres.janus.chat.infrastructure.codex

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ObjectNode
import com.takeres.janus.agent.domain.ConnectorCode
import com.takeres.janus.chat.application.port.AgentModelClient
import com.takeres.janus.chat.application.port.AgentModelProgress
import com.takeres.janus.chat.application.port.AgentModelProgressListener
import com.takeres.janus.chat.application.port.AgentModelRequest
import com.takeres.janus.chat.application.port.AgentModelResult
import com.takeres.janus.chat.application.port.AgentRunInterrupter
import com.takeres.janus.chat.domain.AgentRunId
import io.quarkus.runtime.Startup
import jakarta.enterprise.context.ApplicationScoped
import org.eclipse.microprofile.config.inject.ConfigProperty
import org.jboss.logging.Logger
import java.net.URI
import java.net.http.HttpClient
import java.net.http.WebSocket
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.util.Optional
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@ApplicationScoped
@Startup
class CodexAppServerClient(
    private val objectMapper: ObjectMapper,
    @ConfigProperty(name = "janus.execution.codex.url") private val serverUrl: String,
    @ConfigProperty(name = "janus.execution.codex.token-file")
    configuredTokenFile: Optional<String>,
    @ConfigProperty(name = "janus.execution.codex.workspace-path") private val workspacePath: String,
    @ConfigProperty(name = "janus.execution.codex.mcp-enabled") private val mcpEnabled: Boolean,
    @ConfigProperty(name = "janus.execution.codex.timeout") private val timeout: Duration,
) : AgentModelClient,
    AgentRunInterrupter {
    private val tokenFile = configuredTokenFile.orElse("")
    private val httpClient: HttpClient =
        HttpClient
            .newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build()
    private val activeExecutions = ConcurrentHashMap<UUID, ActiveCodexExecution>()
    private val pendingInterruptions = ConcurrentHashMap.newKeySet<UUID>()

    override fun interrupt(runId: AgentRunId) {
        pendingInterruptions.add(runId.value)
        activeExecutions[runId.value]?.requestInterrupt()
    }

    @Suppress("ThrowsCount")
    override fun execute(
        request: AgentModelRequest,
        listener: AgentModelProgressListener,
    ): AgentModelResult {
        if (request.allowedConnectors.isNotEmpty() && !mcpEnabled) {
            throw CodexConfigurationException("Agent Run requires MCP, but MCP execution is disabled")
        }
        val activeExecution = ActiveCodexExecution()
        check(activeExecutions.putIfAbsent(request.runId, activeExecution) == null) {
            "Agent Run ${request.runId} is already active"
        }
        return try {
            if (request.runId in pendingInterruptions) {
                activeExecution.requestInterrupt()
            }
            val session = CodexSession(objectMapper, listener)
            val token = readCapabilityToken()
            val webSocket =
                httpClient
                    .newWebSocketBuilder()
                    .connectTimeout(Duration.ofSeconds(10))
                    .header("Authorization", "Bearer $token")
                    .buildAsync(URI.create(serverUrl), session)
                    .get(10, TimeUnit.SECONDS)

            try {
                initialize(webSocket, session)
                val threadId = openThread(webSocket, session, request)
                session.activateThread(threadId)
                val turnId = startTurn(webSocket, session, threadId, request)
                session.activateTurn(turnId)
                listener.onProgress(AgentModelProgress.Started(threadId, turnId))
                activeExecution.activate(webSocket, session, threadId, turnId)

                val terminal = session.awaitTerminal(timeout)
                when (terminal.status) {
                    "completed" -> {
                        AgentModelResult(
                            providerThreadId = threadId,
                            providerTurnId = turnId,
                            outputText = terminal.outputText,
                        )
                    }

                    "interrupted" -> {
                        throw CodexExecutionException("CODEX_INTERRUPTED", "Codex turn was interrupted")
                    }

                    else -> {
                        throw CodexExecutionException("CODEX_TURN_FAILED", terminal.error ?: "Codex turn failed")
                    }
                }
            } finally {
                webSocket.sendClose(WebSocket.NORMAL_CLOSURE, "completed")
            }
        } finally {
            activeExecutions.remove(request.runId, activeExecution)
            pendingInterruptions.remove(request.runId)
        }
    }

    private inner class ActiveCodexExecution {
        private val lock = Any()
        private var interruptRequested = false
        private var interruptSent = false
        private var activeTurn: ActiveCodexTurn? = null

        fun activate(
            webSocket: WebSocket,
            session: CodexSession,
            threadId: String,
            turnId: String,
        ) {
            val turnToInterrupt =
                synchronized(lock) {
                    check(activeTurn == null) { "Codex execution already has an active turn" }
                    activeTurn = ActiveCodexTurn(webSocket, session, threadId, turnId)
                    takeInterruptibleTurn()
                }
            turnToInterrupt?.interruptSafely()
        }

        fun requestInterrupt() {
            val turnToInterrupt =
                synchronized(lock) {
                    interruptRequested = true
                    takeInterruptibleTurn()
                }
            turnToInterrupt?.interruptSafely()
        }

        private fun takeInterruptibleTurn(): ActiveCodexTurn? {
            val turn = activeTurn
            if (!interruptRequested || interruptSent || turn == null) return null
            interruptSent = true
            return turn
        }
    }

    private inner class ActiveCodexTurn(
        private val webSocket: WebSocket,
        private val session: CodexSession,
        private val threadId: String,
        private val turnId: String,
    ) {
        @Suppress("TooGenericExceptionCaught")
        fun interruptSafely() {
            try {
                val response =
                    session.request(
                        webSocket,
                        TURN_INTERRUPT_REQUEST_ID,
                        "turn/interrupt",
                        mapOf("threadId" to threadId, "turnId" to turnId),
                    )
                requireSuccessful(response, "turn/interrupt")
            } catch (exception: Exception) {
                LOG.warnf(exception, "Could not interrupt Codex turn %s for thread %s", turnId, threadId)
            }
        }
    }

    private fun initialize(
        webSocket: WebSocket,
        session: CodexSession,
    ) {
        val response =
            session.request(
                webSocket,
                INITIALIZE_REQUEST_ID,
                "initialize",
                mapOf(
                    "clientInfo" to
                        mapOf(
                            "name" to "janus",
                            "title" to "Janus",
                            "version" to "0.1.0",
                        ),
                    "capabilities" to mapOf("experimentalApi" to true),
                ),
            )
        requireSuccessful(response, "initialize")
        session.notify(webSocket, "initialized", emptyMap<String, Any>())
    }

    private fun openThread(
        webSocket: WebSocket,
        session: CodexSession,
        request: AgentModelRequest,
    ): String {
        val command = codexThreadOpenRequest(request, workspacePath)
        val response =
            session.request(
                webSocket,
                THREAD_OPEN_REQUEST_ID,
                command.method,
                command.params,
            )
        requireSuccessful(response, command.method)
        val threadId =
            response
                .path("result")
                .path("thread")
                .path("id")
                .textValue()
                ?: throw CodexProtocolException("${command.method} response is missing result.thread.id")
        request.resumeThreadId?.let { expectedThreadId ->
            if (threadId != expectedThreadId) {
                throw CodexProtocolException(
                    "thread/resume returned thread '$threadId' instead of '$expectedThreadId'",
                )
            }
        }
        return threadId
    }

    private fun startTurn(
        webSocket: WebSocket,
        session: CodexSession,
        threadId: String,
        request: AgentModelRequest,
    ): String {
        val response =
            session.request(
                webSocket,
                TURN_START_REQUEST_ID,
                "turn/start",
                mapOf(
                    "threadId" to threadId,
                    "input" to listOf(mapOf("type" to "text", "text" to request.prompt)),
                    "clientUserMessageId" to request.runId.toString(),
                ),
            )
        requireSuccessful(response, "turn/start")
        return response
            .path("result")
            .path("turn")
            .path("id")
            .textValue()
            ?: throw CodexProtocolException("turn/start response is missing result.turn.id")
    }

    private fun requireSuccessful(
        response: JsonNode,
        operation: String,
    ) {
        val error = response.path("error")
        if (!error.isMissingNode && !error.isNull) {
            val message = error.path("message").asText("Unknown app-server error")
            throw CodexProtocolException("$operation failed: $message")
        }
    }

    private fun readCapabilityToken(): String {
        val token =
            tokenFile
                .takeIf(String::isNotBlank)
                ?.let(Path::of)
                ?.takeIf { path -> Files.isRegularFile(path) && Files.isReadable(path) }
                ?.let { path -> runCatching { Files.readString(path).trim() }.getOrNull() }
                ?.takeIf(String::isNotBlank)
        return token
            ?: throw CodexConfigurationException("Configured Codex capability-token file is unavailable")
    }

    private companion object {
        val LOG: Logger = Logger.getLogger(CodexAppServerClient::class.java)
        const val INITIALIZE_REQUEST_ID = 1L
        const val THREAD_OPEN_REQUEST_ID = 2L
        const val TURN_START_REQUEST_ID = 3L
        const val TURN_INTERRUPT_REQUEST_ID = 4L
    }
}

internal data class CodexThreadOpenRequest(
    val method: String,
    val params: Map<String, Any?>,
)

internal fun codexThreadOpenRequest(
    request: AgentModelRequest,
    workspacePath: String,
): CodexThreadOpenRequest {
    val overrides =
        mapOf(
            "model" to request.model,
            "cwd" to workspacePath,
            "developerInstructions" to request.developerInstructions,
            "approvalPolicy" to "never",
            "sandbox" to "read-only",
            "config" to codexThreadConfig(request.allowedConnectors),
        )
    return request.resumeThreadId?.let { threadId ->
        CodexThreadOpenRequest(
            method = "thread/resume",
            params = mapOf("threadId" to threadId) + overrides,
        )
    } ?: CodexThreadOpenRequest(
        method = "thread/start",
        params = overrides + mapOf("ephemeral" to false, "serviceName" to "janus"),
    )
}

internal fun codexThreadConfig(allowedConnectors: Set<ConnectorCode>): Map<String, Any> =
    mapOf(
        "mcp_servers" to
            mapOf(
                "kosik" to mcpServerConfig(ConnectorCode.KOSIK in allowedConnectors),
                "rohlik" to mcpServerConfig(ConnectorCode.ROHLIK in allowedConnectors),
                "openaiDeveloperDocs" to mapOf("enabled" to false),
            ),
        "apps" to mapOf("_default" to mapOf("enabled" to false)),
    )

private fun mcpServerConfig(enabled: Boolean): Map<String, Boolean> =
    if (enabled) {
        mapOf("enabled" to true, "required" to true)
    } else {
        mapOf("enabled" to false)
    }

private data class CodexTerminal(
    val status: String,
    val outputText: String,
    val error: String?,
)

@Suppress("TooManyFunctions")
private class CodexSession(
    private val objectMapper: ObjectMapper,
    private val listener: AgentModelProgressListener,
) : WebSocket.Listener {
    private val pendingRequests = ConcurrentHashMap<Long, CompletableFuture<JsonNode>>()
    private val terminal = CompletableFuture<CodexTerminal>()
    private val activeThreadId = AtomicReference<String?>()
    private val activeTurnId = AtomicReference<String?>()
    private val output = StringBuilder()
    private val partialFrame = StringBuilder()

    fun activateThread(threadId: String) {
        activeThreadId.set(threadId)
    }

    fun activateTurn(turnId: String) {
        val eventTurnId = activeTurnId.get()
        if (eventTurnId == null) {
            activeTurnId.set(turnId)
        } else {
            check(eventTurnId == turnId) { "Codex turn response does not match its streamed notifications" }
        }
    }

    fun request(
        webSocket: WebSocket,
        id: Long,
        method: String,
        params: Map<String, Any?>,
    ): JsonNode {
        val response = CompletableFuture<JsonNode>()
        check(pendingRequests.putIfAbsent(id, response) == null) { "Duplicate app-server request ID $id" }
        send(
            webSocket,
            objectMapper
                .createObjectNode()
                .put("method", method)
                .put("id", id)
                .set("params", objectMapper.valueToTree(params)),
        )
        return try {
            response.get(REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        } finally {
            pendingRequests.remove(id)
        }
    }

    fun notify(
        webSocket: WebSocket,
        method: String,
        params: Map<String, Any?>,
    ) {
        send(
            webSocket,
            objectMapper
                .createObjectNode()
                .put("method", method)
                .set("params", objectMapper.valueToTree(params)),
        )
    }

    fun awaitTerminal(timeout: Duration): CodexTerminal = terminal.get(timeout.toMillis(), TimeUnit.MILLISECONDS)

    override fun onOpen(webSocket: WebSocket) {
        webSocket.request(1)
    }

    override fun onText(
        webSocket: WebSocket,
        data: CharSequence,
        last: Boolean,
    ): CompletionStage<*> {
        synchronized(partialFrame) {
            partialFrame.append(data)
            if (last) {
                val message = partialFrame.toString()
                partialFrame.setLength(0)
                receive(message)
            }
        }
        webSocket.request(1)
        return CompletableFuture.completedFuture(null)
    }

    override fun onClose(
        webSocket: WebSocket,
        statusCode: Int,
        reason: String,
    ): CompletionStage<*> {
        if (!terminal.isDone) {
            terminal.completeExceptionally(CodexProtocolException("Codex app-server connection closed: $statusCode"))
        }
        return CompletableFuture.completedFuture(null)
    }

    override fun onError(
        webSocket: WebSocket,
        error: Throwable,
    ) {
        pendingRequests.values.forEach { it.completeExceptionally(error) }
        terminal.completeExceptionally(error)
    }

    private fun receive(rawMessage: String) {
        val message = objectMapper.readTree(rawMessage)
        if (message.has("id")) {
            pendingRequests[message.path("id").asLong()]?.complete(message)
            return
        }

        val method = message.path("method").asText()
        val params = message.path("params")
        if (!matchesActiveTurn(params)) return

        when (method) {
            "item/agentMessage/delta" -> {
                val delta = params.path("delta").asText()
                val snapshot =
                    synchronized(output) {
                        output.append(delta)
                        output.toString()
                    }
                listener.onProgress(AgentModelProgress.Output(snapshot))
            }

            "turn/completed" -> {
                completeTurn(params.path("turn"))
            }

            "error" -> {
                if (!params.path("willRetry").asBoolean(false)) {
                    terminal.complete(
                        CodexTerminal(
                            status = "failed",
                            outputText = currentOutput(),
                            error = params.path("error").path("message").asText("Codex app-server error"),
                        ),
                    )
                }
            }
        }
    }

    @Suppress("ReturnCount")
    private fun matchesActiveTurn(params: JsonNode): Boolean {
        val expectedThread = activeThreadId.get() ?: return false
        val threadId = params.path("threadId").asText()
        val turnId =
            if (params.has("turnId")) {
                params.path("turnId").asText()
            } else {
                params.path("turn").path("id").asText()
            }
        if (threadId != expectedThread || turnId.isBlank()) return false
        val expectedTurn = activeTurnId.get()
        return if (expectedTurn == null) {
            activeTurnId.compareAndSet(null, turnId) || activeTurnId.get() == turnId
        } else {
            turnId == expectedTurn
        }
    }

    private fun completeTurn(turn: JsonNode) {
        val error = turn.path("error")
        terminal.complete(
            CodexTerminal(
                status = turn.path("status").asText("failed"),
                outputText = currentOutput(),
                error =
                    if (error.isMissingNode || error.isNull) {
                        null
                    } else {
                        error.path("message").asText("Codex turn failed")
                    },
            ),
        )
    }

    private fun currentOutput(): String = synchronized(output) { output.toString() }

    private fun send(
        webSocket: WebSocket,
        message: ObjectNode,
    ) {
        webSocket.sendText(objectMapper.writeValueAsString(message), true).join()
    }

    private companion object {
        const val REQUEST_TIMEOUT_SECONDS = 30L
    }
}

class CodexConfigurationException(
    message: String,
) : IllegalStateException(message)

class CodexProtocolException(
    message: String,
) : IllegalStateException(message)

class CodexExecutionException(
    val code: String,
    message: String,
) : IllegalStateException(message)
