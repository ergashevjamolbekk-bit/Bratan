package com.example.model

enum class BanterLevel(
    val id: String,
    val labelResName: String,
    val badgeEmoji: String,
) {
    CHILL(id = "chill", labelResName = "Yumshoq", badgeEmoji = "😎"),
    STREET(id = "street", labelResName = "Ko'cha tili", badgeEmoji = "🔥"),
    SAVAGE(id = "savage", labelResName = "Qattiq podkol", badgeEmoji = "⚡");

    companion object {
        fun fromId(id: String?): BanterLevel =
            entries.firstOrNull { it.id == id } ?: STREET
    }
}

enum class AppScreenMode {
    LIVE,
    CHAT,
}

enum class LiveCallPhase {
    IDLE,
    CONNECTING,
    LISTENING,
    THINKING,
    SPEAKING,
    ERROR,
}

data class LiveCallUiState(
    val phase: LiveCallPhase = LiveCallPhase.IDLE,
    val isMicMuted: Boolean = false,
    val mouthOpenness: Float = 0f,
    val micAmplitude: Float = 0f,
    val liveUserCaption: String = "",
    val liveBuddyCaption: String = "",
    val errorMessage: String? = null,
    val usingLiveApi: Boolean = true,
)

data class ChatMessage(
    val id: Long = 0L,
    val isFromUser: Boolean,
    val text: String,
    val timestampMillis: Long = System.currentTimeMillis(),
    val banterLevel: BanterLevel = BanterLevel.STREET,
    val isVoiceInput: Boolean = false,
)

data class BuddyPreferences(
    val nickname: String = "",
    val banterLevel: BanterLevel = BanterLevel.STREET,
    val autoSpeakReplies: Boolean = true,
)

sealed interface ReplyUiState {
    data object Idle : ReplyUiState
    data object Loading : ReplyUiState
    data class Streaming(val text: String) : ReplyUiState
    data class Error(
        val message: String,
        val failedPrompt: String? = null,
    ) : ReplyUiState
}

sealed interface VoiceRecordingState {
    data object Idle : VoiceRecordingState
    data class Recording(
        val elapsedMillis: Long = 0L,
        val amplitudeNormalized: Float = 0f,
    ) : VoiceRecordingState
    data object Processing : VoiceRecordingState
}

sealed interface VoicePlaybackState {
    data object Idle : VoicePlaybackState
    data class Loading(val messageId: Long) : VoicePlaybackState
    data class Playing(val messageId: Long) : VoicePlaybackState
}
