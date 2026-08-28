package com.takeres.janus.ratelimit.integration

import com.takeres.janus.ratelimit.application.ApiRateLimiter
import com.takeres.janus.ratelimit.application.RateLimitPolicy
import com.takeres.janus.ratelimit.application.RateLimitSubject
import io.quarkus.redis.datasource.RedisDataSource
import io.quarkus.test.common.QuarkusTestResource
import io.quarkus.test.junit.QuarkusTest
import io.restassured.RestAssured.given
import io.restassured.http.ContentType
import io.restassured.response.Response
import jakarta.inject.Inject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.util.UUID

@Tag("integration")
@QuarkusTest
@QuarkusTestResource(value = RateLimitInfrastructureTestResource::class, restrictToAnnotatedClass = true)
class RateLimitHttpTest {
    @Inject
    lateinit var rateLimiter: ApiRateLimiter

    @Inject
    lateinit var redis: RedisDataSource

    @BeforeEach
    fun clearRedis() {
        redis.execute("FLUSHDB")
    }

    @Test
    fun `registration rejection returns retry metadata as HTTP 429`() {
        register("first-${UUID.randomUUID()}@example.com").then().statusCode(201)

        val rejection = register("second-${UUID.randomUUID()}@example.com")

        assertRateLimitResponse(rejection, expectedLimit = 1)
    }

    @Test
    fun `login rejection returns retry metadata from the authentication mechanism`() {
        val email = "login-${UUID.randomUUID()}@example.com"
        register(email).then().statusCode(201)
        redis.execute("FLUSHDB")

        login(email).then().statusCode(200)
        val rejection = login(email)

        assertRateLimitResponse(rejection, expectedLimit = 1)
    }

    @Test
    fun `sixth failed password within a minute is rejected by the identity bucket`() {
        val email = "failed-password-${UUID.randomUUID()}@example.com"
        register(email).then().statusCode(201)
        redis.execute("FLUSHDB")

        repeat(5) {
            login(email, password = "definitely-wrong-password").then().statusCode(401)
            resetLoginAttemptForLoopback()
        }

        val rejection = login(email, password = "definitely-wrong-password")

        assertRateLimitResponse(rejection, expectedLimit = 5)
    }

    private fun register(email: String): Response =
        given()
            .contentType(ContentType.JSON)
            .body(mapOf("email" to email, "password" to PASSWORD))
            .post("/api/v1/auth/registrations")

    private fun login(
        email: String,
        password: String = PASSWORD,
    ): Response =
        given()
            .contentType(ContentType.URLENC)
            .formParam("email", email)
            .formParam("password", password)
            .post("/api/v1/auth/sessions")

    private fun resetLoginAttemptForLoopback() {
        LOOPBACK_SUBJECTS.forEach { loopback ->
            rateLimiter.reset(RateLimitPolicy.LOGIN_ATTEMPT, RateLimitSubject(loopback))
        }
    }

    private fun assertRateLimitResponse(
        response: Response,
        expectedLimit: Int,
    ) {
        assertEquals(429, response.statusCode)
        assertTrue(response.contentType.startsWith(ContentType.JSON.toString()))
        assertEquals("rate_limit_exceeded", response.jsonPath().getString("code"))
        assertEquals(expectedLimit, response.jsonPath().getInt("limit"))
        assertEquals(0, response.jsonPath().getInt("remaining"))

        val retryAfterHeader = response.getHeader("Retry-After").toLong()
        val retryAfterBody = response.jsonPath().getLong("retryAfterSeconds")
        assertTrue(retryAfterHeader >= 1L)
        assertEquals(retryAfterHeader, retryAfterBody)
    }

    private companion object {
        const val PASSWORD = "correct horse battery staple"
        val LOOPBACK_SUBJECTS =
            listOf(
                "ip:127.0.0.1",
                "ip:0:0:0:0:0:0:0:1",
            )
    }
}
