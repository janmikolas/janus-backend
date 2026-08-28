package com.takeres.janus.chat.application.port

import com.takeres.janus.chat.domain.Chat
import com.takeres.janus.chat.domain.ChatId
import com.takeres.janus.chat.domain.UserMessage
import com.takeres.janus.identity.domain.UserId

interface ChatRepository {
    fun findAllByOwnerId(ownerId: UserId): List<Chat>

    fun findByIdAndOwnerId(
        id: ChatId,
        ownerId: UserId,
    ): Chat?

    fun create(chat: Chat)

    fun rename(chat: Chat): Boolean

    fun delete(
        id: ChatId,
        ownerId: UserId,
    ): Boolean

    fun addMessage(
        chat: Chat,
        message: UserMessage,
    ): Boolean
}
