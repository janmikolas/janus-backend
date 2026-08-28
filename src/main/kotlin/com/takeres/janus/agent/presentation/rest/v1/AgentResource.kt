package com.takeres.janus.agent.presentation.rest.v1

import com.takeres.janus.agent.application.create.CreateAgent
import com.takeres.janus.agent.application.create.CreateAgentCommand
import com.takeres.janus.agent.application.list.ListAgents
import com.takeres.janus.agent.application.update.UpdateAgent
import com.takeres.janus.agent.application.update.UpdateAgentCommand
import com.takeres.janus.agent.domain.AgentId
import com.takeres.janus.identity.application.port.AuthenticatedUser
import com.takeres.janus.ratelimit.application.ApiRateLimiter
import com.takeres.janus.ratelimit.application.RateLimitPolicy
import com.takeres.janus.ratelimit.application.RateLimitSubject
import io.quarkus.security.Authenticated
import jakarta.ws.rs.Consumes
import jakarta.ws.rs.GET
import jakarta.ws.rs.POST
import jakarta.ws.rs.PUT
import jakarta.ws.rs.Path
import jakarta.ws.rs.PathParam
import jakarta.ws.rs.Produces
import jakarta.ws.rs.core.MediaType
import jakarta.ws.rs.core.Response
import java.util.UUID

@Path("/v1/agents")
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
class AgentResource(
    private val listAgents: ListAgents,
    private val createAgent: CreateAgent,
    private val updateAgent: UpdateAgent,
    private val authenticatedUser: AuthenticatedUser,
    private val rateLimiter: ApiRateLimiter,
) {
    @GET
    @Authenticated
    fun list(): List<AgentResponse> = listAgents.execute().map(AgentResponse::from)

    @POST
    @Authenticated
    fun create(request: SaveAgentRequest): Response {
        val ownerId = authenticatedUser.account().id.value
        rateLimiter.consume(
            RateLimitPolicy.AGENT_CREATE,
            RateLimitSubject(value = "user:$ownerId", ownerId = ownerId),
        )
        val agent =
            createAgent.execute(
                CreateAgentCommand(request.name, request.instructions, request.connectorCodes),
            )
        return Response.status(Response.Status.CREATED).entity(AgentResponse.from(agent)).build()
    }

    @PUT
    @Path("/{uuid}")
    @Authenticated
    fun update(
        @PathParam("uuid") uuid: UUID,
        request: SaveAgentRequest,
    ): AgentResponse {
        val ownerId = authenticatedUser.account().id.value
        rateLimiter.consume(
            RateLimitPolicy.AGENT_UPDATE,
            RateLimitSubject(value = "user:$ownerId:agent:$uuid", ownerId = ownerId),
        )
        return AgentResponse.from(
            updateAgent.execute(
                UpdateAgentCommand(AgentId(uuid), request.name, request.instructions, request.connectorCodes),
            ),
        )
    }
}
