package com.takeres.janus.chat.infrastructure.servicebus

import com.azure.messaging.servicebus.ServiceBusClientBuilder
import com.azure.messaging.servicebus.ServiceBusMessage
import com.azure.messaging.servicebus.ServiceBusProcessorClient
import com.azure.messaging.servicebus.ServiceBusReceivedMessageContext
import com.azure.messaging.servicebus.ServiceBusSenderClient
import com.takeres.janus.chat.application.execution.AgentRunExecutionOutcome
import com.takeres.janus.chat.application.execution.AgentRunOutboxPublisher
import com.takeres.janus.chat.application.execution.ExecuteAgentRun
import com.takeres.janus.chat.application.port.PendingAgentRunDispatch
import com.takeres.janus.chat.domain.AgentRunId
import io.quarkus.runtime.ShutdownEvent
import io.quarkus.runtime.StartupEvent
import jakarta.enterprise.context.ApplicationScoped
import jakarta.enterprise.event.Observes
import org.eclipse.microprofile.config.inject.ConfigProperty
import org.jboss.logging.Logger
import java.time.Duration
import java.util.Optional
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

@ApplicationScoped
class ServiceBusAgentRunRuntime(
    private val outboxPublisher: AgentRunOutboxPublisher,
    private val executeAgentRun: ExecuteAgentRun,
    @ConfigProperty(name = "janus.execution.enabled") private val enabled: Boolean,
    @ConfigProperty(name = "janus.execution.service-bus.connection-string")
    configuredConnectionString: Optional<String>,
    @ConfigProperty(name = "janus.execution.service-bus.queue") private val queueName: String,
    @ConfigProperty(name = "janus.execution.outbox.poll-interval") private val pollInterval: Duration,
) {
    private val connectionString = configuredConnectionString.orElse("")
    private var sender: ServiceBusSenderClient? = null
    private var processor: ServiceBusProcessorClient? = null
    private var scheduler: ScheduledExecutorService? = null

    @Suppress("UnusedParameter")
    fun start(
        @Observes startupEvent: StartupEvent,
    ) {
        if (!enabled) return
        require(connectionString.isNotBlank()) { "Service Bus connection string is required when execution is enabled" }
        require(queueName.isNotBlank()) { "Service Bus queue name is required when execution is enabled" }

        val clientBuilder = ServiceBusClientBuilder().connectionString(connectionString)
        sender = clientBuilder.sender().queueName(queueName).buildClient()
        processor =
            clientBuilder
                .sessionProcessor()
                .queueName(queueName)
                .disableAutoComplete()
                .maxConcurrentSessions(MAX_CONCURRENT_SESSIONS)
                .maxConcurrentCalls(MAX_CONCURRENT_CALLS_PER_SESSION)
                .maxAutoLockRenewDuration(MAX_LOCK_RENEWAL)
                .processMessage(::processMessage)
                .processError { context ->
                    LOG.errorf(
                        context.exception,
                        "Service Bus processor error in namespace %s",
                        context.fullyQualifiedNamespace,
                    )
                }.buildProcessorClient()
                .also(ServiceBusProcessorClient::start)

        scheduler =
            Executors
                .newSingleThreadScheduledExecutor { runnable ->
                    Thread(runnable, "janus-agent-run-outbox").apply { isDaemon = true }
                }.also { executor ->
                    executor.scheduleWithFixedDelay(
                        ::publishOutboxSafely,
                        0,
                        pollInterval.toMillis().coerceAtLeast(MINIMUM_POLL_MILLIS),
                        TimeUnit.MILLISECONDS,
                    )
                }
        LOG.info("Local asynchronous Agent Run execution started")
    }

    @Suppress("UnusedParameter")
    fun stop(
        @Observes shutdownEvent: ShutdownEvent,
    ) {
        scheduler?.shutdown()
        processor?.close()
        sender?.close()
    }

    @Suppress("TooGenericExceptionCaught")
    private fun publishOutboxSafely() {
        try {
            val currentSender = sender ?: return
            outboxPublisher.pending(OUTBOX_BATCH_SIZE).forEach { dispatch ->
                currentSender.sendMessage(dispatch.toServiceBusMessage())
                outboxPublisher.markPublished(dispatch)
            }
        } catch (exception: Exception) {
            LOG.error("Agent Run outbox publish failed; unpublished rows will be retried", exception)
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun processMessage(context: ServiceBusReceivedMessageContext) {
        val runId = parseRunId(context.message.body.toString())
        if (runId == null) {
            LOG.warn("Dead-lettering malformed Agent Run queue message")
            context.deadLetter()
            return
        }

        try {
            when (executeAgentRun.execute(runId)) {
                AgentRunExecutionOutcome.NOT_FOUND -> {
                    LOG.warnf("Dead-lettering Agent Run message for unknown run %s", runId.value)
                    context.deadLetter()
                }

                AgentRunExecutionOutcome.ALREADY_CLAIMED,
                AgentRunExecutionOutcome.EXECUTED,
                -> {
                    context.complete()
                }
            }
        } catch (exception: Exception) {
            LOG.errorf(exception, "Unexpected Agent Run consumer failure for %s", runId.value)
            context.abandon()
        }
    }

    private fun parseRunId(body: String): AgentRunId? = runCatching { AgentRunId(UUID.fromString(body)) }.getOrNull()

    private companion object {
        val LOG: Logger = Logger.getLogger(ServiceBusAgentRunRuntime::class.java)
        val MAX_LOCK_RENEWAL: Duration = Duration.ofMinutes(12)
        const val MAX_CONCURRENT_SESSIONS = 20
        const val MAX_CONCURRENT_CALLS_PER_SESSION = 1
        const val OUTBOX_BATCH_SIZE = 50
        const val MINIMUM_POLL_MILLIS = 100L
    }
}

internal fun PendingAgentRunDispatch.toServiceBusMessage(): ServiceBusMessage =
    ServiceBusMessage(agentRunId.value.toString())
        .setMessageId(agentRunId.value.toString())
        .setCorrelationId(eventId.toString())
        .setSessionId("chat:${chatId.value}:agent:${agentId.value}")
        .setSubject(AGENT_RUN_REQUESTED_EVENT)

private const val AGENT_RUN_REQUESTED_EVENT = "agent-run.requested.v1"
