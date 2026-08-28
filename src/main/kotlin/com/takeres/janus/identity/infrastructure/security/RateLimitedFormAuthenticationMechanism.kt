package com.takeres.janus.identity.infrastructure.security

import com.takeres.janus.ratelimit.application.RateLimitExceededException
import com.takeres.janus.ratelimit.application.RateLimitUnavailableException
import com.takeres.janus.ratelimit.infrastructure.http.ClientIpRateLimitSubjectFactory
import io.quarkus.security.AuthenticationFailedException
import io.quarkus.security.identity.IdentityProviderManager
import io.quarkus.security.identity.SecurityIdentity
import io.quarkus.security.identity.request.AuthenticationRequest
import io.quarkus.security.identity.request.UsernamePasswordAuthenticationRequest
import io.quarkus.vertx.http.runtime.security.ChallengeData
import io.quarkus.vertx.http.runtime.security.FormAuthenticationMechanism
import io.quarkus.vertx.http.runtime.security.HttpAuthenticationMechanism
import io.smallrye.mutiny.Uni
import io.vertx.core.http.HttpMethod
import io.vertx.ext.web.RoutingContext
import jakarta.annotation.Priority
import jakarta.enterprise.context.ApplicationScoped
import jakarta.enterprise.inject.Alternative
import org.eclipse.microprofile.config.inject.ConfigProperty
import java.util.function.Function

@Alternative
@Priority(1)
@ApplicationScoped
class RateLimitedFormAuthenticationMechanism(
    private val delegate: FormAuthenticationMechanism,
    private val loginRateLimitGuard: LoginRateLimitGuard,
    private val clientIpSubjectFactory: ClientIpRateLimitSubjectFactory,
    @ConfigProperty(name = "quarkus.http.auth.form.post-location", defaultValue = "/j_security_check")
    private val postLocation: String,
) : HttpAuthenticationMechanism {
    private val normalizedPostLocation = if (postLocation.startsWith('/')) postLocation else "/$postLocation"

    override fun authenticate(
        context: RoutingContext,
        identityProviderManager: IdentityProviderManager,
    ): Uni<SecurityIdentity> =
        if (isLoginRequest(context)) {
            authenticateLogin(context, identityProviderManager)
        } else {
            delegate.authenticate(context, identityProviderManager)
        }

    private fun authenticateLogin(
        context: RoutingContext,
        identityProviderManager: IdentityProviderManager,
    ): Uni<SecurityIdentity> {
        val guardedIdentityProviderManager =
            GuardedIdentityProviderManager(context, identityProviderManager, loginRateLimitGuard)
        return context
            .executeRateLimitOperation {
                loginRateLimitGuard.onAttempt(clientIpSubjectFactory.create(context))
            }.flatMap { delegate.authenticate(context, guardedIdentityProviderManager) }
            .onFailure()
            .transform { failure -> authenticationFailure(context, failure) }
    }

    override fun getChallenge(context: RoutingContext): Uni<ChallengeData> {
        val rateLimitFailure =
            context.get<RuntimeException>(RATE_LIMIT_FAILURE_CONTEXT_KEY)
                ?: return delegate.getChallenge(context)
        return LoginRateLimitChallenge.challenge(rateLimitFailure)
            ?: delegate.getChallenge(context)
    }

    override fun sendChallenge(context: RoutingContext): Uni<Boolean> {
        val rateLimitFailure =
            context.get<RuntimeException>(RATE_LIMIT_FAILURE_CONTEXT_KEY)
                ?: return delegate.sendChallenge(context)
        return LoginRateLimitChallenge.send(context, rateLimitFailure)
            ?: delegate.sendChallenge(context)
    }

    override fun getCredentialTypes(): Set<Class<out AuthenticationRequest>> = delegate.credentialTypes

    override fun getCredentialTransport(context: RoutingContext) = delegate.getCredentialTransport(context)

    override fun getPriority(): Int = delegate.priority

    private fun isLoginRequest(context: RoutingContext): Boolean =
        context.request().method() == HttpMethod.POST && context.normalizedPath().endsWith(normalizedPostLocation)

    private fun authenticationFailure(
        context: RoutingContext,
        failure: Throwable,
    ): Throwable {
        context.put(HttpAuthenticationMechanism::class.java.name, this)
        val rateLimitFailure = LoginRateLimitChallenge.findFailure(failure)
        return if (rateLimitFailure == null) {
            failure
        } else {
            context.put(RATE_LIMIT_FAILURE_CONTEXT_KEY, rateLimitFailure)
            AuthenticationFailedException(rateLimitFailure)
        }
    }

    private class GuardedIdentityProviderManager(
        private val routingContext: RoutingContext,
        private val delegate: IdentityProviderManager,
        private val loginRateLimitGuard: LoginRateLimitGuard,
    ) : IdentityProviderManager {
        override fun authenticate(request: AuthenticationRequest): Uni<SecurityIdentity> {
            if (request !is UsernamePasswordAuthenticationRequest) {
                return delegate.authenticate(request)
            }

            return routingContext
                .executeRateLimitOperation { loginRateLimitGuard.ensureFailureLimitAllows(request.username) }
                .flatMap { subject ->
                    delegate
                        .authenticate(request)
                        .call(
                            Function<SecurityIdentity, Uni<*>> {
                                routingContext.executeRateLimitOperation {
                                    loginRateLimitGuard.onAuthenticationSuccess(subject)
                                }
                            },
                        ).onFailure { failure -> failure is AuthenticationFailedException }
                        .call(
                            Function<Throwable, Uni<*>> {
                                routingContext.executeRateLimitOperation {
                                    loginRateLimitGuard.onAuthenticationFailure(subject)
                                }
                            },
                        )
                }
        }

        override fun authenticateBlocking(request: AuthenticationRequest): SecurityIdentity {
            if (request !is UsernamePasswordAuthenticationRequest) {
                return delegate.authenticateBlocking(request)
            }

            val subject = loginRateLimitGuard.ensureFailureLimitAllows(request.username)
            return try {
                delegate.authenticateBlocking(request).also {
                    loginRateLimitGuard.onAuthenticationSuccess(subject)
                }
            } catch (exception: AuthenticationFailedException) {
                loginRateLimitGuard.onAuthenticationFailure(subject)
                throw exception
            }
        }
    }

    private companion object {
        const val RATE_LIMIT_FAILURE_CONTEXT_KEY =
            "com.takeres.janus.identity.infrastructure.security.RateLimitedFormAuthenticationMechanism.rateLimitFailure"
    }
}
