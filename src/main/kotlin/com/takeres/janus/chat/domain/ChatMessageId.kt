package com.takeres.janus.chat.domain

import java.util.UUID

@JvmInline
value class ChatMessageId(
    val value: UUID,
) {
    override fun toString(): String = value.toString()
}
