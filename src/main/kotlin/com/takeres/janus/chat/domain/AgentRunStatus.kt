package com.takeres.janus.chat.domain

enum class AgentRunStatus {
    QUEUED,
    RUNNING,
    COMPLETED,
    FAILED,
    CANCELLED,
    ;

    companion object {
        fun parse(value: String): AgentRunStatus? = entries.find { it.name == value }
    }
}
