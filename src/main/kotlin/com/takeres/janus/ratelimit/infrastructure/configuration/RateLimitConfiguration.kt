package com.takeres.janus.ratelimit.infrastructure.configuration

import com.takeres.janus.ratelimit.application.RateLimitPolicy
import io.smallrye.config.ConfigMapping
import java.time.Duration

@ConfigMapping(prefix = "janus.rate-limit")
interface RateLimitConfiguration {
    fun enabled(): Boolean

    fun redis(): Redis

    fun registration(): Window

    fun loginAttempt(): Window

    fun loginFailure(): Window

    fun agentCreate(): Window

    fun agentUpdate(): Window

    fun chatMessage(): Window

    fun sse(): Sse

    fun audit(): Audit

    interface Redis {
        fun keyPrefix(): String
    }

    interface Window {
        fun limit(): Int

        fun window(): Duration
    }

    interface Sse {
        fun maxConnections(): Int

        fun leaseTtl(): Duration

        fun heartbeatInterval(): Duration
    }

    interface Audit {
        fun collection(): String

        fun retention(): Duration

        fun hashKey(): String
    }
}

internal data class ConfiguredRateLimit(
    val limit: Int,
    val window: Duration,
)

internal fun RateLimitConfiguration.limitFor(policy: RateLimitPolicy): ConfiguredRateLimit {
    val configured =
        when (policy) {
            RateLimitPolicy.REGISTRATION -> {
                registration().asConfigured()
            }

            RateLimitPolicy.LOGIN_ATTEMPT -> {
                loginAttempt().asConfigured()
            }

            RateLimitPolicy.LOGIN_FAILURE -> {
                loginFailure().asConfigured()
            }

            RateLimitPolicy.AGENT_CREATE -> {
                agentCreate().asConfigured()
            }

            RateLimitPolicy.AGENT_UPDATE -> {
                agentUpdate().asConfigured()
            }

            RateLimitPolicy.CHAT_MESSAGE -> {
                chatMessage().asConfigured()
            }

            RateLimitPolicy.SSE_CONNECTION -> {
                ConfiguredRateLimit(
                    limit = sse().maxConnections(),
                    window = sse().leaseTtl(),
                )
            }
        }
    require(configured.limit > 0) { "Rate limit '${policy.externalName}' must be positive" }
    require(!configured.window.isNegative && !configured.window.isZero) {
        "Rate-limit window '${policy.externalName}' must be positive"
    }
    return configured
}

private fun RateLimitConfiguration.Window.asConfigured(): ConfiguredRateLimit {
    val configuredLimit = limit()
    return ConfiguredRateLimit(limit = configuredLimit, window = window())
}
