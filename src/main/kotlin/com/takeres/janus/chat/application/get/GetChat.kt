package com.takeres.janus.chat.application.get

import com.takeres.janus.chat.application.ChatNotFoundException
import com.takeres.janus.chat.application.port.ChatRepository
import com.takeres.janus.chat.domain.Chat
import com.takeres.janus.chat.domain.ChatId
import com.takeres.janus.identity.application.port.AuthenticatedUser
import jakarta.enterprise.context.ApplicationScoped
import jakarta.transaction.Transactional

@ApplicationScoped
class GetChat(
    private val authenticatedUser: AuthenticatedUser,
    private val chats: ChatRepository,
) {
    @Transactional(Transactional.TxType.SUPPORTS)
    fun execute(id: ChatId): Chat =
        chats.findByIdAndOwnerId(id, authenticatedUser.account().id)
            ?: throw ChatNotFoundException()
}
