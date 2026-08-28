package com.takeres.janus.chat.infrastructure.stream

import com.takeres.janus.chat.application.port.AgentRunEventPublisher
import com.takeres.janus.chat.domain.AgentRun
import com.takeres.janus.chat.domain.ChatId
import com.takeres.janus.identity.domain.UserId
import io.smallrye.mutiny.Multi
import io.smallrye.mutiny.operators.multi.processors.BroadcastProcessor
import jakarta.enterprise.context.ApplicationScoped

@ApplicationScoped
class AgentRunEventStream : AgentRunEventPublisher {
    private val updates = BroadcastProcessor.create<AgentRun>()

    override fun publish(run: AgentRun) {
        updates.onNext(run)
    }

    fun subscribe(
        chatId: ChatId,
        ownerId: UserId,
    ): Multi<AgentRun> =
        updates
            .select()
            .where { run -> run.chatId == chatId && run.ownerId == ownerId }
            .onOverflow()
            .drop()
}
