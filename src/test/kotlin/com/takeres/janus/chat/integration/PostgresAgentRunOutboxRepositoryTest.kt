package com.takeres.janus.chat.integration

import com.takeres.janus.chat.application.port.AgentRunOutboxRepository
import io.agroal.api.AgroalDataSource
import io.quarkus.test.junit.QuarkusTest
import io.quarkus.test.junit.QuarkusTestProfile
import io.quarkus.test.junit.TestProfile
import jakarta.inject.Inject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.sql.Connection
import java.sql.PreparedStatement
import java.time.Instant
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

    @Test
    fun `loads chat and agent ids for an unpublished dispatch`() {
        val fixture = insertFixture()

        try {
            val dispatch = outbox.findUnpublished(1_000).single { it.eventId == fixture.eventId }

            assertEquals(fixture.runId, dispatch.agentRunId.value)
            assertEquals(fixture.chatId, dispatch.chatId.value)
            assertEquals(fixture.agentId, dispatch.agentId.value)
            assertEquals(fixture.ownerId, dispatch.ownerId.value)
            assertNotNull(dispatch.createdAt)
        } finally {
            deleteFixture(fixture.ownerId)
        }
    }

    private fun insertFixture(): OutboxFixture {
        val fixture = OutboxFixture()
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
                    uuid, agent_run_id, agent_run_uuid, owner_user_id, event_type, created_at
                )
                VALUES (?, ?, ?, ?, 'AGENT_RUN_REQUESTED', ?)
                """.trimIndent(),
            ).use { statement ->
                statement.setObject(1, fixture.eventId)
                statement.setLong(2, runInternalId)
                statement.setObject(3, fixture.runId)
                statement.setObject(4, fixture.ownerId)
                statement.setObject(5, fixture.createdAt.atOffset(ZoneOffset.UTC))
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
    )
}

class AgentRunOutboxRepositoryTestProfile : QuarkusTestProfile {
    override fun getConfigOverrides(): Map<String, String> =
        mapOf(
            "quarkus.mongodb.devservices.enabled" to "false",
            "quarkus.mongodb.connection-string" to "mongodb://localhost:27017",
            "quarkus.mongodb.health.enabled" to "false",
            "quarkus.otel.exporter.otlp.enabled" to "false",
        )
}
