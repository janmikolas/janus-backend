package com.takeres.janus.chat.application.delete

import com.takeres.janus.chat.application.ChatNotFoundException
import com.takeres.janus.chat.application.port.ChatRepository
import com.takeres.janus.chat.domain.ChatId
import com.takeres.janus.identity.application.port.AuthenticatedUser
import jakarta.enterprise.context.ApplicationScoped
import jakarta.transaction.Transactional

@ApplicationScoped
class DeleteChat(
    private val authenticatedUser: AuthenticatedUser,
    private val chats: ChatRepository,
) {
    @Transactional
    fun execute(id: ChatId) {
        if (!chats.delete(id, authenticatedUser.account().id)) throw ChatNotFoundException()
    }
}
