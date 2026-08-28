package com.takeres.janus.chat.integration

import com.takeres.janus.chat.application.execution.AutomaticAgentRunRetryScheduler
import com.takeres.janus.chat.application.port.AgentModelFailurePhase
import com.takeres.janus.chat.application.port.AgentRunOutboxRepository
import com.takeres.janus.chat.application.port.AgentRunRepository
import com.takeres.janus.chat.domain.AgentRunId
import com.takeres.janus.chat.domain.AgentRunRetryKind
import io.agroal.api.AgroalDataSource
import io.quarkus.test.junit.QuarkusTest
import io.quarkus.test.junit.QuarkusTestProfile
import io.quarkus.test.junit.TestProfile
import jakarta.inject.Inject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.sql.Connection
import java.sql.PreparedStatement
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID

@Tag("integration")
@QuarkusTest
@TestProfile(AgentRunOutboxRepositoryTestProfile::class)
class PostgresAgentRunOutboxRepositoryTest {
    @Inject
    lateinit var dataSource: AgroalDataSource

    @Inject
    lateinit var outbox: AgentRunOutboxRepository

    @Inject
    lateinit var agentRuns: AgentRunRepository

    @Inject
    lateinit var automaticRetryScheduler: AutomaticAgentRunRetryScheduler

    @Test
    fun `loads only due dispatches in durable fifo order with their session ids`() {
        val first = insertFixture(availableAt = Instant.parse("2026-08-28T12:00:00Z"))
        val second = insertFixture(availableAt = Instant.parse("2026-08-28T12:00:00Z"))
        val future = insertFixture(availableAt = Instant.parse("2026-08-28T12:01:00Z"))
        val fixtures = listOf(first, second, future)

        try {
            val fixtureEventIds = fixtures.mapTo(hashSetOf(), OutboxFixture::eventId)
            val due =
                outbox
                    .findDue(Instant.parse("2026-08-28T12:00:30Z"), 1_000)
                    .filter { it.eventId in fixtureEventIds }
            val dispatch = due.first()

            assertEquals(listOf(first.eventId, second.eventId), due.map { it.eventId })
            assertEquals(first.runId, dispatch.agentRunId.value)
            assertEquals(first.chatId, dispatch.chatId.value)
            assertEquals(first.agentId, dispatch.agentId.value)
            assertEquals(first.ownerId, dispatch.ownerId.value)
            assertNotNull(dispatch.createdAt)
        } finally {
            fixtures.forEach { deleteFixture(it.ownerId) }
        }
    }

    @Test
    fun `creates one durable automatic child and preserves its first schedule on duplicate request`() {
        val fixture = insertFixture(availableAt = Instant.parse("2026-08-28T12:00:00Z"))
        try {
            val source = requireNotNull(agentRuns.findById(AgentRunId(fixture.runId)))
            val firstCandidate =
                source.copy(
                    id = AgentRunId(UUID.randomUUID()),
                    createdAt = Instant.parse("2026-08-28T12:00:01Z"),
                    retryOfId = source.id,
                    retryKind = AgentRunRetryKind.AUTOMATIC,
                    automaticRetryAttempt = 1,
                )
            val firstAvailableAt = Instant.parse("2026-08-28T12:00:03Z")
            val first = requireNotNull(agentRuns.createRetry(source.id, firstCandidate, firstAvailableAt))
            val duplicate =
                requireNotNull(
                    agentRuns.createRetry(
                        source.id,
                        firstCandidate.copy(id = AgentRunId(UUID.randomUUID())),
                        Instant.parse("2026-08-28T12:00:09Z"),
                    ),
                )

            assertEquals(first.id, duplicate.id)
            dataSource.connection.use { connection ->
                connection
                    .prepareStatement(
                        "SELECT COUNT(*) FROM agent_run WHERE retry_of_agent_run_id = " +
                            "(SELECT id FROM agent_run WHERE uuid = ?) AND retry_kind = 'AUTOMATIC'",
                    ).use { statement ->
                        statement.setObject(1, fixture.runId)
                        statement.executeQuery().use { result ->
                            check(result.next())
                            assertEquals(1L, result.getLong(1))
                        }
                    }
                connection
                    .prepareStatement(
                        "SELECT available_at FROM agent_run_outbox WHERE agent_run_uuid = ?",
                    ).use { statement ->
                        statement.setObject(1, first.id.value)
                        statement.executeQuery().use { result ->
                            check(result.next())
                            val persistedAvailableAt = result.getObject(1, OffsetDateTime::class.java).toInstant()
                            assertEquals(firstAvailableAt, persistedAvailableAt)
                        }
                    }
            }
        } finally {
            deleteFixture(fixture.ownerId)
        }
    }

    @Test
    fun `fails a running source and schedules its first retry atomically`() {
        val fixture = insertFixture(availableAt = Instant.parse("2026-08-28T12:00:00Z"))
        try {
            markRunning(fixture)

            val result =
                automaticRetryScheduler.failAndSchedule(
                    runId = AgentRunId(fixture.runId),
                    outputText = "",
                    errorCode = "AGENT_UNAVAILABLE",
                    errorMessage = "Agent je dočasně nedostupný.",
                    failurePhase = AgentModelFailurePhase.SAFE_BEFORE_TURN_REQUEST,
                )

            assertEquals("FAILED", result.failedRun?.status?.name)
            assertEquals(AgentRunRetryKind.AUTOMATIC, result.automaticRetry?.retryKind)
            assertEquals(1, result.automaticRetry?.automaticRetryAttempt)
            val retry = requireNotNull(result.automaticRetry)
            val notDueYet =
                outbox
                    .findDue(retry.createdAt.plusSeconds(1), 1_000)
                    .none { it.agentRunId == retry.id }
            assertTrue(notDueYet)
            val scheduledWhenDue =
                outbox
                    .findDue(retry.createdAt.plusSeconds(2), 1_000)
                    .any { it.agentRunId == retry.id }
            assertTrue(scheduledWhenDue)
        } finally {
            deleteFixture(fixture.ownerId)
        }
    }

    private fun insertFixture(availableAt: Instant): OutboxFixture {
        val fixture = OutboxFixture(availableAt = availableAt)
        dataSource.connection.use { connection ->
            connection.autoCommit = false
            try {
                insertUser(connection, fixture)
                val agentInternalId = insertAgent(connection, fixture)
                val chatInternalId = insertChat(connection, fixture)
                val messageInternalId = insertMessage(connection, fixture, chatInternalId)
                val runInternalId = insertRun(connection, fixture, messageInternalId, agentInternalId)
                insertOutbox(connection, fixture, runInternalId)
                connection.commit()
            } catch (exception: Exception) {
                connection.rollback()
                throw exception
            }
        }
        return fixture
    }

    private fun markRunning(fixture: OutboxFixture) {
        dataSource.connection.use { connection ->
            connection
                .prepareStatement("UPDATE agent_run SET status = 'RUNNING', started_at = ? WHERE uuid = ?")
                .use { statement ->
                    statement.setObject(1, fixture.createdAt.atOffset(ZoneOffset.UTC))
                    statement.setObject(2, fixture.runId)
                    assertEquals(1, statement.executeUpdate())
                }
        }
    }

    private fun insertUser(
        connection: Connection,
        fixture: OutboxFixture,
    ) {
        connection
            .prepareStatement(
                """
                INSERT INTO user_accounts (id, email, normalized_email, password_hash, roles, created_at)
                VALUES (?, ?, ?, ?, 'user', ?)
                """.trimIndent(),
            ).use { statement ->
                val email = "outbox-${fixture.ownerId}@example.test"
                statement.setObject(1, fixture.ownerId)
                statement.setString(2, email)
                statement.setString(3, email)
                statement.setString(4, "not-used")
                statement.setObject(5, fixture.createdAt.atOffset(ZoneOffset.UTC))
                statement.executeUpdate()
            }
    }

    private fun insertAgent(
        connection: Connection,
        fixture: OutboxFixture,
    ): Long =
        insertReturningId(
            connection,
            """
            INSERT INTO agent (uuid, owner_user_id, name, instructions, created_at, updated_at)
            VALUES (?, ?, 'Outbox agent', '', ?, ?)
            RETURNING id
            """.trimIndent(),
        ) { statement ->
            statement.setObject(1, fixture.agentId)
            statement.setObject(2, fixture.ownerId)
            statement.setObject(3, fixture.createdAt.atOffset(ZoneOffset.UTC))
            statement.setObject(4, fixture.createdAt.atOffset(ZoneOffset.UTC))
        }

    private fun insertChat(
        connection: Connection,
        fixture: OutboxFixture,
    ): Long =
        insertReturningId(
            connection,
            """
            INSERT INTO chat (uuid, owner_user_id, name, created_at, updated_at)
            VALUES (?, ?, 'Outbox chat', ?, ?)
            RETURNING id
            """.trimIndent(),
        ) { statement ->
            statement.setObject(1, fixture.chatId)
            statement.setObject(2, fixture.ownerId)
            statement.setObject(3, fixture.createdAt.atOffset(ZoneOffset.UTC))
            statement.setObject(4, fixture.createdAt.atOffset(ZoneOffset.UTC))
        }

    private fun insertMessage(
        connection: Connection,
        fixture: OutboxFixture,
        chatInternalId: Long,
    ): Long =
        insertReturningId(
            connection,
            """
            INSERT INTO chat_message (uuid, chat_id, owner_user_id, text, execution_mode, created_at)
            VALUES (?, ?, ?, 'Execute', 'SINGLE', ?)
            RETURNING id
            """.trimIndent(),
        ) { statement ->
            statement.setObject(1, UUID.randomUUID())
            statement.setLong(2, chatInternalId)
            statement.setObject(3, fixture.ownerId)
            statement.setObject(4, fixture.createdAt.atOffset(ZoneOffset.UTC))
        }

    private fun insertRun(
        connection: Connection,
        fixture: OutboxFixture,
        messageInternalId: Long,
        agentInternalId: Long,
    ): Long =
        insertReturningId(
            connection,
            """
            INSERT INTO agent_run (
                uuid, message_id, owner_user_id, agent_id, agent_uuid, agent_name,
                agent_instructions, selection_order, status, model, tool_policy,
                output_text, created_at
            )
            VALUES (?, ?, ?, ?, ?, 'Outbox agent', '', 0, 'QUEUED', 'gpt-5.6-luna', 'DISABLED', '', ?)
            RETURNING id
            """.trimIndent(),
        ) { statement ->
            statement.setObject(1, fixture.runId)
            statement.setLong(2, messageInternalId)
            statement.setObject(3, fixture.ownerId)
            statement.setLong(4, agentInternalId)
            statement.setObject(5, fixture.agentId)
            statement.setObject(6, fixture.createdAt.atOffset(ZoneOffset.UTC))
        }

    private fun insertOutbox(
        connection: Connection,
        fixture: OutboxFixture,
        runInternalId: Long,
    ) {
        connection
            .prepareStatement(
                """
                INSERT INTO agent_run_outbox (
                    uuid, agent_run_id, agent_run_uuid, owner_user_id, event_type, created_at, available_at
                )
                VALUES (?, ?, ?, ?, 'AGENT_RUN_REQUESTED', ?, ?)
                """.trimIndent(),
            ).use { statement ->
                statement.setObject(1, fixture.eventId)
                statement.setLong(2, runInternalId)
                statement.setObject(3, fixture.runId)
                statement.setObject(4, fixture.ownerId)
                statement.setObject(5, fixture.createdAt.atOffset(ZoneOffset.UTC))
                statement.setObject(6, fixture.availableAt.atOffset(ZoneOffset.UTC))
                statement.executeUpdate()
            }
    }

    private fun insertReturningId(
        connection: Connection,
        sql: String,
        bind: (PreparedStatement) -> Unit,
    ): Long =
        connection.prepareStatement(sql).use { statement ->
            bind(statement)
            statement.executeQuery().use { result ->
                check(result.next()) { "Insert did not return an internal id" }
                result.getLong(1)
            }
        }

    private fun deleteFixture(ownerId: UUID) {
        dataSource.connection.use { connection ->
            connection.prepareStatement("DELETE FROM chat WHERE owner_user_id = ?").use { statement ->
                statement.setObject(1, ownerId)
                statement.executeUpdate()
            }
            connection.prepareStatement("DELETE FROM user_accounts WHERE id = ?").use { statement ->
                statement.setObject(1, ownerId)
                statement.executeUpdate()
            }
        }
    }

    private data class OutboxFixture(
        val ownerId: UUID = UUID.randomUUID(),
        val agentId: UUID = UUID.randomUUID(),
        val chatId: UUID = UUID.randomUUID(),
        val runId: UUID = UUID.randomUUID(),
        val eventId: UUID = UUID.randomUUID(),
        val createdAt: Instant = Instant.parse("2026-08-28T12:00:00Z"),
        val availableAt: Instant,
    )
}

class AgentRunOutboxRepositoryTestProfile : QuarkusTestProfile {
    override fun getConfigOverrides(): Map<String, String> =
        mapOf(
            "quarkus.mongodb.devservices.enabled" to "false",
            "quarkus.mongodb.connection-string" to "mongodb://localhost:27017",
            "quarkus.mongodb.health.enabled" to "false",
            "quarkus.otel.exporter.otlp.enabled" to "false",
            "janus.execution.enabled" to "false",
        )
}
