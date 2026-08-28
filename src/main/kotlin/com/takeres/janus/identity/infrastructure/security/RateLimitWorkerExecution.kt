package com.takeres.janus.identity.infrastructure.security

import io.smallrye.mutiny.Uni
import io.vertx.ext.web.RoutingContext
import java.util.concurrent.Callable

internal fun <T> RoutingContext.executeRateLimitOperation(operation: () -> T): Uni<T> =
    Uni.createFrom().completionStage(
        vertx()
            .executeBlocking(Callable(operation))
            .toCompletionStage(),
    )
