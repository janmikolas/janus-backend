package com.takeres.janus.agent.presentation.rest.v1

import com.takeres.janus.agent.application.AgentApplicationException
import com.takeres.janus.agent.application.AgentNotFoundException
import com.takeres.janus.agent.application.InvalidAgentException
import jakarta.ws.rs.core.Response
import jakarta.ws.rs.ext.ExceptionMapper
import jakarta.ws.rs.ext.Provider

@Provider
class AgentExceptionMapper : ExceptionMapper<AgentApplicationException> {
    override fun toResponse(exception: AgentApplicationException): Response {
        val status =
            when (exception) {
                is InvalidAgentException -> Response.Status.BAD_REQUEST
                is AgentNotFoundException -> Response.Status.NOT_FOUND
            }
        return Response.status(status).entity(AgentErrorResponse(exception.code, exception.message)).build()
    }
}
