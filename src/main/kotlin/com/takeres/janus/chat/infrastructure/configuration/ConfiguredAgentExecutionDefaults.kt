package com.takeres.janus.chat.infrastructure.configuration

import com.takeres.janus.chat.application.port.AgentExecutionDefaults
import jakarta.enterprise.context.ApplicationScoped
import org.eclipse.microprofile.config.inject.ConfigProperty

@ApplicationScoped
class ConfiguredAgentExecutionDefaults(
    @ConfigProperty(name = "janus.execution.model") configuredModel: String,
) : AgentExecutionDefaults {
    private val model = configuredModel.trim()

    init {
        require(model.isNotEmpty()) { "Configured agent execution model must not be blank" }
    }

    override fun model(): String = model
}
