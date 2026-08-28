package com.takeres.janus.identity.presentation.rest.v1

import com.takeres.janus.identity.application.authentication.GetCurrentUser
import io.quarkus.security.Authenticated
import jakarta.ws.rs.GET
import jakarta.ws.rs.Path
import jakarta.ws.rs.Produces
import jakarta.ws.rs.core.MediaType

@Path("/v1/auth/me")
@Produces(MediaType.APPLICATION_JSON)
class CurrentUserResource(
    private val getCurrentUser: GetCurrentUser,
) {
    @GET
    @Authenticated
    fun currentUser(): UserResponse = UserResponse.from(getCurrentUser.execute())
}
