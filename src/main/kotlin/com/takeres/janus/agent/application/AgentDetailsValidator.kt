package com.takeres.janus.agent.application

import com.takeres.janus.agent.domain.ConnectorCode

internal data class ValidatedAgentDetails(
    val name: String,
    val instructions: String,
    val connectorCodes: Set<ConnectorCode>,
)

internal object AgentDetailsValidator {
    fun validate(
        name: String?,
        instructions: String?,
        connectorCodes: List<String>?,
    ): ValidatedAgentDetails =
        ValidatedAgentDetails(
            name = validatedName(name),
            instructions = validatedInstructions(instructions),
            connectorCodes = validatedConnectorCodes(connectorCodes),
        )

    private fun validatedName(value: String?): String {
        val name = value?.trim().orEmpty()
        if (name.isEmpty()) {
            throw InvalidAgentException("Název agenta je povinný.")
        }
        if (name.length > MAXIMUM_NAME_LENGTH) {
            throw InvalidAgentException("Název agenta může mít nejvýše 100 znaků.")
        }
        return name
    }

    private fun validatedInstructions(value: String?): String {
        val instructions = value?.trim().orEmpty()
        if (instructions.length > MAXIMUM_INSTRUCTIONS_LENGTH) {
            throw InvalidAgentException("Instrukce mohou mít nejvýše 20000 znaků.")
        }
        return instructions
    }

    private fun validatedConnectorCodes(values: List<String>?): Set<ConnectorCode> {
        if (values.isNullOrEmpty()) {
            throw InvalidAgentException("Vyberte alespoň jeden connector.")
        }
        return values
            .map { code ->
                ConnectorCode.parse(code)
                    ?: throw InvalidAgentException("Neznámý connector '$code'. Povolené hodnoty jsou KOSIK a ROHLIK.")
            }.toSet()
    }

    private const val MAXIMUM_NAME_LENGTH = 100
    private const val MAXIMUM_INSTRUCTIONS_LENGTH = 20_000
}
