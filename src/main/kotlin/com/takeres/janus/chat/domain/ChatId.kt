package com.takeres.janus.chat.domain

import java.util.UUID

@JvmInline
value class ChatId(
    val value: UUID,
) {
    override fun toString(): String = value.toString()
}
