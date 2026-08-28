package com.takeres.janus.chat.presentation.rest.v1

import com.takeres.janus.chat.application.AgentRunNotFoundException
import com.takeres.janus.chat.application.AgentRunRetryConflictException
import com.takeres.janus.chat.application.ChatApplicationException
import com.takeres.janus.chat.application.ChatNotFoundException
import com.takeres.janus.chat.application.InvalidChatException
import com.takeres.janus.chat.application.InvalidChatMessageException
import jakarta.ws.rs.core.Response
import jakarta.ws.rs.ext.ExceptionMapper
import jakarta.ws.rs.ext.Provider

@Provider
class ChatExceptionMapper : ExceptionMapper<ChatApplicationException> {
    override fun toResponse(exception: ChatApplicationException): Response {
        val status =
            when (exception) {
                is InvalidChatException,
                is InvalidChatMessageException,
                -> Response.Status.BAD_REQUEST

                is ChatNotFoundException -> Response.Status.NOT_FOUND

                is AgentRunNotFoundException -> Response.Status.NOT_FOUND

                is AgentRunRetryConflictException -> Response.Status.CONFLICT
            }
        return Response.status(status).entity(ChatErrorResponse(exception.code, exception.message)).build()
    }
}
