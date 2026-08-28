package com.takeres.janus.chat.domain

import com.takeres.janus.identity.domain.UserId
import java.time.Instant

data class Chat(
    val id: ChatId,
    val ownerId: UserId,
    val name: String,
    val messages: List<UserMessage>,
    val createdAt: Instant,
    val updatedAt: Instant,
) {
    init {
        require(name.isNotBlank()) { "Chat name must not be blank" }
    }

    fun rename(
        name: String,
        updatedAt: Instant,
    ): Chat = copy(name = name, updatedAt = updatedAt)

    fun addMessage(message: UserMessage): Chat =
        copy(
            messages = messages + message,
            updatedAt = message.createdAt,
        )
}
