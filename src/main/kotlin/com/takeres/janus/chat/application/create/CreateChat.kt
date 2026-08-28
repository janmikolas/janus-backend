package com.takeres.janus.chat.application.create

import com.takeres.janus.chat.application.ChatDetailsValidator
import com.takeres.janus.chat.application.port.ChatRepository
import com.takeres.janus.chat.domain.Chat
import com.takeres.janus.chat.domain.ChatId
import com.takeres.janus.identity.application.port.AuthenticatedUser
import jakarta.enterprise.context.ApplicationScoped
import jakarta.transaction.Transactional
import java.time.Clock
import java.time.Instant
import java.util.UUID

data class CreateChatCommand(
    val name: String?,
)

@ApplicationScoped
class CreateChat(
    private val authenticatedUser: AuthenticatedUser,
    private val chats: ChatRepository,
) {
    @Transactional
    fun execute(command: CreateChatCommand): Chat {
        val now = Instant.now(Clock.systemUTC())
        val chat =
            Chat(
                id = ChatId(UUID.randomUUID()),
                ownerId = authenticatedUser.account().id,
                name = ChatDetailsValidator.validateName(command.name),
                messages = emptyList(),
                createdAt = now,
                updatedAt = now,
            )
        chats.create(chat)
        return chat
    }
}
