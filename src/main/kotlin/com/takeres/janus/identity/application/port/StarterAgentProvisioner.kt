package com.takeres.janus.identity.application.port

import com.takeres.janus.identity.domain.UserId

fun interface StarterAgentProvisioner {
    fun provisionFor(ownerId: UserId)
}
