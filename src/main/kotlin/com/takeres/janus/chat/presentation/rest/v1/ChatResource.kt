package com.takeres.janus.chat.presentation.rest.v1

import com.takeres.janus.agent.domain.AgentId
import com.takeres.janus.chat.application.create.CreateChat
import com.takeres.janus.chat.application.create.CreateChatCommand
import com.takeres.janus.chat.application.delete.DeleteChat
import com.takeres.janus.chat.application.get.GetChat
import com.takeres.janus.chat.application.list.ListChats
import com.takeres.janus.chat.application.message.AddUserMessage
import com.takeres.janus.chat.application.message.AddUserMessageCommand
import com.takeres.janus.chat.application.rename.RenameChat
import com.takeres.janus.chat.application.rename.RenameChatCommand
import com.takeres.janus.chat.application.retry.RetryAgentRun
import com.takeres.janus.chat.application.retry.RetryAgentRunCommand
import com.takeres.janus.chat.domain.AgentRunId
import com.takeres.janus.chat.domain.ChatId
import com.takeres.janus.identity.application.port.AuthenticatedUser
import com.takeres.janus.ratelimit.application.ApiRateLimiter
import com.takeres.janus.ratelimit.application.RateLimitPolicy
import com.takeres.janus.ratelimit.application.RateLimitSubject
import io.quarkus.security.Authenticated
import jakarta.ws.rs.Consumes
import jakarta.ws.rs.DELETE
import jakarta.ws.rs.GET
import jakarta.ws.rs.POST
import jakarta.ws.rs.PUT
import jakarta.ws.rs.Path
import jakarta.ws.rs.PathParam
import jakarta.ws.rs.Produces
import jakarta.ws.rs.core.MediaType
import jakarta.ws.rs.core.Response
import java.util.UUID

@Path("/v1/chats")
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
class ChatResource(
    private val listChats: ListChats,
    private val getChat: GetChat,
    private val createChat: CreateChat,
    private val renameChat: RenameChat,
    private val deleteChat: DeleteChat,
    private val addUserMessage: AddUserMessage,
    private val retryAgentRun: RetryAgentRun,
    private val authenticatedUser: AuthenticatedUser,
    private val rateLimiter: ApiRateLimiter,
) {
    @GET
    @Authenticated
    fun list(): List<ChatResponse> = listChats.execute().map(ChatResponse::from)

    @POST
    @Authenticated
    fun create(request: SaveChatRequest): Response =
        Response
            .status(Response.Status.CREATED)
            .entity(ChatResponse.from(createChat.execute(CreateChatCommand(request.name))))
            .build()

    @GET
    @Path("/{uuid}")
    @Authenticated
    fun detail(
        @PathParam("uuid") uuid: UUID,
    ): ChatDetailResponse = ChatDetailResponse.from(getChat.execute(ChatId(uuid)))

    @PUT
    @Path("/{uuid}")
    @Authenticated
    fun rename(
        @PathParam("uuid") uuid: UUID,
        request: SaveChatRequest,
    ): ChatResponse =
        ChatResponse.from(
            renameChat.execute(RenameChatCommand(ChatId(uuid), request.name)),
        )

    @DELETE
    @Path("/{uuid}")
    @Authenticated
    fun delete(
        @PathParam("uuid") uuid: UUID,
    ): Response {
        deleteChat.execute(ChatId(uuid))
        return Response.noContent().build()
    }

    @POST
    @Path("/{uuid}/messages")
    @Authenticated
    fun addMessage(
        @PathParam("uuid") uuid: UUID,
        request: AddUserMessageRequest,
    ): Response {
        consumeChatMessageRateLimit()
        val message =
            addUserMessage.execute(
                AddUserMessageCommand(
                    chatId = ChatId(uuid),
                    text = request.text,
                    executionMode = request.executionMode,
                    agentIds = request.agentUuids?.map(::AgentId),
                ),
            )
        return Response.status(Response.Status.CREATED).entity(UserMessageResponse.from(message)).build()
    }

    @POST
    @Path("/{chatUuid}/agent-runs/{runUuid}/retries")
    @Consumes(MediaType.WILDCARD)
    @Authenticated
    fun retryAgentRun(
        @PathParam("chatUuid") chatUuid: UUID,
        @PathParam("runUuid") runUuid: UUID,
    ): Response {
        consumeChatMessageRateLimit()
        val retry =
            retryAgentRun.execute(
                RetryAgentRunCommand(
                    chatId = ChatId(chatUuid),
                    sourceRunId = AgentRunId(runUuid),
                ),
            )
        return Response.status(Response.Status.CREATED).entity(AgentRunResponse.from(retry)).build()
    }

    private fun consumeChatMessageRateLimit() {
        val ownerId = authenticatedUser.account().id.value
        rateLimiter.consume(
            RateLimitPolicy.CHAT_MESSAGE,
            RateLimitSubject(value = "user:$ownerId", ownerId = ownerId),
        )
    }
}
