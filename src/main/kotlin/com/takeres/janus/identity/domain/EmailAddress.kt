package com.takeres.janus.identity.domain

import java.util.Locale

@ConsistentCopyVisibility
data class EmailAddress private constructor(
    val value: String,
    val normalized: String,
) {
    companion object {
        private val format = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")

        fun parse(rawValue: String?): EmailAddress? {
            val value = rawValue?.trim()?.takeIf { it.length <= 320 && format.matches(it) } ?: return null
            return EmailAddress(value = value, normalized = value.lowercase(Locale.ROOT))
        }
    }
}
