package com.takeres.janus.integration

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.mongodb.MongoDBContainer
import org.testcontainers.postgresql.PostgreSQLContainer

@Tag("integration")
@Testcontainers(disabledWithoutDocker = true)
class InfrastructureContainersSmokeTest {
    @Test
    fun `postgresql and mongodb containers start`() {
        assertTrue(postgresql.isRunning)
        assertTrue(mongodb.isRunning)
    }

    companion object {
        @Container
        @JvmField
        val postgresql = PostgreSQLContainer("postgres:18.6-alpine")

        @Container
        @JvmField
        val mongodb =
            MongoDBContainer("mongo:8.3.2")
                .withEnv("GLIBC_TUNABLES", "glibc.pthread.rseq=1")
    }
}
