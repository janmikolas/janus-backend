package com.takeres.janus.chat.application

internal object ChatDetailsValidator {
    fun validateName(value: String?): String {
        val name = value?.trim().orEmpty()
        if (name.isEmpty()) {
            throw InvalidChatException("Název chatu je povinný.")
        }
        if (name.length > MAXIMUM_NAME_LENGTH) {
            throw InvalidChatException("Název chatu může mít nejvýše 100 znaků.")
        }
        return name
    }

    private const val MAXIMUM_NAME_LENGTH = 100
}
