package com.takeres.janus.ratelimit.presentation.rest

import com.takeres.janus.ratelimit.application.RateLimitExceededException
import com.takeres.janus.ratelimit.application.RateLimitUnavailableException
import jakarta.ws.rs.core.HttpHeaders
import jakarta.ws.rs.core.Response
import jakarta.ws.rs.ext.ExceptionMapper
import jakarta.ws.rs.ext.Provider
import kotlin.math.ceil

data class RateLimitErrorResponse(
    val code: String,
    val message: String,
    val limit: Int,
    val remaining: Int,
    val retryAfterSeconds: Long,
)

data class RateLimitUnavailableResponse(
    val code: String,
    val message: String,
)

@Provider
class RateLimitExceededExceptionMapper : ExceptionMapper<RateLimitExceededException> {
    override fun toResponse(exception: RateLimitExceededException): Response {
        val retryAfterSeconds =
            ceil(exception.retryAfter.toMillis() / MILLIS_PER_SECOND)
                .toLong()
                .coerceAtLeast(1)
        return Response
            .status(Response.Status.TOO_MANY_REQUESTS)
            .header(HttpHeaders.RETRY_AFTER, retryAfterSeconds)
            .entity(
                RateLimitErrorResponse(
                    code = "rate_limit_exceeded",
                    message = "Příliš mnoho požadavků. Zkuste to znovu později.",
                    limit = exception.limit,
                    remaining = 0,
                    retryAfterSeconds = retryAfterSeconds,
                ),
            ).build()
    }

    private companion object {
        const val MILLIS_PER_SECOND = 1000.0
    }
}

@Provider
class RateLimitUnavailableExceptionMapper : ExceptionMapper<RateLimitUnavailableException> {
    override fun toResponse(exception: RateLimitUnavailableException): Response =
        Response
            .status(Response.Status.SERVICE_UNAVAILABLE)
            .entity(
                RateLimitUnavailableResponse(
                    code = "rate_limit_unavailable",
                    message = "Ochrana API je dočasně nedostupná. Zkuste to znovu později.",
                ),
            ).build()
}
