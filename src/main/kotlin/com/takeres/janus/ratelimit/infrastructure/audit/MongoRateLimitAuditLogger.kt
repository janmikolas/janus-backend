package com.takeres.janus.ratelimit.infrastructure.audit

import com.mongodb.MongoException
import com.mongodb.client.MongoClient
import com.mongodb.client.MongoCollection
import com.mongodb.client.model.IndexOptions
import com.mongodb.client.model.Indexes
import com.takeres.janus.ratelimit.application.port.RateLimitAuditEvent
import com.takeres.janus.ratelimit.application.port.RateLimitAuditLogger
import com.takeres.janus.ratelimit.infrastructure.configuration.RateLimitConfiguration
import io.quarkus.runtime.StartupEvent
import jakarta.enterprise.context.ApplicationScoped
import jakarta.enterprise.event.Observes
import org.bson.Document
import org.eclipse.microprofile.config.inject.ConfigProperty
import org.jboss.logging.Logger
import java.time.Instant
import java.util.Date
import java.util.concurrent.TimeUnit

@ApplicationScoped
class MongoRateLimitAuditLogger(
    private val mongoClient: MongoClient,
    @ConfigProperty(name = "quarkus.mongodb.database") private val databaseName: String,
    private val configuration: RateLimitConfiguration,
) : RateLimitAuditLogger {
    @Suppress("UnusedParameter")
    fun initialize(
        @Observes event: StartupEvent,
    ) {
        if (!configuration.enabled()) return
        try {
            collection().createIndex(
                Indexes.ascending(EXPIRES_AT),
                IndexOptions().name(EXPIRY_INDEX).expireAfter(0L, TimeUnit.SECONDS),
            )
        } catch (exception: MongoException) {
            LOG.warn("Could not initialize the rate-limit audit expiry index", exception)
        }
    }

    override fun record(event: RateLimitAuditEvent) {
        if (!configuration.enabled()) return
        try {
            collection().insertOne(event.toDocument(configuration.audit().retention()))
        } catch (exception: MongoException) {
            LOG.warnf(
                exception,
                "Could not persist a rate-limit audit event for policy %s",
                event.policy.externalName,
            )
        }
    }

    private fun collection(): MongoCollection<Document> =
        mongoClient
            .getDatabase(databaseName)
            .getCollection(configuration.audit().collection())

    private fun RateLimitAuditEvent.toDocument(retention: java.time.Duration): Document {
        val expiresAt = occurredAt.plus(retention)
        return Document("_id", id.toString())
            .append("policy", policy.externalName)
            .append("operation", operation.name.lowercase())
            .append("outcome", outcome.name.lowercase())
            .append("subjectHash", subjectHash)
            .append("ownerId", ownerId?.toString())
            .append("occurredAt", occurredAt.toDate())
            .append(EXPIRES_AT, expiresAt.toDate())
            .append("limit", limit)
            .append("windowSeconds", windowSeconds)
            .append("remaining", remaining)
            .append("retryAfterSeconds", retryAfterSeconds)
    }

    private fun Instant.toDate(): Date = Date.from(this)

    private companion object {
        val LOG: Logger = Logger.getLogger(MongoRateLimitAuditLogger::class.java)
        const val EXPIRES_AT = "expiresAt"
        const val EXPIRY_INDEX = "rate_limit_audit_expiry"
    }
}
