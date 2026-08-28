package com.takeres.janus.chat.domain

enum class AgentRunToolPolicy {
    DISABLED,
    MCP_ALLOWLIST,
    ;

    companion object {
        fun parse(value: String): AgentRunToolPolicy? = entries.find { it.name == value }
    }
}
