package com.takeres.janus.chat.application

sealed class ChatApplicationException(
    val code: String,
    override val message: String,
) : RuntimeException(message)

class InvalidChatException(
    message: String,
) : ChatApplicationException("invalid_chat", message)

class InvalidChatMessageException(
    message: String,
) : ChatApplicationException("invalid_chat_message", message)

class ChatNotFoundException :
    ChatApplicationException(
        "chat_not_found",
        "Chat nebyl nalezen.",
    )

class AgentRunNotFoundException :
    ChatApplicationException(
        "agent_run_not_found",
        "Běh agenta nebyl nalezen.",
    )

class AgentRunRetryConflictException :
    ChatApplicationException(
        "agent_run_retry_conflict",
        "Znovu spustit lze pouze neúspěšný běh agenta.",
    )
