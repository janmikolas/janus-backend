package com.takeres.janus.agent.application

sealed class AgentApplicationException(
    val code: String,
    override val message: String,
) : RuntimeException(message)

class InvalidAgentException(
    message: String,
) : AgentApplicationException("invalid_agent", message)

class AgentNotFoundException :
    AgentApplicationException(
        "agent_not_found",
        "Agent nebyl nalezen.",
    )
