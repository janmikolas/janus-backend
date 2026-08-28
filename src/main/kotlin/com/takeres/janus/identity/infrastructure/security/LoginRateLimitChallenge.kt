package com.takeres.janus.identity.infrastructure.security

import com.takeres.janus.ratelimit.application.RateLimitExceededException
import com.takeres.janus.ratelimit.application.RateLimitUnavailableException
import io.quarkus.vertx.http.runtime.security.ChallengeData
import io.smallrye.mutiny.CompositeException
import io.smallrye.mutiny.Uni
import io.vertx.core.http.HttpHeaders
import io.vertx.ext.web.RoutingContext
import java.time.Duration

internal object LoginRateLimitChallenge {
    fun findFailure(failure: Throwable): RuntimeException? =
        when (failure) {
            is RateLimitExceededException -> failure
            is RateLimitUnavailableException -> failure
            is CompositeException -> failure.causes.firstNotNullOfOrNull(::findFailure)
            else -> failure.cause?.let(::findFailure)
        }

    fun challenge(failure: RuntimeException): Uni<ChallengeData>? =
        when (failure) {
            is RateLimitExceededException -> {
                Uni.createFrom().item(
                    ChallengeData(
                        TOO_MANY_REQUESTS,
                        mapOf(HttpHeaders.RETRY_AFTER to retryAfterSeconds(failure.retryAfter).toString()),
                    ),
                )
            }

            is RateLimitUnavailableException -> {
                Uni.createFrom().item(ChallengeData(SERVICE_UNAVAILABLE))
            }

            else -> {
                null
            }
        }

    fun send(
        context: RoutingContext,
        failure: RuntimeException,
    ): Uni<Boolean>? =
        when (failure) {
            is RateLimitExceededException -> sendExceeded(context, failure)
            is RateLimitUnavailableException -> sendUnavailable(context)
            else -> null
        }

    private fun sendExceeded(
        context: RoutingContext,
        failure: RateLimitExceededException,
    ): Uni<Boolean> {
        val retryAfterSeconds = retryAfterSeconds(failure.retryAfter)
        val body =
            """{"code":"rate_limit_exceeded","message":"Příliš mnoho požadavků. Zkuste to znovu později.","limit":${failure.limit},"remaining":0,"retryAfterSeconds":$retryAfterSeconds}"""
        return sendJson(context, TOO_MANY_REQUESTS, body, retryAfterSeconds)
    }

    private fun sendUnavailable(context: RoutingContext): Uni<Boolean> {
        val body =
            """{"code":"rate_limit_unavailable","message":"Ochrana API je dočasně nedostupná. Zkuste to znovu později."}"""
        return sendJson(context, SERVICE_UNAVAILABLE, body)
    }

    private fun sendJson(
        context: RoutingContext,
        status: Int,
        body: String,
        retryAfterSeconds: Long? = null,
    ): Uni<Boolean> {
        val response =
            context
                .response()
                .setStatusCode(status)
                .putHeader(HttpHeaders.CONTENT_TYPE, "application/json")
                .putHeader(HttpHeaders.CACHE_CONTROL, "no-store")
        if (retryAfterSeconds != null) {
            response.putHeader(HttpHeaders.RETRY_AFTER, retryAfterSeconds.toString())
        }
        response.end(body)
        return Uni.createFrom().item(true)
    }

    private fun retryAfterSeconds(duration: Duration): Long {
        val roundedSeconds = duration.seconds + if (duration.nano == 0) 0 else 1
        return roundedSeconds.coerceAtLeast(1)
    }

    private const val TOO_MANY_REQUESTS = 429
    private const val SERVICE_UNAVAILABLE = 503
}
