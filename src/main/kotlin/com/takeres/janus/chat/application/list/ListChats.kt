package com.takeres.janus.chat.application.list

import com.takeres.janus.chat.application.port.ChatRepository
import com.takeres.janus.chat.domain.Chat
import com.takeres.janus.identity.application.port.AuthenticatedUser
import jakarta.enterprise.context.ApplicationScoped
import jakarta.transaction.Transactional

@ApplicationScoped
class ListChats(
    private val authenticatedUser: AuthenticatedUser,
    private val chats: ChatRepository,
) {
    @Transactional(Transactional.TxType.SUPPORTS)
    fun execute(): List<Chat> = chats.findAllByOwnerId(authenticatedUser.account().id)
}
