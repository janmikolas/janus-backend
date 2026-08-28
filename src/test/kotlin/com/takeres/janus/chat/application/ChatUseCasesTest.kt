package com.takeres.janus.chat.application

import com.takeres.janus.agent.application.selection.AgentOwnership
import com.takeres.janus.agent.domain.Agent
import com.takeres.janus.agent.domain.AgentId
import com.takeres.janus.agent.domain.ConnectorCode
import com.takeres.janus.chat.application.create.CreateChat
import com.takeres.janus.chat.application.create.CreateChatCommand
import com.takeres.janus.chat.application.delete.DeleteChat
import com.takeres.janus.chat.application.get.GetChat
import com.takeres.janus.chat.application.list.ListChats
import com.takeres.janus.chat.application.message.AddUserMessage
import com.takeres.janus.chat.application.message.AddUserMessageCommand
import com.takeres.janus.chat.application.port.AgentExecutionDefaults
import com.takeres.janus.chat.application.port.AgentRunSuperseder
import com.takeres.janus.chat.application.port.ChatRepository
import com.takeres.janus.chat.application.rename.RenameChat
import com.takeres.janus.chat.application.rename.RenameChatCommand
import com.takeres.janus.chat.domain.AgentRunId
import com.takeres.janus.chat.domain.Chat
import com.takeres.janus.chat.domain.ChatId
import com.takeres.janus.chat.domain.ExecutionMode
import com.takeres.janus.chat.domain.UserMessage
import com.takeres.janus.identity.application.port.AuthenticatedUser
import com.takeres.janus.identity.domain.EmailAddress
import com.takeres.janus.identity.domain.PasswordHash
import com.takeres.janus.identity.domain.UserAccount
import com.takeres.janus.identity.domain.UserId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

class ChatUseCasesTest {
    private val executionDefaults = AgentExecutionDefaults { "gpt-5.6-luna" }
    private val noSupersession = AgentRunSuperseder { _, _ -> }

    @Test
    fun `creates trimmed chat owned by current user`() {
        val owner = account("owner@example.com")
        val repository = InMemoryChatRepository()

        val created = CreateChat(AuthenticatedAs(owner), repository).execute(CreateChatCommand("  Můj nákup  "))

        assertEquals(owner.id, created.ownerId)
        assertEquals("Můj nákup", created.name)
        assertEquals(emptyList<UserMessage>(), created.messages)
        assertEquals(created, repository.stored.single())
    }

    @Test
    fun `does not persist invalid chat`() {
        val repository = InMemoryChatRepository()
        val createChat = CreateChat(AuthenticatedAs(account("owner@example.com")), repository)

        assertThrows(InvalidChatException::class.java) {
            createChat.execute(CreateChatCommand("   "))
        }

        assertEquals(emptyList<Chat>(), repository.stored)
    }

    @Test
    fun `lists only current users chats`() {
        val owner = account("owner@example.com")
        val otherUser = account("other@example.com")
        val ownChat = chat(owner.id, "Můj chat")
        val repository = InMemoryChatRepository(ownChat, chat(otherUser.id, "Cizí chat"))

        val result = ListChats(AuthenticatedAs(owner), repository).execute()

        assertEquals(listOf(ownChat), result)
    }

    @Test
    fun `returns own chat detail with message history`() {
        val owner = account("owner@example.com")
        val selectedAgent = agentId()
        val existing = chat(owner.id, "Nákup")
        val repository = InMemoryChatRepository(existing)
        val addMessage =
            AddUserMessage(
                AuthenticatedAs(owner),
                repository,
                OwnsAgents(owner.id, listOf(selectedAgent)),
                executionDefaults,
                noSupersession,
            )
        val message =
            addMessage.execute(
                AddUserMessageCommand(
                    chatId = existing.id,
                    text = "Porovnej ceny.",
                    executionMode = "SINGLE",
                    agentIds = listOf(selectedAgent),
                ),
            )

        val detail = GetChat(AuthenticatedAs(owner), repository).execute(existing.id)

        assertEquals(listOf(message), detail.messages)
    }

    @Test
    fun `does not reveal another users chat detail`() {
        val owner = account("owner@example.com")
        val otherUser = account("other@example.com")
        val existing = chat(owner.id)
        val repository = InMemoryChatRepository(existing)

        assertThrows(ChatNotFoundException::class.java) {
            GetChat(AuthenticatedAs(otherUser), repository).execute(existing.id)
        }
    }

    @Test
    fun `renames own chat with trimmed name`() {
        val owner = account("owner@example.com")
        val existing = chat(owner.id)
        val repository = InMemoryChatRepository(existing)

        val renamed =
            RenameChat(AuthenticatedAs(owner), repository).execute(
                RenameChatCommand(existing.id, "  Týdenní nákup  "),
            )

        assertEquals("Týdenní nákup", renamed.name)
        assertEquals(renamed, repository.stored.single())
    }

    @Test
    fun `does not rename another users chat`() {
        val owner = account("owner@example.com")
        val otherUser = account("other@example.com")
        val existing = chat(owner.id, "Původní název")
        val repository = InMemoryChatRepository(existing)

        assertThrows(ChatNotFoundException::class.java) {
            RenameChat(AuthenticatedAs(otherUser), repository).execute(
                RenameChatCommand(existing.id, "Cizí změna"),
            )
        }

        assertEquals(existing, repository.stored.single())
    }

    @Test
    fun `deletes own chat and not another users chat`() {
        val owner = account("owner@example.com")
        val otherUser = account("other@example.com")
        val existing = chat(owner.id)
        val repository = InMemoryChatRepository(existing)

        assertThrows(ChatNotFoundException::class.java) {
            DeleteChat(AuthenticatedAs(otherUser), repository).execute(existing.id)
        }
        assertEquals(listOf(existing), repository.stored)

        DeleteChat(AuthenticatedAs(owner), repository).execute(existing.id)

        assertTrue(repository.stored.isEmpty())
    }

    @Test
    fun `adds trimmed user message with selected owned agents`() {
        val owner = account("owner@example.com")
        val selectedAgents = listOf(agentId(), agentId())
        val existing = chat(owner.id)
        val repository = InMemoryChatRepository(existing)
        val addMessage =
            AddUserMessage(
                AuthenticatedAs(owner),
                repository,
                OwnsAgents(owner.id, selectedAgents),
                executionDefaults,
                noSupersession,
            )

        val message =
            addMessage.execute(
                AddUserMessageCommand(
                    chatId = existing.id,
                    text = "  Porovnej ceny.  ",
                    executionMode = "PARALLEL",
                    agentIds = selectedAgents,
                ),
            )

        assertEquals("Porovnej ceny.", message.text)
        assertEquals(ExecutionMode.PARALLEL, message.executionMode)
        assertEquals(selectedAgents, message.agentIds)
        assertEquals(selectedAgents, message.agentRuns.map { it.agentId })
        assertEquals(listOf(0, 1), message.agentRuns.map { it.selectionOrder })
        assertTrue(message.agentRuns.all { it.status.name == "QUEUED" })
        assertTrue(message.agentRuns.all { it.model == "gpt-5.6-luna" })
        assertTrue(message.agentRuns.all { it.toolPolicy.name == "MCP_ALLOWLIST" })
        assertTrue(message.agentRuns.all { it.connectorCodes == setOf(ConnectorCode.KOSIK) })
        assertEquals(listOf(message), repository.stored.single().messages)
        assertEquals(1, repository.persistedMessageCount)
    }

    @Test
    fun `supersedes only unfinished runs for agents selected by the newer message`() {
        val owner = account("owner@example.com")
        val firstAgent = agentId()
        val secondAgent = agentId()
        val existing = chat(owner.id)
        val repository = InMemoryChatRepository(existing)
        val superseded = mutableListOf<List<AgentRunId>>()
        val addMessage =
            AddUserMessage(
                AuthenticatedAs(owner),
                repository,
                OwnsAgents(owner.id, listOf(firstAgent, secondAgent)),
                executionDefaults,
                AgentRunSuperseder { runIds, _ -> superseded += runIds },
            )
        val firstMessage =
            addMessage.execute(
                AddUserMessageCommand(existing.id, "První dotaz", "PARALLEL", listOf(firstAgent, secondAgent)),
            )

        addMessage.execute(
            AddUserMessageCommand(existing.id, "Novější dotaz", "SINGLE", listOf(firstAgent)),
        )

        assertEquals(emptyList<AgentRunId>(), superseded.first())
        assertEquals(listOf(firstMessage.agentRuns.first().id), superseded.last())
    }

    @Test
    fun `rejects foreign and nonexistent agents with same generic error without persisting message`() {
        val owner = account("owner@example.com")
        val otherUser = account("other@example.com")
        val ownAgent = agentId()
        val foreignAgent = agentId()
        val nonexistentAgent = agentId()
        val ownership =
            OwnsAgents(
                mapOf(
                    owner.id to setOf(ownAgent),
                    otherUser.id to setOf(foreignAgent),
                ),
            )

        listOf(foreignAgent, nonexistentAgent).forEach { unavailableAgent ->
            val existing = chat(owner.id)
            val repository = InMemoryChatRepository(existing)
            val exception =
                assertThrows(InvalidChatMessageException::class.java) {
                    AddUserMessage(
                        AuthenticatedAs(owner),
                        repository,
                        ownership,
                        executionDefaults,
                        noSupersession,
                    ).execute(
                        AddUserMessageCommand(existing.id, "Dotaz", "SINGLE", listOf(unavailableAgent)),
                    )
                }

            assertEquals("Jeden nebo více vybraných agentů není dostupných.", exception.message)
            assertEquals(emptyList<UserMessage>(), repository.stored.single().messages)
            assertEquals(0, repository.persistedMessageCount)
        }
    }

    @Test
    fun `does not persist message when execution mode selection is invalid`() {
        val owner = account("owner@example.com")
        val agents = listOf(agentId(), agentId())
        val existing = chat(owner.id)
        val repository = InMemoryChatRepository(existing)

        assertThrows(InvalidChatMessageException::class.java) {
            AddUserMessage(
                AuthenticatedAs(owner),
                repository,
                OwnsAgents(owner.id, agents),
                executionDefaults,
                noSupersession,
            ).execute(
                AddUserMessageCommand(existing.id, "Dotaz", "SINGLE", agents),
            )
        }

        assertEquals(emptyList<UserMessage>(), repository.stored.single().messages)
        assertEquals(0, repository.persistedMessageCount)
    }

    @Test
    fun `rejects synthesize until a separate synthesis run is implemented`() {
        val owner = account("owner@example.com")
        val agents = listOf(agentId(), agentId())
        val existing = chat(owner.id)
        val repository = InMemoryChatRepository(existing)

        val exception =
            assertThrows(InvalidChatMessageException::class.java) {
                AddUserMessage(
                    AuthenticatedAs(owner),
                    repository,
                    OwnsAgents(owner.id, agents),
                    executionDefaults,
                    noSupersession,
                ).execute(
                    AddUserMessageCommand(existing.id, "Syntetizuj", "SYNTHESIZE", agents),
                )
            }

        assertTrue(exception.message.contains("Synthesis Run"))
        assertEquals(emptyList<UserMessage>(), repository.stored.single().messages)
        assertEquals(0, repository.persistedMessageCount)
    }

    @Test
    fun `does not add message to another users chat`() {
        val owner = account("owner@example.com")
        val otherUser = account("other@example.com")
        val selectedAgent = agentId()
        val existing = chat(owner.id)
        val repository = InMemoryChatRepository(existing)

        assertThrows(ChatNotFoundException::class.java) {
            AddUserMessage(
                AuthenticatedAs(otherUser),
                repository,
                OwnsAgents(otherUser.id, listOf(selectedAgent)),
                executionDefaults,
                noSupersession,
            ).execute(
                AddUserMessageCommand(existing.id, "Cizí zpráva", "SINGLE", listOf(selectedAgent)),
            )
        }

        assertEquals(emptyList<UserMessage>(), repository.stored.single().messages)
        assertEquals(0, repository.persistedMessageCount)
    }

    private class AuthenticatedAs(
        private val user: UserAccount,
    ) : AuthenticatedUser {
        override fun account(): UserAccount = user
    }

    private class OwnsAgents(
        private val agentsByOwner: Map<UserId, Set<AgentId>>,
    ) : AgentOwnership {
        constructor(
            ownerId: UserId,
            agentIds: Collection<AgentId>,
        ) : this(mapOf(ownerId to agentIds.toSet()))

        override fun findAllOwnedBy(
            agentIds: List<AgentId>,
            ownerId: UserId,
        ): List<Agent> =
            agentIds
                .filter { it in agentsByOwner[ownerId].orEmpty() }
                .map { id ->
                    Agent(
                        id = id,
                        ownerId = ownerId,
                        name = "Agent ${id.value}",
                        instructions = "Testovací instrukce.",
                        connectorCodes = setOf(ConnectorCode.KOSIK),
                        createdAt = Instant.EPOCH,
                        updatedAt = Instant.EPOCH,
                    )
                }
    }

    private class InMemoryChatRepository(
        vararg initial: Chat,
    ) : ChatRepository {
        val stored = initial.toMutableList()
        var persistedMessageCount = 0

        override fun findAllByOwnerId(ownerId: UserId): List<Chat> = stored.filter { it.ownerId == ownerId }

        override fun findByIdAndOwnerId(
            id: ChatId,
            ownerId: UserId,
        ): Chat? = stored.find { it.id == id && it.ownerId == ownerId }

        override fun create(chat: Chat) {
            stored += chat
        }

        override fun rename(chat: Chat): Boolean = replace(chat)

        override fun delete(
            id: ChatId,
            ownerId: UserId,
        ): Boolean = stored.removeIf { it.id == id && it.ownerId == ownerId }

        override fun addMessage(
            chat: Chat,
            message: UserMessage,
        ): Boolean {
            if (!replace(chat)) return false
            persistedMessageCount += 1
            return true
        }

        private fun replace(chat: Chat): Boolean {
            val index = stored.indexOfFirst { it.id == chat.id && it.ownerId == chat.ownerId }
            if (index < 0) return false
            stored[index] = chat
            return true
        }
    }

    private companion object {
        fun account(email: String): UserAccount =
            UserAccount(
                id = UserId(UUID.randomUUID()),
                email = requireNotNull(EmailAddress.parse(email)),
                passwordHash = PasswordHash("hash"),
                createdAt = Instant.EPOCH,
            )

        fun chat(
            ownerId: UserId,
            name: String = "Chat",
        ): Chat =
            Chat(
                id = ChatId(UUID.randomUUID()),
                ownerId = ownerId,
                name = name,
                messages = emptyList(),
                createdAt = Instant.EPOCH,
                updatedAt = Instant.EPOCH,
            )

        fun agentId(): AgentId = AgentId(UUID.randomUUID())
    }
}
