package com.takeres.janus.ratelimit.infrastructure.http

import com.takeres.janus.ratelimit.application.RateLimitSubject
import io.vertx.ext.web.RoutingContext
import jakarta.enterprise.context.ApplicationScoped
import java.net.InetAddress

@ApplicationScoped
class ClientIpRateLimitSubjectFactory {
    fun create(routingContext: RoutingContext): RateLimitSubject {
        val peerAddress = routingContext.request().remoteAddress().hostAddress()
        return RateLimitSubject("ip:${canonicalIpAddress(peerAddress)}")
    }

    internal fun canonicalIpAddress(value: String): String = InetAddress.getByName(value).hostAddress
}
