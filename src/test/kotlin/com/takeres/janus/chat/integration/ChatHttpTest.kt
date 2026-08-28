package com.takeres.janus.chat.integration

import com.takeres.janus.chat.application.port.AgentRunRepository
import com.takeres.janus.chat.domain.AgentRunId
import io.agroal.api.AgroalDataSource
import io.quarkus.test.junit.QuarkusTest
import io.quarkus.test.junit.QuarkusTestProfile
import io.quarkus.test.junit.TestProfile
import io.restassured.RestAssured.given
import io.restassured.http.ContentType
import jakarta.inject.Inject
import org.hamcrest.Matchers.contains
import org.hamcrest.Matchers.equalTo
import org.hamcrest.Matchers.everyItem
import org.hamcrest.Matchers.hasSize
import org.hamcrest.Matchers.notNullValue
import org.hamcrest.Matchers.nullValue
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.sql.SQLException
import java.time.Instant
import java.util.UUID

@Suppress("LargeClass")
@Tag("integration")
@QuarkusTest
@TestProfile(ChatTestProfile::class)
class ChatHttpTest {
    @Inject
    lateinit var dataSource: AgroalDataSource

    @Inject
    lateinit var agentRuns: AgentRunRepository

    @Test
    fun `creates lists renames reads and deletes own chat using only public uuid`() {
        val session = registeredSession("chat-crud")
        val chatUuid = createChat(session, "  Nákupní plán  ")

        given()
            .cookie("janus-session", session)
            .get("/api/v1/chats")
            .then()
            .statusCode(200)
            .body("$", hasSize<Any>(1))
            .body("[0].uuid", equalTo(chatUuid))
            .body("[0].id", nullValue())
            .body("[0].name", equalTo("Nákupní plán"))
            .body("[0].createdAt", notNullValue())
            .body("[0].updatedAt", notNullValue())

        given()
            .cookie("janus-session", session)
            .get("/api/v1/chats/$chatUuid")
            .then()
            .statusCode(200)
            .body("uuid", equalTo(chatUuid))
            .body("id", nullValue())
            .body("messages", hasSize<Any>(0))

        given()
            .cookie("janus-session", session)
            .contentType(ContentType.JSON)
            .body(mapOf("name" to "  Týdenní nákup  "))
            .put("/api/v1/chats/$chatUuid")
            .then()
            .statusCode(200)
            .body("uuid", equalTo(chatUuid))
            .body("name", equalTo("Týdenní nákup"))

        given()
            .cookie("janus-session", session)
            .delete("/api/v1/chats/$chatUuid")
            .then()
            .statusCode(204)

        given()
            .cookie("janus-session", session)
            .get("/api/v1/chats/$chatUuid")
            .then()
            .statusCode(404)
            .body("code", equalTo("chat_not_found"))

        given()
            .cookie("janus-session", session)
            .get("/api/v1/chats")
            .then()
            .statusCode(200)
            .body("$", hasSize<Any>(0))
    }

    @Test
    fun `accepts executable mode cardinalities and returns ordered message and run history`() {
        val session = registeredSession("chat-valid-modes")
        val firstAgent = createAgent(session, "První agent")
        val secondAgent = createAgent(session, "Druhý agent")
        val chatUuid = createChat(session, "Historie")

        addMessage(session, chatUuid, "single", "SINGLE", listOf(firstAgent))
        addMessage(session, chatUuid, "parallel one", "PARALLEL", listOf(secondAgent))
        addMessage(session, chatUuid, "parallel many", "PARALLEL", listOf(secondAgent, firstAgent))
        assertInvalidMessage(session, chatUuid, "SYNTHESIZE", listOf(firstAgent, secondAgent))

        given()
            .cookie("janus-session", session)
            .get("/api/v1/chats/$chatUuid")
            .then()
            .statusCode(200)
            .body("messages", hasSize<Any>(3))
            .body(
                "messages.text",
                contains("single", "parallel one", "parallel many"),
            ).body("messages.executionMode", contains("SINGLE", "PARALLEL", "PARALLEL"))
            .body("messages[0].agentUuids", contains(firstAgent))
            .body("messages[1].agentUuids", contains(secondAgent))
            .body("messages[2].agentUuids", contains(secondAgent, firstAgent))
            .body("messages[0].agentRuns", hasSize<Any>(1))
            .body("messages[1].agentRuns", hasSize<Any>(1))
            .body("messages[2].agentRuns", hasSize<Any>(2))
            .body("messages[2].agentRuns.agentUuid", contains(secondAgent, firstAgent))
            .body("messages[2].agentRuns.selectionOrder", contains(0, 1))
            .body("messages[2].agentRuns.status", everyItem(equalTo("QUEUED")))
            .body("messages[2].agentRuns.model", everyItem(equalTo("gpt-5.6-luna")))
            .body("messages[2].agentRuns.toolPolicy", everyItem(equalTo("MCP_ALLOWLIST")))
            .body("messages[2].agentRuns.connectorCodes", everyItem(equalTo(listOf("KOSIK"))))
            .body("messages[2].agentRuns.outputText", everyItem(equalTo("")))
            .body("messages.uuid", everyItem(notNullValue()))
            .body("messages.id", everyItem(nullValue()))
            .body("messages.createdAt", everyItem(notNullValue()))
    }

    @Test
    fun `rejects invalid mode cardinalities and duplicate recipients without storing a message`() {
        val session = registeredSession("chat-invalid-modes")
        val firstAgent = createAgent(session, "První agent")
        val secondAgent = createAgent(session, "Druhý agent")
        val chatUuid = createChat(session, "Neplatné režimy")

        assertInvalidMessage(session, chatUuid, "SINGLE", emptyList())
        assertInvalidMessage(session, chatUuid, "SINGLE", listOf(firstAgent, secondAgent))
        assertInvalidMessage(session, chatUuid, "PARALLEL", emptyList())
        assertInvalidMessage(session, chatUuid, "SYNTHESIZE", emptyList())
        assertInvalidMessage(session, chatUuid, "SYNTHESIZE", listOf(firstAgent))
        assertInvalidMessage(session, chatUuid, "SINGLE", listOf(firstAgent, firstAgent))
        assertInvalidMessage(session, chatUuid, "UNKNOWN", listOf(firstAgent))

        given()
            .cookie("janus-session", session)
            .get("/api/v1/chats/$chatUuid")
            .then()
            .statusCode(200)
            .body("messages", hasSize<Any>(0))
    }

    @Test
    fun `persists recipients as ordered relational bigint agent foreign keys`() {
        val ownerSession = registeredSession("chat-relational-owner")
        val otherSession = registeredSession("chat-relational-other")
        val firstAgent = createAgent(ownerSession, "První agent")
        val secondAgent = createAgent(ownerSession, "Druhý agent")
        val foreignAgent = createAgent(otherSession, "Cizí agent")
        val chatUuid = createChat(ownerSession, "Relační recipienti")
        val messageUuid =
            addMessage(
                ownerSession,
                chatUuid,
                "Porovnej nabídky",
                "PARALLEL",
                listOf(secondAgent, firstAgent),
            )

        val recipients = persistedRecipients(messageUuid)
        assertEquals(listOf(secondAgent, firstAgent), recipients.map { it.agentUuid.toString() })
        assertEquals(listOf(0, 1), recipients.map { it.selectionOrder })
        assertTrue(recipients.all { it.messageInternalId > 0 })
        assertTrue(recipients.all { it.recipientAgentInternalId > 0 })
        assertTrue(recipients.all { it.recipientAgentInternalId == it.joinedAgentInternalId })
        assertTrue(recipients.all { it.agentIdType == "bigint" })

        val runs = persistedRuns(messageUuid)
        assertEquals(listOf(secondAgent, firstAgent), runs.map { it.agentUuid.toString() })
        assertEquals(listOf("Druhý agent", "První agent"), runs.map { it.agentName })
        assertEquals(listOf(0, 1), runs.map { it.selectionOrder })
        assertTrue(runs.all { it.status == "QUEUED" })
        assertTrue(runs.all { it.model == "gpt-5.6-luna" })
        assertTrue(runs.all { it.toolPolicy == "MCP_ALLOWLIST" })
        assertEquals(listOf("KOSIK", "KOSIK"), runs.flatMap(PersistedRun::connectorCodes))
        assertEquals(2, countOutboxEvents(messageUuid))

        val firstRecipient = recipients.first()
        val constraintViolation =
            assertThrows(SQLException::class.java) {
                replaceRecipientAgent(
                    messageInternalId = firstRecipient.messageInternalId,
                    selectionOrder = firstRecipient.selectionOrder,
                    agentInternalId = persistedAgentInternalId(foreignAgent),
                )
            }
        assertEquals("23503", constraintViolation.sqlState)
        assertEquals(listOf(secondAgent, firstAgent), persistedRecipients(messageUuid).map { it.agentUuid.toString() })
    }

    @Test
    fun `tracks independent out of order completion and partial failure`() {
        val session = registeredSession("chat-run-lifecycle")
        val firstAgent = createAgent(session, "První agent")
        val secondAgent = createAgent(session, "Druhý agent")
        val chatUuid = createChat(session, "Průběh runů")
        val response =
            given()
                .cookie("janus-session", session)
                .contentType(ContentType.JSON)
                .body(messageBody("Porovnej", "PARALLEL", listOf(firstAgent, secondAgent)))
                .post("/api/v1/chats/$chatUuid/messages")
                .then()
                .statusCode(201)
                .extract()
                .response()
        val firstRunId = AgentRunId(UUID.fromString(response.path("agentRuns[0].uuid")))
        val secondRunId = AgentRunId(UUID.fromString(response.path("agentRuns[1].uuid")))
        val startedAt = Instant.parse("2026-08-28T10:00:00Z")

        assertEquals("RUNNING", agentRuns.claimQueued(firstRunId, startedAt)?.status?.name)
        assertEquals("RUNNING", agentRuns.claimQueued(secondRunId, startedAt)?.status?.name)
        assertEquals(null, agentRuns.claimQueued(firstRunId, startedAt))
        assertEquals(
            "COMPLETED",
            agentRuns.complete(secondRunId, "Druhý hotov", startedAt.plusSeconds(1))?.status?.name,
        )
        assertEquals(
            "FAILED",
            agentRuns
                .fail(
                    firstRunId,
                    "Částečný výstup",
                    "codex_disconnected",
                    "Spojení s Codexem bylo přerušeno.",
                    startedAt.plusSeconds(2),
                )?.status
                ?.name,
        )

        given()
            .cookie("janus-session", session)
            .get("/api/v1/chats/$chatUuid")
            .then()
            .statusCode(200)
            .body("messages[0].agentRuns.status", contains("FAILED", "COMPLETED"))
            .body("messages[0].agentRuns.outputText", contains("Částečný výstup", "Druhý hotov"))
            .body("messages[0].agentRuns[0].errorCode", equalTo("AGENT_UNAVAILABLE"))
            .body(
                "messages[0].agentRuns[0].errorMessage",
                equalTo("Agent je dočasně nedostupný. Zkuste to prosím znovu."),
            ).body("messages[0].agentRuns[1].errorCode", nullValue())
    }

    @Test
    fun `retries an owned failed run as a linked queued run with its own outbox event`() {
        val session = registeredSession("chat-run-retry")
        val agent = createAgent(session, "Retry agent")
        val chatUuid = createChat(session, "Retry chat")
        val messageUuid = addMessage(session, chatUuid, "Zkus to", "SINGLE", listOf(agent))
        val sourceRunId = persistedRuns(messageUuid).single().runId
        val startedAt = Instant.parse("2026-08-28T12:00:00Z")
        assertEquals("RUNNING", agentRuns.claimQueued(sourceRunId, startedAt)?.status?.name)
        assertEquals(
            "FAILED",
            agentRuns
                .fail(
                    sourceRunId,
                    "Částečně",
                    "CODEX_UPSTREAM",
                    "Codex provider detail",
                    startedAt.plusSeconds(1),
                )?.status
                ?.name,
        )

        val response =
            given()
                .cookie("janus-session", session)
                .post("/api/v1/chats/$chatUuid/agent-runs/${sourceRunId.value}/retries")
                .then()
                .statusCode(201)
                .body("uuid", notNullValue())
                .body("messageUuid", equalTo(messageUuid))
                .body("agentUuid", equalTo(agent))
                .body("status", equalTo("QUEUED"))
                .body("model", equalTo("gpt-5.6-luna"))
                .body("toolPolicy", equalTo("MCP_ALLOWLIST"))
                .body("connectorCodes", equalTo(listOf("KOSIK")))
                .body("outputText", equalTo(""))
                .body("errorCode", nullValue())
                .body("errorMessage", nullValue())
                .body("startedAt", nullValue())
                .body("completedAt", nullValue())
                .body("retryOfUuid", equalTo(sourceRunId.value.toString()))
                .body("retryKind", equalTo("MANUAL"))
                .body("automaticRetryAttempt", equalTo(0))
                .extract()
                .response()
        val retryRunId = AgentRunId(UUID.fromString(response.path("uuid")))

        assertEquals("FAILED", agentRuns.findById(sourceRunId)?.status?.name)
        assertEquals(sourceRunId, agentRuns.findById(retryRunId)?.retryOfId)
        assertEquals(2, countOutboxEvents(messageUuid))
        given()
            .cookie("janus-session", session)
            .get("/api/v1/chats/$chatUuid")
            .then()
            .statusCode(200)
            .body("messages[0].agentRuns", hasSize<Any>(2))
            .body("messages[0].agentRuns[0].errorCode", equalTo("AGENT_EXECUTION_FAILED"))
            .body("messages[0].agentRuns[0].errorMessage", equalTo("Agent odpověď nedokončil. Zkuste to prosím znovu."))
            .body("messages[0].agentRuns[1].retryOfUuid", equalTo(sourceRunId.value.toString()))
            .body("messages[0].agentRuns[1].retryKind", equalTo("MANUAL"))
            .body("messages[0].agentRuns[1].automaticRetryAttempt", equalTo(0))
    }

    @Test
    fun `hides foreign or mismatched runs and rejects retry before failure`() {
        val ownerSession = registeredSession("chat-retry-owner")
        val otherSession = registeredSession("chat-retry-other")
        val agent = createAgent(ownerSession, "Owned retry agent")
        val chatUuid = createChat(ownerSession, "Owned retry chat")
        val otherChatUuid = createChat(ownerSession, "Other retry chat")
        val messageUuid = addMessage(ownerSession, chatUuid, "Čeká", "SINGLE", listOf(agent))
        val sourceRunId = persistedRuns(messageUuid).single().runId

        given()
            .cookie("janus-session", ownerSession)
            .post("/api/v1/chats/$chatUuid/agent-runs/${sourceRunId.value}/retries")
            .then()
            .statusCode(409)
            .body("code", equalTo("agent_run_retry_conflict"))

        listOf(
            otherSession to chatUuid,
            ownerSession to otherChatUuid,
        ).forEach { (session, pathChatUuid) ->
            given()
                .cookie("janus-session", session)
                .post("/api/v1/chats/$pathChatUuid/agent-runs/${sourceRunId.value}/retries")
                .then()
                .statusCode(404)
                .body("code", equalTo("agent_run_not_found"))
        }
        assertEquals(1, countOutboxEvents(messageUuid))
    }

    @Test
    fun `newer message cancels an unfinished run and keeps its Codex thread resumable`() {
        val session = registeredSession("chat-latest-wins")
        val agent = createAgent(session, "Kontextový agent")
        val chatUuid = createChat(session, "Latest wins")
        val firstRunId =
            persistedRuns(addMessage(session, chatUuid, "První zpráva", "SINGLE", listOf(agent)))
                .single()
                .runId
        val startedAt = Instant.parse("2026-08-28T10:00:00Z")
        assertEquals("RUNNING", agentRuns.claimQueued(firstRunId, startedAt)?.status?.name)

        val secondRunId =
            persistedRuns(addMessage(session, chatUuid, "Novější zpráva", "SINGLE", listOf(agent)))
                .single()
                .runId

        assertEquals("CANCELLED", agentRuns.findById(firstRunId)?.status?.name)
        assertEquals("QUEUED", agentRuns.findById(secondRunId)?.status?.name)
        assertEquals(
            "thread-interrupted",
            agentRuns.recordProviderExecution(firstRunId, "thread-interrupted", "turn-interrupted")?.providerThreadId,
        )
        val secondRun = requireNotNull(agentRuns.findById(secondRunId))
        assertEquals(
            "thread-interrupted",
            agentRuns.findResumableThreadId(secondRun.chatId, secondRun.agentId, secondRun.ownerId),
        )
    }

    @Test
    @Suppress("LongMethod")
    fun `resumes only compatible terminal thread from the same chat and agent`() {
        val session = registeredSession("chat-resumable-thread")
        val primaryAgent = createAgent(session, "Kontextový agent")
        val otherAgent = createAgent(session, "Jiný agent")
        val primaryChat = createChat(session, "Kontextový chat")
        val otherChat = createChat(session, "Jiný chat")
        val startedAt = Instant.parse("2026-08-28T11:00:00Z")

        val legacyRunId =
            persistedRuns(addMessage(session, primaryChat, "Starý prompt", "SINGLE", listOf(primaryAgent)))
                .single()
                .runId
        assertEquals(false, isProviderThreadResumable(legacyRunId))
        recordCompletedProviderThread(legacyRunId, "thread-legacy", startedAt)
        setProviderThreadResumable(legacyRunId, false)

        val failedRunId =
            persistedRuns(addMessage(session, primaryChat, "Nový prompt", "SINGLE", listOf(primaryAgent)))
                .single()
                .runId
        assertEquals("RUNNING", agentRuns.claimQueued(failedRunId, startedAt.plusSeconds(2))?.status?.name)
        assertEquals(
            "thread-current",
            agentRuns.recordProviderExecution(failedRunId, "thread-current", "turn-current")?.providerThreadId,
        )
        assertEquals(
            "FAILED",
            agentRuns
                .fail(
                    failedRunId,
                    "",
                    "TEST_FAILURE",
                    "Testovací provider failure",
                    startedAt.plusSeconds(3),
                )?.status
                ?.name,
        )
        assertTrue(isProviderThreadResumable(failedRunId))

        val runningRunId =
            persistedRuns(addMessage(session, primaryChat, "Běžící prompt", "SINGLE", listOf(primaryAgent)))
                .single()
                .runId
        assertEquals("RUNNING", agentRuns.claimQueued(runningRunId, startedAt.plusSeconds(4))?.status?.name)
        agentRuns.recordProviderExecution(runningRunId, "thread-running", "turn-running")

        val otherAgentRunId =
            persistedRuns(addMessage(session, primaryChat, "Jiný agent", "SINGLE", listOf(otherAgent)))
                .single()
                .runId
        recordCompletedProviderThread(otherAgentRunId, "thread-other-agent", startedAt.plusSeconds(5))

        val otherChatRunId =
            persistedRuns(addMessage(session, otherChat, "Jiný chat", "SINGLE", listOf(primaryAgent)))
                .single()
                .runId
        recordCompletedProviderThread(otherChatRunId, "thread-other-chat", startedAt.plusSeconds(7))

        val failedRun = requireNotNull(agentRuns.findById(failedRunId))
        assertEquals(
            "thread-current",
            agentRuns.findResumableThreadId(
                failedRun.chatId,
                failedRun.agentId,
                failedRun.ownerId,
            ),
        )

        setProviderThreadResumable(failedRunId, false)
        assertEquals(
            null,
            agentRuns.findResumableThreadId(
                failedRun.chatId,
                failedRun.agentId,
                failedRun.ownerId,
            ),
        )
    }

    @Test
    fun `does not reveal another users chat or accept another users agent`() {
        val ownerSession = registeredSession("chat-authz-owner")
        val otherSession = registeredSession("chat-authz-other")
        val ownerAgent = createAgent(ownerSession, "Vlastní agent")
        val otherAgent = createAgent(otherSession, "Cizí agent")
        val chatUuid = createChat(ownerSession, "Soukromý chat")

        given()
            .cookie("janus-session", otherSession)
            .get("/api/v1/chats")
            .then()
            .statusCode(200)
            .body("$", hasSize<Any>(0))

        given()
            .cookie("janus-session", otherSession)
            .get("/api/v1/chats/$chatUuid")
            .then()
            .statusCode(404)
            .body("code", equalTo("chat_not_found"))

        given()
            .cookie("janus-session", otherSession)
            .contentType(ContentType.JSON)
            .body(mapOf("name" to "Cizí název"))
            .put("/api/v1/chats/$chatUuid")
            .then()
            .statusCode(404)
            .body("code", equalTo("chat_not_found"))

        given()
            .cookie("janus-session", otherSession)
            .contentType(ContentType.JSON)
            .body(messageBody("Cizí zpráva", "SINGLE", listOf(otherAgent)))
            .post("/api/v1/chats/$chatUuid/messages")
            .then()
            .statusCode(404)
            .body("code", equalTo("chat_not_found"))

        given()
            .cookie("janus-session", otherSession)
            .delete("/api/v1/chats/$chatUuid")
            .then()
            .statusCode(404)
            .body("code", equalTo("chat_not_found"))

        given()
            .cookie("janus-session", ownerSession)
            .contentType(ContentType.JSON)
            .body(messageBody("Použij cizího agenta", "SINGLE", listOf(otherAgent)))
            .post("/api/v1/chats/$chatUuid/messages")
            .then()
            .statusCode(400)
            .body("code", equalTo("invalid_chat_message"))

        given()
            .cookie("janus-session", ownerSession)
            .get("/api/v1/chats/$chatUuid")
            .then()
            .statusCode(200)
            .body("name", equalTo("Soukromý chat"))
            .body("messages", hasSize<Any>(0))

        addMessage(ownerSession, chatUuid, "Vlastní zpráva", "SINGLE", listOf(ownerAgent))
    }

    @Test
    fun `requires authentication for every chat endpoint`() {
        val chatUuid = UUID.randomUUID()
        val agentUuid = UUID.randomUUID().toString()

        given().get("/api/v1/chats").then().statusCode(401)
        given()
            .contentType(ContentType.JSON)
            .body(mapOf("name" to "Chat"))
            .post("/api/v1/chats")
            .then()
            .statusCode(401)
        given().get("/api/v1/chats/$chatUuid").then().statusCode(401)
        given()
            .contentType(ContentType.JSON)
            .body(mapOf("name" to "Přejmenovaný chat"))
            .put("/api/v1/chats/$chatUuid")
            .then()
            .statusCode(401)
        given().delete("/api/v1/chats/$chatUuid").then().statusCode(401)
        given()
            .contentType(ContentType.JSON)
            .body(messageBody("Zpráva", "SINGLE", listOf(agentUuid)))
            .post("/api/v1/chats/$chatUuid/messages")
            .then()
            .statusCode(401)
    }

    @Test
    fun `deleting chat cascades to messages and relational recipients`() {
        val session = registeredSession("chat-delete-cascade")
        val firstAgent = createAgent(session, "První agent")
        val secondAgent = createAgent(session, "Druhý agent")
        val chatUuid = createChat(session, "Chat ke smazání")
        val messageUuid =
            addMessage(
                session,
                chatUuid,
                "Zpráva ke smazání",
                "PARALLEL",
                listOf(firstAgent, secondAgent),
            )
        val persistedIds = persistedChatAndMessageIds(chatUuid, messageUuid)
        assertEquals(2, countRecipients(persistedIds.messageInternalId))

        given()
            .cookie("janus-session", session)
            .delete("/api/v1/chats/$chatUuid")
            .then()
            .statusCode(204)

        assertEquals(0, countRows("chat", persistedIds.chatInternalId))
        assertEquals(0, countRows("chat_message", persistedIds.messageInternalId))
        assertEquals(0, countRecipients(persistedIds.messageInternalId))
    }

    private fun assertInvalidMessage(
        session: String,
        chatUuid: String,
        executionMode: String,
        agentUuids: List<String>,
    ) {
        given()
            .cookie("janus-session", session)
            .contentType(ContentType.JSON)
            .body(messageBody("Neplatná zpráva", executionMode, agentUuids))
            .post("/api/v1/chats/$chatUuid/messages")
            .then()
            .statusCode(400)
            .body("code", equalTo("invalid_chat_message"))
    }

    private fun registeredSession(prefix: String): String {
        val email = "$prefix-${UUID.randomUUID()}@example.com"
        val password = "correct horse battery staple"
        given()
            .contentType(ContentType.JSON)
            .body(mapOf("email" to email, "password" to password))
            .post("/api/v1/auth/registrations")
            .then()
            .statusCode(201)

        return given()
            .contentType(ContentType.URLENC)
            .formParam("email", email)
            .formParam("password", password)
            .post("/api/v1/auth/sessions")
            .then()
            .statusCode(200)
            .extract()
            .cookie("janus-session")
    }

    private fun createAgent(
        session: String,
        name: String,
    ): String =
        given()
            .cookie("janus-session", session)
            .contentType(ContentType.JSON)
            .body(
                mapOf(
                    "name" to name,
                    "instructions" to "Testovací instrukce.",
                    "connectorCodes" to listOf("KOSIK"),
                ),
            ).post("/api/v1/agents")
            .then()
            .statusCode(201)
            .extract()
            .path("uuid")

    private fun createChat(
        session: String,
        name: String,
    ): String =
        given()
            .cookie("janus-session", session)
            .contentType(ContentType.JSON)
            .body(mapOf("name" to name))
            .post("/api/v1/chats")
            .then()
            .statusCode(201)
            .body("uuid", notNullValue())
            .body("id", nullValue())
            .extract()
            .path("uuid")

    private fun addMessage(
        session: String,
        chatUuid: String,
        text: String,
        executionMode: String,
        agentUuids: List<String>,
    ): String =
        given()
            .cookie("janus-session", session)
            .contentType(ContentType.JSON)
            .body(messageBody(text, executionMode, agentUuids))
            .post("/api/v1/chats/$chatUuid/messages")
            .then()
            .statusCode(201)
            .body("uuid", notNullValue())
            .body("id", nullValue())
            .body("text", equalTo(text))
            .body("executionMode", equalTo(executionMode))
            .body("agentUuids", contains(*agentUuids.toTypedArray()))
            .body("agentRuns", hasSize<Any>(agentUuids.size))
            .body("agentRuns.uuid", everyItem(notNullValue()))
            .body("agentRuns.messageUuid", everyItem(notNullValue()))
            .body("agentRuns.agentUuid", contains(*agentUuids.toTypedArray()))
            .body("agentRuns.status", everyItem(equalTo("QUEUED")))
            .body("agentRuns.model", everyItem(equalTo("gpt-5.6-luna")))
            .body("agentRuns.toolPolicy", everyItem(equalTo("MCP_ALLOWLIST")))
            .body("agentRuns.connectorCodes", everyItem(equalTo(listOf("KOSIK"))))
            .body("agentRuns.outputText", everyItem(equalTo("")))
            .body("agentRuns.errorCode", everyItem(nullValue()))
            .body("agentRuns.errorMessage", everyItem(nullValue()))
            .body("createdAt", notNullValue())
            .extract()
            .path("uuid")

    private fun messageBody(
        text: String,
        executionMode: String,
        agentUuids: List<String>,
    ): Map<String, Any> =
        mapOf(
            "text" to text,
            "executionMode" to executionMode,
            "agentUuids" to agentUuids,
        )

    private fun persistedRecipients(messageUuid: String): List<PersistedRecipient> =
        dataSource.connection.use { connection ->
            connection
                .prepareStatement(
                    """
                    SELECT
                        cma.message_id,
                        cma.agent_id,
                        a.id AS joined_agent_id,
                        a.uuid AS agent_uuid,
                        cma.selection_order,
                        pg_typeof(cma.agent_id)::text AS agent_id_type
                    FROM chat_message_agent cma
                    JOIN chat_message cm ON cm.id = cma.message_id
                    JOIN agent a ON a.id = cma.agent_id
                    WHERE cm.uuid = ?
                    ORDER BY cma.selection_order
                    """.trimIndent(),
                ).use { statement ->
                    statement.setObject(1, UUID.fromString(messageUuid))
                    statement.executeQuery().use { result ->
                        buildList {
                            while (result.next()) {
                                add(
                                    PersistedRecipient(
                                        messageInternalId = result.getLong("message_id"),
                                        recipientAgentInternalId = result.getLong("agent_id"),
                                        joinedAgentInternalId = result.getLong("joined_agent_id"),
                                        agentUuid = result.getObject("agent_uuid", UUID::class.java),
                                        selectionOrder = result.getInt("selection_order"),
                                        agentIdType = result.getString("agent_id_type"),
                                    ),
                                )
                            }
                        }
                    }
                }
        }

    private fun persistedRuns(messageUuid: String): List<PersistedRun> =
        dataSource.connection.use { connection ->
            connection
                .prepareStatement(
                    """
                    SELECT
                        ar.uuid AS run_uuid,
                        ar.agent_uuid,
                        ar.agent_name,
                        ar.selection_order,
                        ar.status,
                        ar.model,
                        ar.tool_policy,
                        STRING_AGG(snapshot.connector_code, ',' ORDER BY snapshot.connector_code) AS connector_codes
                    FROM agent_run ar
                    JOIN chat_message cm ON cm.id = ar.message_id AND cm.owner_user_id = ar.owner_user_id
                    JOIN agent_run_connector_snapshot snapshot ON snapshot.agent_run_id = ar.id
                    WHERE cm.uuid = ?
                    GROUP BY ar.id
                    ORDER BY ar.selection_order
                    """.trimIndent(),
                ).use { statement ->
                    statement.setObject(1, UUID.fromString(messageUuid))
                    statement.executeQuery().use { result ->
                        buildList {
                            while (result.next()) {
                                add(
                                    PersistedRun(
                                        runId = AgentRunId(result.getObject("run_uuid", UUID::class.java)),
                                        agentUuid = result.getObject("agent_uuid", UUID::class.java),
                                        agentName = result.getString("agent_name"),
                                        selectionOrder = result.getInt("selection_order"),
                                        status = result.getString("status"),
                                        model = result.getString("model"),
                                        toolPolicy = result.getString("tool_policy"),
                                        connectorCodes = result.getString("connector_codes").split(','),
                                    ),
                                )
                            }
                        }
                    }
                }
        }

    private fun recordCompletedProviderThread(
        runId: AgentRunId,
        providerThreadId: String,
        startedAt: Instant,
    ) {
        assertEquals("RUNNING", agentRuns.claimQueued(runId, startedAt)?.status?.name)
        assertEquals(
            providerThreadId,
            agentRuns.recordProviderExecution(runId, providerThreadId, "turn-$providerThreadId")?.providerThreadId,
        )
        assertEquals("COMPLETED", agentRuns.complete(runId, "Hotovo", startedAt.plusSeconds(1))?.status?.name)
    }

    private fun isProviderThreadResumable(runId: AgentRunId): Boolean =
        dataSource.connection.use { connection ->
            connection
                .prepareStatement("SELECT provider_thread_resumable FROM agent_run WHERE uuid = ?")
                .use { statement ->
                    statement.setObject(1, runId.value)
                    statement.executeQuery().use { result ->
                        check(result.next()) { "Persisted agent run was not found" }
                        result.getBoolean("provider_thread_resumable")
                    }
                }
        }

    private fun setProviderThreadResumable(
        runId: AgentRunId,
        resumable: Boolean,
    ) {
        dataSource.connection.use { connection ->
            connection
                .prepareStatement("UPDATE agent_run SET provider_thread_resumable = ? WHERE uuid = ?")
                .use { statement ->
                    statement.setBoolean(1, resumable)
                    statement.setObject(2, runId.value)
                    assertEquals(1, statement.executeUpdate())
                }
        }
    }

    private fun countOutboxEvents(messageUuid: String): Int =
        dataSource.connection.use { connection ->
            connection
                .prepareStatement(
                    """
                    SELECT count(*)
                    FROM agent_run_outbox aro
                    JOIN agent_run ar ON ar.id = aro.agent_run_id AND ar.owner_user_id = aro.owner_user_id
                    JOIN chat_message cm ON cm.id = ar.message_id AND cm.owner_user_id = ar.owner_user_id
                    WHERE cm.uuid = ? AND aro.event_type = 'AGENT_RUN_REQUESTED'
                    """.trimIndent(),
                ).use { statement ->
                    statement.setObject(1, UUID.fromString(messageUuid))
                    statement.executeQuery().use { result ->
                        result.next()
                        result.getInt(1)
                    }
                }
        }

    private fun persistedAgentInternalId(agentUuid: String): Long =
        dataSource.connection.use { connection ->
            connection.prepareStatement("SELECT id FROM agent WHERE uuid = ?").use { statement ->
                statement.setObject(1, UUID.fromString(agentUuid))
                statement.executeQuery().use { result ->
                    check(result.next()) { "Persisted agent was not found" }
                    result.getLong("id")
                }
            }
        }

    private fun replaceRecipientAgent(
        messageInternalId: Long,
        selectionOrder: Int,
        agentInternalId: Long,
    ) {
        dataSource.connection.use { connection ->
            connection
                .prepareStatement(
                    """
                    UPDATE chat_message_agent
                    SET agent_id = ?
                    WHERE message_id = ? AND selection_order = ?
                    """.trimIndent(),
                ).use { statement ->
                    statement.setLong(1, agentInternalId)
                    statement.setLong(2, messageInternalId)
                    statement.setInt(3, selectionOrder)
                    statement.executeUpdate()
                }
        }
    }

    private fun persistedChatAndMessageIds(
        chatUuid: String,
        messageUuid: String,
    ): PersistedIds =
        dataSource.connection.use { connection ->
            connection
                .prepareStatement(
                    """
                    SELECT c.id AS chat_id, cm.id AS message_id
                    FROM chat c
                    JOIN chat_message cm ON cm.chat_id = c.id
                    WHERE c.uuid = ? AND cm.uuid = ?
                    """.trimIndent(),
                ).use { statement ->
                    statement.setObject(1, UUID.fromString(chatUuid))
                    statement.setObject(2, UUID.fromString(messageUuid))
                    statement.executeQuery().use { result ->
                        check(result.next()) { "Persisted chat message was not found" }
                        PersistedIds(
                            chatInternalId = result.getLong("chat_id"),
                            messageInternalId = result.getLong("message_id"),
                        )
                    }
                }
        }

    private fun countRows(
        table: String,
        internalId: Long,
    ): Int {
        check(table == "chat" || table == "chat_message")
        return dataSource.connection.use { connection ->
            connection.prepareStatement("SELECT count(*) FROM $table WHERE id = ?").use { statement ->
                statement.setLong(1, internalId)
                statement.executeQuery().use { result ->
                    result.next()
                    result.getInt(1)
                }
            }
        }
    }

    private fun countRecipients(messageInternalId: Long): Int =
        dataSource.connection.use { connection ->
            connection
                .prepareStatement(
                    "SELECT count(*) FROM chat_message_agent WHERE message_id = ?",
                ).use { statement ->
                    statement.setLong(1, messageInternalId)
                    statement.executeQuery().use { result ->
                        result.next()
                        result.getInt(1)
                    }
                }
        }

    private data class PersistedRecipient(
        val messageInternalId: Long,
        val recipientAgentInternalId: Long,
        val joinedAgentInternalId: Long,
        val agentUuid: UUID,
        val selectionOrder: Int,
        val agentIdType: String,
    )

    private data class PersistedRun(
        val runId: AgentRunId,
        val agentUuid: UUID,
        val agentName: String,
        val selectionOrder: Int,
        val status: String,
        val model: String,
        val toolPolicy: String,
        val connectorCodes: List<String>,
    )

    private data class PersistedIds(
        val chatInternalId: Long,
        val messageInternalId: Long,
    )
}

class ChatTestProfile : QuarkusTestProfile {
    override fun getConfigOverrides(): Map<String, String> =
        mapOf(
            "quarkus.mongodb.devservices.enabled" to "false",
            "quarkus.mongodb.connection-string" to "mongodb://localhost:27017",
            "quarkus.mongodb.health.enabled" to "false",
            "quarkus.otel.exporter.otlp.enabled" to "false",
        )
}
