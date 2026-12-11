package com.example.data

import com.example.data.ai.BratanAiService
import com.example.data.ai.VoiceTurnResult
import com.example.data.local.BuddyPreferencesStore
import com.example.data.local.ChatMessageDao
import com.example.data.local.ChatMessageEntity
import com.example.model.BanterLevel
import com.example.model.BuddyPreferences
import com.example.model.ChatMessage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class ChatRepository(
    private val dao: ChatMessageDao,
    private val preferencesStore: BuddyPreferencesStore,
    private val aiService: BratanAiService,
) {
    val messages: Flow<List<ChatMessage>> = dao.observeAllMessages().map { list ->
        list.map { it.toDomain() }
    }

    val preferences: Flow<BuddyPreferences> = preferencesStore.preferences

    suspend fun getMessagesSnapshot(): List<ChatMessage> =
        dao.getAllMessagesOnce().map { it.toDomain() }

    suspend fun saveMessage(message: ChatMessage): Long =
        dao.insertMessage(ChatMessageEntity.fromDomain(message))

    suspend fun deleteMessage(id: Long) {
        dao.deleteMessageById(id)
    }

    suspend fun clearChat() {
        dao.clearAllMessages()
    }

    suspend fun updatePreferences(
        nickname: String,
        banterLevel: BanterLevel,
        autoSpeakReplies: Boolean,
    ) {
        preferencesStore.updatePreferences(
            nickname = nickname,
            banterLevel = banterLevel,
            autoSpeakReplies = autoSpeakReplies,
        )
    }

    suspend fun updateBanterLevel(banterLevel: BanterLevel) {
        preferencesStore.updateBanterLevel(banterLevel)
    }

    suspend fun updateAutoSpeak(enabled: Boolean) {
        preferencesStore.updateAutoSpeak(enabled)
    }

    suspend fun streamReply(
        historyMessages: List<ChatMessage>,
        userPrompt: String,
        banterLevel: BanterLevel,
        nickname: String,
        onChunk: (String) -> Unit,
    ): String = aiService.streamChatReply(
        historyMessages = historyMessages,
        userMessage = userPrompt,
        banterLevel = banterLevel,
        nickname = nickname,
        onChunk = onChunk,
    )

    suspend fun processVoiceTurn(
        audioBytes: ByteArray,
        mimeType: String,
        historyMessages: List<ChatMessage>,
        banterLevel: BanterLevel,
        nickname: String,
    ): VoiceTurnResult = aiService.processVoiceTurn(
        audioBytes = audioBytes,
        mimeType = mimeType,
        historyMessages = historyMessages,
        banterLevel = banterLevel,
        nickname = nickname,
    )

    suspend fun synthesizeSpeechWav(
        text: String,
        banterLevel: BanterLevel,
    ): ByteArray? = aiService.synthesizeSpeechWav(
        text = text,
        banterLevel = banterLevel,
    )
}
