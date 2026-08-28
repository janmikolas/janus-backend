package com.takeres.janus.ratelimit.infrastructure.http

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ClientIpRateLimitSubjectFactoryTest {
    private val factory = ClientIpRateLimitSubjectFactory()

    @Test
    fun `canonicalizes equivalent IPv6 client addresses`() {
        assertEquals(
            factory.canonicalIpAddress("2001:db8::1"),
            factory.canonicalIpAddress("2001:0db8:0:0:0:0:0:1"),
        )
    }

    @Test
    fun `preserves an IPv4 client address`() {
        assertEquals("192.0.2.10", factory.canonicalIpAddress("192.0.2.10"))
    }
}
