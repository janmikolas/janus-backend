package com.takeres.janus.chat.domain

enum class AgentRunRetryKind {
    MANUAL,
    AUTOMATIC,
    ;

    companion object {
        fun parse(value: String): AgentRunRetryKind? = entries.firstOrNull { it.name == value }
    }
}
