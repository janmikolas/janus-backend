package com.takeres.janus.chat.application.retry

import com.takeres.janus.agent.domain.AgentId
import com.takeres.janus.agent.domain.ConnectorCode
import com.takeres.janus.chat.application.AgentRunNotFoundException
import com.takeres.janus.chat.application.AgentRunRetryConflictException
import com.takeres.janus.chat.application.port.AgentRunRepository
import com.takeres.janus.chat.domain.AgentRun
import com.takeres.janus.chat.domain.AgentRunId
import com.takeres.janus.chat.domain.AgentRunRetryKind
import com.takeres.janus.chat.domain.AgentRunStatus
import com.takeres.janus.chat.domain.AgentRunToolPolicy
import com.takeres.janus.chat.domain.ChatId
import com.takeres.janus.chat.domain.ChatMessageId
import com.takeres.janus.identity.application.port.AuthenticatedUser
import com.takeres.janus.identity.domain.EmailAddress
import com.takeres.janus.identity.domain.PasswordHash
import com.takeres.janus.identity.domain.UserAccount
import com.takeres.janus.identity.domain.UserId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

class RetryAgentRunTest {
    @Test
    fun `creates a new queued attempt from an owned failed run without changing its snapshot`() {
        val source = failedRun()
        val repository = RecordingAgentRunRepository(source)
        val retry =
            RetryAgentRun(AuthenticatedAs(account(source.ownerId)), repository).execute(
                RetryAgentRunCommand(source.chatId, source.id),
            )

        assertNotEquals(source.id, retry.id)
        assertEquals(source.id, retry.retryOfId)
        assertEquals(AgentRunRetryKind.MANUAL, retry.retryKind)
        assertEquals(0, retry.automaticRetryAttempt)
        assertEquals(AgentRunStatus.QUEUED, retry.status)
        assertEquals(source.messageId, retry.messageId)
        assertEquals(source.agentId, retry.agentId)
        assertEquals(source.agentName, retry.agentName)
        assertEquals(source.agentInstructions, retry.agentInstructions)
        assertEquals(source.connectorCodes, retry.connectorCodes)
        assertEquals(source.model, retry.model)
        assertEquals(source.toolPolicy, retry.toolPolicy)
        assertEquals("", retry.outputText)
        assertNull(retry.providerThreadId)
        assertNull(retry.providerTurnId)
        assertNull(retry.errorCode)
        assertNull(retry.errorMessage)
        assertNull(retry.startedAt)
        assertNull(retry.completedAt)
        assertEquals(source, repository.source)
        assertEquals(retry, repository.retry)
    }

    @Test
    fun `does not reveal a run through another chat or owner`() {
        val source = failedRun()
        val repository = RecordingAgentRunRepository(source)
        val useCase = RetryAgentRun(AuthenticatedAs(account(source.ownerId)), repository)

        assertThrows(AgentRunNotFoundException::class.java) {
            useCase.execute(RetryAgentRunCommand(ChatId(UUID.randomUUID()), source.id))
        }
        assertThrows(AgentRunNotFoundException::class.java) {
            RetryAgentRun(
                AuthenticatedAs(account(UserId(UUID.randomUUID()))),
                repository,
            ).execute(RetryAgentRunCommand(source.chatId, source.id))
        }
        assertNull(repository.retry)
    }

    @Test
    fun `rejects retry for a run that did not fail`() {
        val source = failedRun().copy(status = AgentRunStatus.COMPLETED, errorCode = null, errorMessage = null)
        val repository = RecordingAgentRunRepository(source)

        assertThrows(AgentRunRetryConflictException::class.java) {
            RetryAgentRun(AuthenticatedAs(account(source.ownerId)), repository).execute(
                RetryAgentRunCommand(source.chatId, source.id),
            )
        }
        assertNull(repository.retry)
    }

    private class AuthenticatedAs(
        private val user: UserAccount,
    ) : AuthenticatedUser {
        override fun account(): UserAccount = user
    }

    private class RecordingAgentRunRepository(
        val source: AgentRun,
    ) : AgentRunRepository {
        var retry: AgentRun? = null

        override fun findById(id: AgentRunId): AgentRun? = source.takeIf { it.id == id }

        override fun findByIdAndOwnerId(
            id: AgentRunId,
            ownerId: UserId,
        ): AgentRun? = source.takeIf { it.id == id && it.ownerId == ownerId }

        override fun createRetry(
            sourceId: AgentRunId,
            retry: AgentRun,
            availableAt: Instant,
        ): AgentRun? {
            if (sourceId != source.id) return null
            this.retry = retry
            return retry
        }

        override fun findResumableThreadId(
            chatId: ChatId,
            agentId: AgentId,
            ownerId: UserId,
        ): String? = error("Not used")

        override fun claimQueued(
            id: AgentRunId,
            startedAt: Instant,
        ): AgentRun? = error("Not used")

        override fun updateOutput(
            id: AgentRunId,
            outputText: String,
        ): AgentRun? = error("Not used")

        override fun recordProviderExecution(
            id: AgentRunId,
            threadId: String,
            turnId: String,
        ): AgentRun? = error("Not used")

        override fun complete(
            id: AgentRunId,
            outputText: String,
            completedAt: Instant,
        ): AgentRun? = error("Not used")

        override fun fail(
            id: AgentRunId,
            outputText: String,
            errorCode: String,
            errorMessage: String,
            completedAt: Instant,
        ): AgentRun? = error("Not used")

        override fun cancel(
            id: AgentRunId,
            completedAt: Instant,
        ): AgentRun? = error("Not used")
    }

    private companion object {
        fun failedRun(): AgentRun =
            AgentRun(
                id = AgentRunId(UUID.randomUUID()),
                chatId = ChatId(UUID.randomUUID()),
                messageId = ChatMessageId(UUID.randomUUID()),
                ownerId = UserId(UUID.randomUUID()),
                agentId = AgentId(UUID.randomUUID()),
                agentName = "Nákupní poradce",
                agentInstructions = "Porovnej ceny.",
                connectorCodes = setOf(ConnectorCode.KOSIK),
                selectionOrder = 0,
                status = AgentRunStatus.FAILED,
                model = "gpt-5.6-luna",
                toolPolicy = AgentRunToolPolicy.MCP_ALLOWLIST,
                providerThreadId = "thread-1",
                providerTurnId = "turn-1",
                outputText = "Částečný výstup",
                errorCode = "AGENT_EXECUTION_FAILED",
                errorMessage = "Agent odpověď nedokončil.",
                createdAt = Instant.parse("2026-08-28T10:00:00Z"),
                startedAt = Instant.parse("2026-08-28T10:00:01Z"),
                completedAt = Instant.parse("2026-08-28T10:00:02Z"),
            )

        fun account(ownerId: UserId): UserAccount =
            UserAccount(
                id = ownerId,
                email = requireNotNull(EmailAddress.parse("retry@example.test")),
                passwordHash = PasswordHash("hash"),
                createdAt = Instant.EPOCH,
            )
    }
}
