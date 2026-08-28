package com.takeres.janus.ratelimit.integration

import io.quarkus.test.common.QuarkusTestResourceLifecycleManager
import org.testcontainers.containers.GenericContainer
import org.testcontainers.mongodb.MongoDBContainer
import org.testcontainers.utility.DockerImageName

class RateLimitInfrastructureTestResource : QuarkusTestResourceLifecycleManager {
    private lateinit var redis: RedisTestContainer
    private lateinit var mongodb: MongoDBContainer

    override fun start(): Map<String, String> {
        redis =
            RedisTestContainer(DockerImageName.parse("redis:8.8.2-alpine"))
                .withExposedPorts(REDIS_PORT)
        mongodb =
            MongoDBContainer("mongo:8.3.2")
                .withEnv("GLIBC_TUNABLES", "glibc.pthread.rseq=1")

        redis.start()
        try {
            mongodb.start()
        } catch (exception: RuntimeException) {
            redis.stop()
            throw exception
        }

        return mapOf(
            "quarkus.redis.devservices.enabled" to "false",
            "quarkus.redis.hosts" to "redis://${redis.host}:${redis.getMappedPort(REDIS_PORT)}",
            "quarkus.redis.max-pool-waiting" to "64",
            "quarkus.mongodb.devservices.enabled" to "false",
            "quarkus.mongodb.connection-string" to mongodb.connectionString,
            "quarkus.mongodb.database" to MONGODB_DATABASE,
            "quarkus.mongodb.health.enabled" to "false",
            "quarkus.otel.exporter.otlp.enabled" to "false",
            "janus.rate-limit.enabled" to "true",
            "janus.rate-limit.agent-create.limit" to "2",
            "janus.rate-limit.agent-create.window" to "PT1S",
        )
    }

    override fun stop() {
        if (::mongodb.isInitialized) {
            mongodb.stop()
        }
        if (::redis.isInitialized) {
            redis.stop()
        }
    }

    private companion object {
        const val REDIS_PORT = 6379
        const val MONGODB_DATABASE = "janus-rate-limit-test"
    }
}

private class RedisTestContainer(
    imageName: DockerImageName,
) : GenericContainer<RedisTestContainer>(imageName)
