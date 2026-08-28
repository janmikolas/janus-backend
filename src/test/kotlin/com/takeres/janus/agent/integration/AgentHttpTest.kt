package com.takeres.janus.agent.integration

import io.agroal.api.AgroalDataSource
import io.quarkus.test.junit.QuarkusTest
import io.quarkus.test.junit.QuarkusTestProfile
import io.quarkus.test.junit.TestProfile
import io.restassured.RestAssured.given
import io.restassured.http.ContentType
import jakarta.inject.Inject
import org.hamcrest.Matchers.contains
import org.hamcrest.Matchers.containsInAnyOrder
import org.hamcrest.Matchers.equalTo
import org.hamcrest.Matchers.hasSize
import org.hamcrest.Matchers.notNullValue
import org.hamcrest.Matchers.nullValue
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.util.UUID

@Tag("integration")
@QuarkusTest
@TestProfile(AgentTestProfile::class)
class AgentHttpTest {
    @Inject
    lateinit var dataSource: AgroalDataSource

    @Test
    fun `creates and persists agent with both connectors using only public uuid`() {
        val session = registeredSession("agent-owner")

        val uuid =
            given()
                .cookie("janus-session", session)
                .contentType(ContentType.JSON)
                .body(
                    mapOf(
                        "name" to "Nákupní poradce",
                        "instructions" to "Porovnej ceny a dostupnost.",
                        "connectorCodes" to listOf("KOSIK", "ROHLIK"),
                    ),
                ).post("/api/v1/agents")
                .then()
                .statusCode(201)
                .body("uuid", notNullValue())
                .body("id", nullValue())
                .body("name", equalTo("Nákupní poradce"))
                .body("connectorCodes", contains("KOSIK", "ROHLIK"))
                .extract()
                .path<String>("uuid")

        given()
            .cookie("janus-session", session)
            .get("/api/v1/agents")
            .then()
            .statusCode(200)
            .body("$", hasSize<Any>(3))
            .body("name", containsInAnyOrder("Košík", "Rohlík", "Nákupní poradce"))
            .body("find { it.uuid == '$uuid' }.connectorCodes", contains("KOSIK", "ROHLIK"))

        val persisted = persistedAgent(uuid)
        assertTrue(persisted.internalId > 0)
        assertEquals(UUID.fromString(uuid), persisted.uuid)
        assertEquals(listOf("KOSIK", "ROHLIK"), persisted.connectorCodes)
    }

    @Test
    fun `creates and persists agent without custom instructions`() {
        val session = registeredSession("agent-without-instructions")

        val uuid =
            given()
                .cookie("janus-session", session)
                .contentType(ContentType.JSON)
                .body(
                    mapOf(
                        "name" to "Košík",
                        "connectorCodes" to listOf("KOSIK"),
                    ),
                ).post("/api/v1/agents")
                .then()
                .statusCode(201)
                .body("instructions", equalTo(""))
                .extract()
                .path<String>("uuid")

        assertEquals("", persistedAgent(uuid).instructions)
    }

    @Test
    fun `updates agent and complete connector set atomically`() {
        val session = registeredSession("agent-update")
        val uuid = createAgent(session, listOf("KOSIK"))

        given()
            .cookie("janus-session", session)
            .contentType(ContentType.JSON)
            .body(
                mapOf(
                    "name" to "Neplatná změna",
                    "instructions" to "Nemá se uložit.",
                    "connectorCodes" to listOf("UNKNOWN"),
                ),
            ).put("/api/v1/agents/$uuid")
            .then()
            .statusCode(400)
            .body("code", equalTo("invalid_agent"))

        given()
            .cookie("janus-session", session)
            .get("/api/v1/agents")
            .then()
            .statusCode(200)
            .body("find { it.uuid == '$uuid' }.name", equalTo("Agent"))
            .body("find { it.uuid == '$uuid' }.connectorCodes", contains("KOSIK"))

        given()
            .cookie("janus-session", session)
            .contentType(ContentType.JSON)
            .body(
                mapOf(
                    "name" to "Oba obchody",
                    "instructions" to "Vrať společné porovnání.",
                    "connectorCodes" to listOf("KOSIK", "ROHLIK"),
                ),
            ).put("/api/v1/agents/$uuid")
            .then()
            .statusCode(200)
            .body("uuid", equalTo(uuid))
            .body("name", equalTo("Oba obchody"))
            .body("connectorCodes", contains("KOSIK", "ROHLIK"))

        assertEquals(listOf("KOSIK", "ROHLIK"), persistedAgent(uuid).connectorCodes)

        given()
            .cookie("janus-session", session)
            .contentType(ContentType.JSON)
            .body(
                mapOf(
                    "name" to "Jen Rohlík",
                    "instructions" to "Použij pouze Rohlík.",
                    "connectorCodes" to listOf("ROHLIK"),
                ),
            ).put("/api/v1/agents/$uuid")
            .then()
            .statusCode(200)
            .body("connectorCodes", contains("ROHLIK"))

        assertEquals(listOf("ROHLIK"), persistedAgent(uuid).connectorCodes)
    }

    @Test
    fun `scopes list and update to authenticated owner`() {
        val ownerSession = registeredSession("agent-owner-authz")
        val otherSession = registeredSession("agent-other-authz")
        val uuid = createAgent(ownerSession, listOf("KOSIK"))

        given()
            .cookie("janus-session", otherSession)
            .get("/api/v1/agents")
            .then()
            .statusCode(200)
            .body("$", hasSize<Any>(2))
            .body("name", containsInAnyOrder("Košík", "Rohlík"))

        given()
            .cookie("janus-session", otherSession)
            .contentType(ContentType.JSON)
            .body(
                mapOf(
                    "name" to "Cizí agent",
                    "instructions" to "",
                    "connectorCodes" to listOf("ROHLIK"),
                ),
            ).put("/api/v1/agents/$uuid")
            .then()
            .statusCode(404)
            .body("code", equalTo("agent_not_found"))

        given()
            .cookie("janus-session", ownerSession)
            .get("/api/v1/agents")
            .then()
            .statusCode(200)
            .body("find { it.uuid == '$uuid' }.name", equalTo("Agent"))
            .body("find { it.uuid == '$uuid' }.connectorCodes", contains("KOSIK"))
    }

    @Test
    fun `requires authentication for every agent endpoint`() {
        val uuid = UUID.randomUUID()
        val body =
            mapOf(
                "name" to "Agent",
                "instructions" to "",
                "connectorCodes" to listOf("KOSIK"),
            )

        given().get("/api/v1/agents").then().statusCode(401)
        given()
            .contentType(ContentType.JSON)
            .body(body)
            .post("/api/v1/agents")
            .then()
            .statusCode(401)
        given()
            .contentType(ContentType.JSON)
            .body(body)
            .put("/api/v1/agents/$uuid")
            .then()
            .statusCode(401)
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
        connectorCodes: List<String>,
    ): String =
        given()
            .cookie("janus-session", session)
            .contentType(ContentType.JSON)
            .body(
                mapOf(
                    "name" to "Agent",
                    "instructions" to "Původní instrukce.",
                    "connectorCodes" to connectorCodes,
                ),
            ).post("/api/v1/agents")
            .then()
            .statusCode(201)
            .extract()
            .path("uuid")

    private fun persistedAgent(uuid: String): PersistedAgent =
        dataSource.connection.use { connection ->
            connection
                .prepareStatement(
                    """
                    SELECT a.id, a.uuid, a.instructions, ac.connector_code
                    FROM agent a
                    JOIN agent_connector ac ON ac.agent_id = a.id
                    WHERE a.uuid = ?
                    ORDER BY ac.connector_code
                    """.trimIndent(),
                ).use { statement ->
                    statement.setObject(1, UUID.fromString(uuid))
                    statement.executeQuery().use { result ->
                        var internalId = 0L
                        var publicUuid: UUID? = null
                        var instructions = ""
                        val connectorCodes = mutableListOf<String>()
                        while (result.next()) {
                            internalId = result.getLong("id")
                            publicUuid = result.getObject("uuid", UUID::class.java)
                            instructions = result.getString("instructions")
                            connectorCodes += result.getString("connector_code")
                        }
                        PersistedAgent(internalId, requireNotNull(publicUuid), instructions, connectorCodes)
                    }
                }
        }

    private data class PersistedAgent(
        val internalId: Long,
        val uuid: UUID,
        val instructions: String,
        val connectorCodes: List<String>,
    )
}

class AgentTestProfile : QuarkusTestProfile {
    override fun getConfigOverrides(): Map<String, String> =
        mapOf(
            "quarkus.mongodb.devservices.enabled" to "false",
            "quarkus.mongodb.connection-string" to "mongodb://localhost:27017",
            "quarkus.mongodb.health.enabled" to "false",
            "quarkus.otel.exporter.otlp.enabled" to "false",
        )
}
