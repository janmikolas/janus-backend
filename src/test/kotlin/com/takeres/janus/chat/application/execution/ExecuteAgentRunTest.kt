package com.takeres.janus.chat.application.execution

import com.takeres.janus.agent.domain.AgentId
import com.takeres.janus.agent.domain.ConnectorCode
import com.takeres.janus.chat.application.port.AgentModelClient
import com.takeres.janus.chat.application.port.AgentModelProgress
import com.takeres.janus.chat.application.port.AgentModelProgressListener
import com.takeres.janus.chat.application.port.AgentModelRequest
import com.takeres.janus.chat.application.port.AgentModelResult
import com.takeres.janus.chat.application.port.AgentRunRepository
import com.takeres.janus.chat.application.port.ChatRepository
import com.takeres.janus.chat.domain.AgentRun
import com.takeres.janus.chat.domain.AgentRunId
import com.takeres.janus.chat.domain.AgentRunStatus
import com.takeres.janus.chat.domain.AgentRunToolPolicy
import com.takeres.janus.chat.domain.Chat
import com.takeres.janus.chat.domain.ChatId
import com.takeres.janus.chat.domain.ChatMessageId
import com.takeres.janus.chat.domain.ExecutionMode
import com.takeres.janus.chat.domain.UserMessage
import com.takeres.janus.chat.infrastructure.codex.CodexExecutionException
import com.takeres.janus.chat.infrastructure.codex.CodexProtocolException
import com.takeres.janus.identity.domain.UserId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

class ExecuteAgentRunTest {
    @Test
    fun `streams independent snapshots and completes a queued run`() {
        val fixture = fixture()
        val model = SuccessfulModelClient()
        val published = mutableListOf<AgentRun>()
        val useCase =
            ExecuteAgentRun(
                AgentRunState(fixture.runs, fixture.chats),
                model,
                published::add,
            )

        val outcome = useCase.execute(fixture.run.id)

        assertEquals(AgentRunExecutionOutcome.EXECUTED, outcome)
        assertEquals(
            listOf(
                AgentRunStatus.RUNNING,
                AgentRunStatus.RUNNING,
                AgentRunStatus.RUNNING,
                AgentRunStatus.COMPLETED,
            ),
            published.map(AgentRun::status),
        )
        assertEquals("Průběžně hotovo.", fixture.runs.current.outputText)
        assertEquals("thread-1", fixture.runs.current.providerThreadId)
        assertEquals("turn-1", fixture.runs.current.providerTurnId)
        assertTrue(model.request.developerInstructions.startsWith("Použij MCP kosik."))
        assertTrue(model.request.developerInstructions.contains("Jsi zákaznický nákupní asistent pro Košík"))
        assertTrue(model.request.developerInstructions.contains("pouze z pohledu zákaznických možností služeb Košík"))
        assertTrue(model.request.developerInstructions.contains("Nikdy nevypisuj ani nezmiňuj interní Codex skilly"))
        assertTrue(
            model.request.developerInstructions.indexOf("Nikdy nevypisuj") <
                model.request.developerInstructions.indexOf("Jen stručně."),
        )
        assertEquals("Odpověz mi.", model.request.prompt)
        assertEquals(setOf(ConnectorCode.KOSIK), model.request.allowedConnectors)
        assertEquals("gpt-5.6-luna", model.request.model)
        assertEquals(null, model.request.resumeThreadId)
    }

    @Test
    fun `resumes the latest compatible thread for the same chat and agent`() {
        val fixture = fixture(resumeThreadId = "thread-existing")
        val model = SuccessfulModelClient()
        val useCase = ExecuteAgentRun(AgentRunState(fixture.runs, fixture.chats), model, {})

        useCase.execute(fixture.run.id)

        assertEquals("thread-existing", model.request.resumeThreadId)
    }

    @Test
    fun `omits blank agent instructions and preserves both connector directives in stable order`() {
        val fixture =
            fixture(
                agentInstructions = "   ",
                connectorCodes = setOf(ConnectorCode.ROHLIK, ConnectorCode.KOSIK),
            )
        val model = SuccessfulModelClient()
        val useCase = ExecuteAgentRun(AgentRunState(fixture.runs, fixture.chats), model, {})

        useCase.execute(fixture.run.id)

        val instructions = model.request.developerInstructions
        assertTrue(instructions.startsWith("Použij MCP kosik.\nPoužij MCP rohlik."))
        assertTrue(instructions.contains("Jsi zákaznický nákupní asistent pro Košík a Rohlík"))
        assertTrue(instructions.indexOf("Použij MCP kosik.") < instructions.indexOf("Použij MCP rohlik."))
        assertFalse(instructions.contains("Jen stručně."))
        assertEquals(setOf(ConnectorCode.KOSIK, ConnectorCode.ROHLIK), model.request.allowedConnectors)
    }

    @Test
    fun `gives a Rohlik-only run its customer-facing MCP persona`() {
        val fixture =
            fixture(
                agentInstructions = "Používej vykání.",
                connectorCodes = setOf(ConnectorCode.ROHLIK),
            )
        val model = SuccessfulModelClient()
        val useCase = ExecuteAgentRun(AgentRunState(fixture.runs, fixture.chats), model, {})

        useCase.execute(fixture.run.id)

        val instructions = model.request.developerInstructions
        assertTrue(instructions.startsWith("Použij MCP rohlik."))
        assertTrue(instructions.contains("Jsi zákaznický nákupní asistent pro Rohlík"))
        assertTrue(instructions.contains("pouze z pohledu zákaznických možností služeb Rohlík"))
        assertTrue(instructions.endsWith("Používej vykání."))
        assertFalse(instructions.contains("Použij MCP kosik."))
        assertEquals(setOf(ConnectorCode.ROHLIK), model.request.allowedConnectors)
    }

    @Test
    fun `persists a model failure without hiding streamed partial output`() {
        val fixture = fixture()
        val published = mutableListOf<AgentRun>()
        val useCase =
            ExecuteAgentRun(
                AgentRunState(fixture.runs, fixture.chats),
                FailingModelClient(),
                published::add,
            )

        val outcome = useCase.execute(fixture.run.id)

        assertEquals(AgentRunExecutionOutcome.EXECUTED, outcome)
        assertEquals(AgentRunStatus.FAILED, fixture.runs.current.status)
        assertEquals("Částečná odpověď", fixture.runs.current.outputText)
        assertEquals("CODEX_UPSTREAM", fixture.runs.current.errorCode)
        assertEquals(AgentRunStatus.FAILED, published.last().status)
    }

    @Test
    fun `persists a safe generic failure when Codex is unavailable`() {
        val fixture = fixture()
        val useCase =
            ExecuteAgentRun(
                AgentRunState(fixture.runs, fixture.chats),
                UnavailableModelClient(),
                {},
            )

        val outcome = useCase.execute(fixture.run.id)

        assertEquals(AgentRunExecutionOutcome.EXECUTED, outcome)
        assertEquals(AgentRunStatus.FAILED, fixture.runs.current.status)
        assertEquals("CODEX_UNAVAILABLE", fixture.runs.current.errorCode)
        assertEquals("Codex execution failed", fixture.runs.current.errorMessage)
    }

    @Test
    fun `reports an actionable failure when selected MCP authentication expired`() {
        val fixture = fixture()
        val useCase =
            ExecuteAgentRun(
                AgentRunState(fixture.runs, fixture.chats),
                AuthenticationRequiredModelClient(),
                {},
            )

        useCase.execute(fixture.run.id)

        assertEquals(AgentRunStatus.FAILED, fixture.runs.current.status)
        assertEquals("MCP_AUTH_REQUIRED", fixture.runs.current.errorCode)
        assertEquals(
            "MCP připojení vyžaduje nové přihlášení v lokálním Codexu",
            fixture.runs.current.errorMessage,
        )
    }

    @Test
    fun `does not execute a run that another consumer already claimed`() {
        val fixture = fixture(status = AgentRunStatus.RUNNING)
        val model = CountingModelClient()
        val useCase =
            ExecuteAgentRun(
                AgentRunState(fixture.runs, fixture.chats),
                model,
                { error("No event should be emitted for a duplicate delivery") },
            )

        val outcome = useCase.execute(fixture.run.id)

        assertEquals(AgentRunExecutionOutcome.ALREADY_CLAIMED, outcome)
        assertEquals(0, model.calls)
    }

    @Test
    fun `supersedes a running run and interrupts its provider execution`() {
        val fixture = fixture(status = AgentRunStatus.RUNNING)
        val interrupted = mutableListOf<AgentRunId>()
        val published = mutableListOf<AgentRun>()
        val completedAt = Instant.parse("2026-08-28T10:00:02Z")
        val useCase = SupersedeAgentRuns(fixture.runs, interrupted::add, published::add)

        useCase.supersede(listOf(fixture.run.id), completedAt)

        assertEquals(AgentRunStatus.CANCELLED, fixture.runs.current.status)
        assertEquals(completedAt, fixture.runs.current.completedAt)
        assertEquals(listOf(fixture.run.id), interrupted)
        assertEquals(listOf(AgentRunStatus.CANCELLED), published.map(AgentRun::status))
    }

    @Test
    fun `supersedes a queued run without asking the provider to interrupt`() {
        val fixture = fixture()
        val interrupted = mutableListOf<AgentRunId>()
        val useCase = SupersedeAgentRuns(fixture.runs, interrupted::add, {})

        useCase.supersede(listOf(fixture.run.id), Instant.parse("2026-08-28T10:00:02Z"))

        assertEquals(AgentRunStatus.CANCELLED, fixture.runs.current.status)
        assertEquals(emptyList<AgentRunId>(), interrupted)
    }

    @Test
    fun `keeps a superseded execution cancelled when its Codex turn reports interruption`() {
        val fixture = fixture()
        val model =
            InterruptingModelClient {
                fixture.runs.cancel(fixture.run.id, Instant.parse("2026-08-28T10:00:02Z"))
            }
        val published = mutableListOf<AgentRun>()
        val useCase = ExecuteAgentRun(AgentRunState(fixture.runs, fixture.chats), model, published::add)

        val outcome = useCase.execute(fixture.run.id)

        assertEquals(AgentRunExecutionOutcome.EXECUTED, outcome)
        assertEquals(AgentRunStatus.CANCELLED, fixture.runs.current.status)
        assertEquals(null, fixture.runs.current.errorCode)
        assertFalse(published.any { it.status == AgentRunStatus.FAILED })
    }

    private fun fixture(
        status: AgentRunStatus = AgentRunStatus.QUEUED,
        agentInstructions: String = "Jen stručně.",
        connectorCodes: Set<ConnectorCode> = setOf(ConnectorCode.KOSIK),
        resumeThreadId: String? = null,
    ): Fixture {
        val ownerId = UserId(UUID.randomUUID())
        val chatId = ChatId(UUID.randomUUID())
        val messageId = ChatMessageId(UUID.randomUUID())
        val agentId = AgentId(UUID.randomUUID())
        val run =
            AgentRun(
                id = AgentRunId(UUID.randomUUID()),
                chatId = chatId,
                messageId = messageId,
                ownerId = ownerId,
                agentId = agentId,
                agentName = "Poradce",
                agentInstructions = agentInstructions,
                connectorCodes = connectorCodes,
                selectionOrder = 0,
                status = status,
                model = "gpt-5.6-luna",
                toolPolicy = AgentRunToolPolicy.MCP_ALLOWLIST,
                providerThreadId = null,
                providerTurnId = null,
                outputText = "",
                errorCode = null,
                errorMessage = null,
                createdAt = Instant.parse("2026-08-28T10:00:00Z"),
                startedAt = if (status == AgentRunStatus.RUNNING) Instant.parse("2026-08-28T10:00:01Z") else null,
                completedAt = null,
            )
        val message =
            UserMessage(
                id = messageId,
                text = "Odpověz mi.",
                executionMode = ExecutionMode.SINGLE,
                agentIds = listOf(agentId),
                createdAt = run.createdAt,
                agentRuns = listOf(run),
            )
        val chat =
            Chat(
                id = chatId,
                ownerId = ownerId,
                name = "Test",
                messages = listOf(message),
                createdAt = run.createdAt,
                updatedAt = run.createdAt,
            )
        return Fixture(run, MutableAgentRunRepository(run, resumeThreadId), FixedChatRepository(chat))
    }
}

private data class Fixture(
    val run: AgentRun,
    val runs: MutableAgentRunRepository,
    val chats: FixedChatRepository,
)

private class SuccessfulModelClient : AgentModelClient {
    lateinit var request: AgentModelRequest

    override fun execute(
        request: AgentModelRequest,
        listener: AgentModelProgressListener,
    ): AgentModelResult {
        this.request = request
        listener.onProgress(AgentModelProgress.Started("thread-1", "turn-1"))
        listener.onProgress(AgentModelProgress.Output("Průběžně"))
        return AgentModelResult("thread-1", "turn-1", "Průběžně hotovo.")
    }
}

private class FailingModelClient : AgentModelClient {
    override fun execute(
        request: AgentModelRequest,
        listener: AgentModelProgressListener,
    ): AgentModelResult {
        listener.onProgress(AgentModelProgress.Started("thread-2", "turn-2"))
        listener.onProgress(AgentModelProgress.Output("Částečná odpověď"))
        throw CodexExecutionException("CODEX_UPSTREAM", "Poskytovatel odpověď nedokončil")
    }
}

private class UnavailableModelClient : AgentModelClient {
    override fun execute(
        request: AgentModelRequest,
        listener: AgentModelProgressListener,
    ): AgentModelResult = throw IllegalStateException("Diagnostic provider failure")
}

private class AuthenticationRequiredModelClient : AgentModelClient {
    override fun execute(
        request: AgentModelRequest,
        listener: AgentModelProgressListener,
    ): AgentModelResult =
        throw CodexProtocolException(
            "thread/start failed: required MCP servers failed to initialize: " +
                "kosik: Auth required, when send initialize request",
        )
}

private class CountingModelClient : AgentModelClient {
    var calls = 0

    override fun execute(
        request: AgentModelRequest,
        listener: AgentModelProgressListener,
    ): AgentModelResult {
        calls += 1
        error("A claimed run must not execute twice")
    }
}

private class InterruptingModelClient(
    private val beforeInterrupt: () -> Unit,
) : AgentModelClient {
    override fun execute(
        request: AgentModelRequest,
        listener: AgentModelProgressListener,
    ): AgentModelResult {
        listener.onProgress(AgentModelProgress.Started("thread-interrupted", "turn-interrupted"))
        beforeInterrupt()
        throw CodexExecutionException("CODEX_INTERRUPTED", "Codex turn was interrupted")
    }
}

private class MutableAgentRunRepository(
    initial: AgentRun,
    private val resumableThreadId: String?,
) : AgentRunRepository {
    var current: AgentRun = initial

    override fun findById(id: AgentRunId): AgentRun? = current.takeIf { it.id == id }

    override fun findByIdAndOwnerId(
        id: AgentRunId,
        ownerId: UserId,
    ): AgentRun? = current.takeIf { it.id == id && it.ownerId == ownerId }

    override fun findResumableThreadId(
        chatId: ChatId,
        agentId: AgentId,
        ownerId: UserId,
    ): String? =
        resumableThreadId.takeIf {
            current.chatId == chatId && current.agentId == agentId && current.ownerId == ownerId
        }

    override fun claimQueued(
        id: AgentRunId,
        startedAt: Instant,
    ): AgentRun? {
        if (current.id != id || current.status != AgentRunStatus.QUEUED) return null
        current = current.copy(status = AgentRunStatus.RUNNING, startedAt = startedAt)
        return current
    }

    override fun updateOutput(
        id: AgentRunId,
        outputText: String,
    ): AgentRun? = updateRunning(id) { it.copy(outputText = outputText) }

    override fun recordProviderExecution(
        id: AgentRunId,
        threadId: String,
        turnId: String,
    ): AgentRun? =
        updateRunning(id) {
            it.copy(providerThreadId = threadId, providerTurnId = turnId)
        }

    override fun complete(
        id: AgentRunId,
        outputText: String,
        completedAt: Instant,
    ): AgentRun? =
        updateRunning(id) {
            it.copy(status = AgentRunStatus.COMPLETED, outputText = outputText, completedAt = completedAt)
        }

    override fun fail(
        id: AgentRunId,
        outputText: String,
        errorCode: String,
        errorMessage: String,
        completedAt: Instant,
    ): AgentRun? =
        updateRunning(id) {
            it.copy(
                status = AgentRunStatus.FAILED,
                outputText = outputText,
                errorCode = errorCode,
                errorMessage = errorMessage,
                completedAt = completedAt,
            )
        }

    override fun cancel(
        id: AgentRunId,
        completedAt: Instant,
    ): AgentRun? {
        if (current.id != id || current.status !in setOf(AgentRunStatus.QUEUED, AgentRunStatus.RUNNING)) return null
        current = current.copy(status = AgentRunStatus.CANCELLED, completedAt = completedAt)
        return current
    }

    private fun updateRunning(
        id: AgentRunId,
        update: (AgentRun) -> AgentRun,
    ): AgentRun? {
        if (current.id != id || current.status != AgentRunStatus.RUNNING) return null
        current = update(current)
        return current
    }
}

private class FixedChatRepository(
    private val chat: Chat,
) : ChatRepository {
    override fun findAllByOwnerId(ownerId: UserId): List<Chat> = listOfNotNull(chat.takeIf { it.ownerId == ownerId })

    override fun findByIdAndOwnerId(
        id: ChatId,
        ownerId: UserId,
    ): Chat? = chat.takeIf { it.id == id && it.ownerId == ownerId }

    override fun create(chat: Chat) = error("Not used")

    override fun rename(chat: Chat): Boolean = error("Not used")

    override fun delete(
        id: ChatId,
        ownerId: UserId,
    ): Boolean = error("Not used")

    override fun addMessage(
        chat: Chat,
        message: UserMessage,
    ): Boolean = error("Not used")
}
