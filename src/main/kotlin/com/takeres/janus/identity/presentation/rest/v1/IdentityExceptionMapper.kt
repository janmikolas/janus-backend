package com.takeres.janus.identity.presentation.rest.v1

import com.takeres.janus.identity.application.EmailAlreadyRegisteredException
import com.takeres.janus.identity.application.IdentityApplicationException
import com.takeres.janus.identity.application.InvalidRegistrationException
import jakarta.ws.rs.core.Response
import jakarta.ws.rs.ext.ExceptionMapper
import jakarta.ws.rs.ext.Provider

@Provider
class IdentityExceptionMapper : ExceptionMapper<IdentityApplicationException> {
    override fun toResponse(exception: IdentityApplicationException): Response {
        val status =
            when (exception) {
                is InvalidRegistrationException -> Response.Status.BAD_REQUEST
                is EmailAlreadyRegisteredException -> Response.Status.CONFLICT
            }
        return Response
            .status(status)
            .entity(IdentityErrorResponse(exception.code, exception.message))
            .build()
    }
}
