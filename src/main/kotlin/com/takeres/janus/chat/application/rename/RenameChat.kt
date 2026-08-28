package com.takeres.janus.chat.application.rename

import com.takeres.janus.chat.application.ChatDetailsValidator
import com.takeres.janus.chat.application.ChatNotFoundException
import com.takeres.janus.chat.application.port.ChatRepository
import com.takeres.janus.chat.domain.Chat
import com.takeres.janus.chat.domain.ChatId
import com.takeres.janus.identity.application.port.AuthenticatedUser
import jakarta.enterprise.context.ApplicationScoped
import jakarta.transaction.Transactional
import java.time.Clock
import java.time.Instant

data class RenameChatCommand(
    val id: ChatId,
    val name: String?,
)

@ApplicationScoped
class RenameChat(
    private val authenticatedUser: AuthenticatedUser,
    private val chats: ChatRepository,
) {
    @Transactional
    fun execute(command: RenameChatCommand): Chat {
        val ownerId = authenticatedUser.account().id
        val existing = chats.findByIdAndOwnerId(command.id, ownerId) ?: throw ChatNotFoundException()
        val renamed =
            existing.rename(
                name = ChatDetailsValidator.validateName(command.name),
                updatedAt = Instant.now(Clock.systemUTC()),
            )
        if (!chats.rename(renamed)) throw ChatNotFoundException()
        return renamed
    }
}
