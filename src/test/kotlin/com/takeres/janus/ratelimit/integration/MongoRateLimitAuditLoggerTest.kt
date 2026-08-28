package com.takeres.janus.ratelimit.integration

import com.mongodb.client.MongoClient
import com.mongodb.client.MongoCollection
import com.takeres.janus.ratelimit.application.ApiRateLimiter
import com.takeres.janus.ratelimit.application.RateLimitExceededException
import com.takeres.janus.ratelimit.application.RateLimitPolicy
import com.takeres.janus.ratelimit.application.RateLimitSubject
import io.quarkus.redis.datasource.RedisDataSource
import io.quarkus.test.common.QuarkusTestResource
import io.quarkus.test.junit.QuarkusTest
import jakarta.inject.Inject
import org.bson.Document
import org.eclipse.microprofile.config.inject.ConfigProperty
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.nio.charset.StandardCharsets
import java.util.HexFormat
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

@Tag("integration")
@QuarkusTest
@QuarkusTestResource(value = RateLimitInfrastructureTestResource::class, restrictToAnnotatedClass = true)
class MongoRateLimitAuditLoggerTest {
    @Inject
    lateinit var rateLimiter: ApiRateLimiter

    @Inject
    lateinit var redis: RedisDataSource

    @Inject
    lateinit var mongoClient: MongoClient

    @ConfigProperty(name = "quarkus.mongodb.database")
    lateinit var databaseName: String

    @BeforeEach
    fun clearStores() {
        redis.execute("FLUSHDB")
        auditCollection().deleteMany(Document())
    }

    @Test
    fun `audit documents contain only a deterministic HMAC subject and denial metadata`() {
        val ownerId = UUID.randomUUID()
        val rawSubject = "email:Sensitive.User@example.com|ip:203.0.113.41"
        val subject = RateLimitSubject(rawSubject, ownerId)

        rateLimiter.consume(RateLimitPolicy.AGENT_CREATE, subject)
        rateLimiter.consume(RateLimitPolicy.AGENT_CREATE, subject)
        assertThrows(RateLimitExceededException::class.java) {
            rateLimiter.consume(RateLimitPolicy.AGENT_CREATE, subject)
        }
        rateLimiter.consume(
            RateLimitPolicy.AGENT_CREATE,
            RateLimitSubject("email:other@example.com|ip:198.51.100.12", ownerId),
        )

        val documents = auditCollection().find().toList()
        assertEquals(4, documents.size)
        val expectedSubjectHash = expectedHmac(rawSubject)
        val subjectDocuments = documents.filter { it.getString("subjectHash") == expectedSubjectHash }
        assertEquals(3, subjectDocuments.size)
        assertEquals(2, subjectDocuments.count { it.getString("outcome") == "allowed" })
        assertNotEquals(expectedSubjectHash, documents.single { it !in subjectDocuments }.getString("subjectHash"))
        assertTrue(documents.all { it.getString("subjectHash").matches(LOWERCASE_SHA_256) })

        val denied = subjectDocuments.single { it.getString("outcome") == "denied" }
        assertEquals("agent-create", denied.getString("policy"))
        assertEquals("consume", denied.getString("operation"))
        assertEquals("denied", denied.getString("outcome"))
        assertEquals(ownerId.toString(), denied.getString("ownerId"))
        assertEquals(2, denied.getInteger("limit"))
        assertEquals(0, denied.getInteger("remaining"))
        assertEquals(1L, denied.getLong("windowSeconds"))
        assertTrue(denied.getLong("retryAfterSeconds") >= 1L)

        val serializedAudit = documents.joinToString(separator = "\n", transform = Document::toJson)
        assertFalse(serializedAudit.contains("Sensitive.User", ignoreCase = true))
        assertFalse(serializedAudit.contains("example.com", ignoreCase = true))
        assertFalse(serializedAudit.contains("203.0.113.41"))
        assertFalse(serializedAudit.contains("198.51.100.12"))
    }

    @Test
    fun `audit collection has an expiry index for retention`() {
        val expiryIndex =
            auditCollection()
                .listIndexes()
                .toList()
                .single { it.getString("name") == "rate_limit_audit_expiry" }

        assertEquals(Document("expiresAt", 1), expiryIndex.get("key", Document::class.java))
        assertEquals(0L, (expiryIndex["expireAfterSeconds"] as Number).toLong())
    }

    private fun auditCollection(): MongoCollection<Document> =
        mongoClient
            .getDatabase(databaseName)
            .getCollection("rate_limit_audit_events")

    private fun expectedHmac(subject: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(HASH_KEY.toByteArray(StandardCharsets.UTF_8), "HmacSHA256"))
        return HexFormat.of().formatHex(mac.doFinal(subject.toByteArray(StandardCharsets.UTF_8)))
    }

    private companion object {
        const val HASH_KEY = "janus-test-rate-limit-audit-key"
        val LOWERCASE_SHA_256 = Regex("[0-9a-f]{64}")
    }
}
