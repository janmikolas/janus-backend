package com.takeres.janus.agent.domain

enum class ConnectorCode {
    KOSIK,
    ROHLIK,
    ;

    companion object {
        fun parse(value: String): ConnectorCode? = entries.find { it.name == value }
    }
}
