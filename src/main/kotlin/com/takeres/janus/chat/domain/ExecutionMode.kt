package com.takeres.janus.chat.domain

enum class ExecutionMode {
    SINGLE,
    PARALLEL,
    SYNTHESIZE,
    ;

    companion object {
        fun parse(value: String): ExecutionMode? = entries.find { it.name == value }
    }
}
