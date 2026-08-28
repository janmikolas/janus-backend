package com.takeres.janus.identity.integration

import io.quarkus.test.junit.QuarkusTest
import io.quarkus.test.junit.QuarkusTestProfile
import io.quarkus.test.junit.TestProfile
import io.restassured.RestAssured.given
import io.restassured.http.ContentType
import org.hamcrest.Matchers.contains
import org.hamcrest.Matchers.containsInAnyOrder
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.equalTo
import org.hamcrest.Matchers.hasSize
import org.hamcrest.Matchers.notNullValue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

@Tag("integration")
@QuarkusTest
@TestProfile(IdentityTestProfile::class)
class IdentityHttpTest {
    @Test
    fun `application starts and exposes liveness`() {
        given()
            .get("/q/health/live")
            .then()
            .statusCode(200)
            .body("status", equalTo("UP"))
    }

    @Test
    fun `registers logs in and returns current user`() {
        val email = "registered-user@example.com"
        val password = "correct horse battery staple"

        given()
            .contentType(ContentType.JSON)
            .body(mapOf("email" to email, "password" to password))
            .post("/api/v1/auth/registrations")
            .then()
            .statusCode(201)
            .body("id", notNullValue())
            .body("email", equalTo(email))

        val sessionCookie =
            given()
                .contentType(ContentType.URLENC)
                .formParam("email", email)
                .formParam("password", password)
                .post("/api/v1/auth/sessions")
                .then()
                .statusCode(200)
                .extract()
                .cookie("janus-session")

        given()
            .cookie("janus-session", sessionCookie)
            .get("/api/v1/auth/me")
            .then()
            .statusCode(200)
            .body("email", equalTo(email))

        given()
            .cookie("janus-session", sessionCookie)
            .get("/api/v1/agents")
            .then()
            .statusCode(200)
            .body("$", hasSize<Any>(2))
            .body("name", containsInAnyOrder("Košík", "Rohlík"))
            .body("find { it.name == 'Košík' }.connectorCodes", contains("KOSIK"))
            .body("find { it.name == 'Rohlík' }.connectorCodes", contains("ROHLIK"))
    }

    @Test
    fun `logs out by expiring the current session cookie`() {
        val email = "logout-user@example.com"
        val password = "correct horse battery staple"

        given()
            .contentType(ContentType.JSON)
            .body(mapOf("email" to email, "password" to password))
            .post("/api/v1/auth/registrations")
            .then()
            .statusCode(201)

        val sessionCookie =
            given()
                .contentType(ContentType.URLENC)
                .formParam("email", email)
                .formParam("password", password)
                .post("/api/v1/auth/sessions")
                .then()
                .statusCode(200)
                .extract()
                .cookie("janus-session")

        given()
            .cookie("janus-session", sessionCookie)
            .delete("/api/v1/auth/sessions/current")
            .then()
            .statusCode(204)
            .header("Set-Cookie", containsString("janus-session="))
            .header("Set-Cookie", containsString("Max-Age=0"))
    }

    @Test
    fun `rejects duplicate email without changing case`() {
        val password = "correct horse battery staple"
        given()
            .contentType(ContentType.JSON)
            .body(mapOf("email" to "duplicate@example.com", "password" to password))
            .post("/api/v1/auth/registrations")
            .then()
            .statusCode(201)

        given()
            .contentType(ContentType.JSON)
            .body(mapOf("email" to "DUPLICATE@example.com", "password" to password))
            .post("/api/v1/auth/registrations")
            .then()
            .statusCode(409)
            .body("code", equalTo("email_already_registered"))
    }

    @Test
    fun `requires authentication for current user`() {
        given()
            .get("/api/v1/auth/me")
            .then()
            .statusCode(401)
    }
}

class IdentityTestProfile : QuarkusTestProfile {
    override fun getConfigOverrides(): Map<String, String> =
        mapOf(
            "quarkus.mongodb.devservices.enabled" to "false",
            "quarkus.mongodb.connection-string" to "mongodb://localhost:27017",
            "quarkus.mongodb.health.enabled" to "false",
            "quarkus.otel.exporter.otlp.enabled" to "false",
        )
}
