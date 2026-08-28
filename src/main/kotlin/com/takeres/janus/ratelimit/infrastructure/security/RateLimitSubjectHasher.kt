package com.takeres.janus.ratelimit.infrastructure.security

import com.takeres.janus.ratelimit.infrastructure.configuration.RateLimitConfiguration
import jakarta.enterprise.context.ApplicationScoped
import java.nio.charset.StandardCharsets
import java.util.HexFormat
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

@ApplicationScoped
class RateLimitSubjectHasher(
    configuration: RateLimitConfiguration,
) {
    private val secret =
        configuration
            .audit()
            .hashKey()
            .also { require(it.length >= MINIMUM_SECRET_LENGTH) { "Rate-limit audit hash key is too short" } }
            .toByteArray(StandardCharsets.UTF_8)

    fun hash(subject: String): String {
        val mac = Mac.getInstance(HMAC_ALGORITHM)
        mac.init(SecretKeySpec(secret, HMAC_ALGORITHM))
        return HexFormat.of().formatHex(mac.doFinal(subject.toByteArray(StandardCharsets.UTF_8)))
    }

    private companion object {
        const val HMAC_ALGORITHM = "HmacSHA256"
        const val MINIMUM_SECRET_LENGTH = 16
    }
}
