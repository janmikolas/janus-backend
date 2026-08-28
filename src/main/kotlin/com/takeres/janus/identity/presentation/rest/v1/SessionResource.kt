package com.takeres.janus.identity.presentation.rest.v1

import io.quarkus.security.Authenticated
import jakarta.ws.rs.DELETE
import jakarta.ws.rs.Path
import jakarta.ws.rs.core.HttpHeaders
import jakarta.ws.rs.core.Response
import org.eclipse.microprofile.config.inject.ConfigProperty

@Path("/v1/auth/sessions")
class SessionResource(
    @ConfigProperty(name = "quarkus.http.auth.form.cookie-name", defaultValue = "janus-session")
    private val cookieName: String,
) {
    @DELETE
    @Path("/current")
    @Authenticated
    fun logOut(): Response =
        Response
            .noContent()
            .header(HttpHeaders.SET_COOKIE, "$cookieName=; Path=/; Max-Age=0; HttpOnly; SameSite=Strict")
            .build()
}
