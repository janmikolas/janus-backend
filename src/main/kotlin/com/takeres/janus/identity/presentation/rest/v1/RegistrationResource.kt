package com.takeres.janus.identity.presentation.rest.v1

import com.takeres.janus.identity.application.registration.RegisterUser
import com.takeres.janus.identity.application.registration.RegisterUserCommand
import com.takeres.janus.ratelimit.application.ApiRateLimiter
import com.takeres.janus.ratelimit.application.RateLimitPolicy
import com.takeres.janus.ratelimit.infrastructure.http.ClientIpRateLimitSubjectFactory
import io.vertx.ext.web.RoutingContext
import jakarta.annotation.security.PermitAll
import jakarta.ws.rs.Consumes
import jakarta.ws.rs.POST
import jakarta.ws.rs.Path
import jakarta.ws.rs.Produces
import jakarta.ws.rs.core.MediaType
import jakarta.ws.rs.core.Response

@Path("/v1/auth/registrations")
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
class RegistrationResource(
    private val registerUser: RegisterUser,
    private val rateLimiter: ApiRateLimiter,
    private val clientIpSubjectFactory: ClientIpRateLimitSubjectFactory,
    private val routingContext: RoutingContext,
) {
    @POST
    @PermitAll
    fun register(request: RegisterUserRequest): Response {
        rateLimiter.consume(RateLimitPolicy.REGISTRATION, clientIpSubjectFactory.create(routingContext))
        val account = registerUser.execute(RegisterUserCommand(request.email, request.password))
        return Response
            .status(Response.Status.CREATED)
            .entity(UserResponse.from(account))
            .build()
    }
}
