package com.takeres.janus.identity.domain

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class EmailAddressTest {
    @Test
    fun `normalizes email for identity lookup while preserving its display value`() {
        val email = EmailAddress.parse("  User@Example.COM ")

        requireNotNull(email)
        assertEquals("User@Example.COM", email.value)
        assertEquals("user@example.com", email.normalized)
    }

    @Test
    fun `rejects malformed email`() {
        assertNull(EmailAddress.parse("not-an-email"))
    }
}
