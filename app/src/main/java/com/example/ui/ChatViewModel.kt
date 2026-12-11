package com.example.ui

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.core.AppCheckDiagnostics
import com.example.data.ChatRepository
import com.example.data.ai.BratanAiService
import com.example.data.audio.LiveConversationEngine
import com.example.data.audio.VoiceAudioManager
import com.example.data.local.BratanDatabase
import com.example.data.local.BuddyPreferencesStore
import com.example.model.AppScreenMode
import com.example.model.BanterLevel
import com.example.model.BuddyPreferences
import com.example.model.ChatMessage
import com.example.model.LiveCallPhase
import com.example.model.LiveCallUiState
import com.example.model.ReplyUiState
import com.example.model.VoicePlaybackState
import com.example.model.VoiceRecordingState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

private const val TAG = "ChatViewModel"

class ChatViewModel(application: Application) : AndroidViewModel(application) {

    private val aiService by lazy { BratanAiService() }

    private val repository: ChatRepository by lazy {
        val db = BratanDatabase.getInstance(application)
        ChatRepository(
            dao = db.chatMessageDao(),
            preferencesStore = BuddyPreferencesStore(application),
            aiService = aiService,
        )
    }

    private val audioManager: VoiceAudioManager by lazy {
        VoiceAudioManager(application)
    }

    private val liveEngine: LiveConversationEngine by lazy {
        LiveConversationEngine(
            aiService = aiService,
            onTurnCompleted = { turn ->
                viewModelScope.launch {
                    val level = preferences.value.banterLevel
                    if (turn.userText.isNotBlank()) {
                        repository.saveMessage(
                            ChatMessage(
                                isFromUser = true,
                                text = turn.userText,
                                timestampMillis = System.currentTimeMillis(),
                                banterLevel = level,
                                isVoiceInput = true,
                            )
                        )
                    }
                    if (turn.buddyText.isNotBlank()) {
                        repository.saveMessage(
                            ChatMessage(
                                isFromUser = false,
                                text = turn.buddyText,
                                timestampMillis = System.currentTimeMillis() + 1L,
                                banterLevel = level,
                                isVoiceInput = false,
                            )
                        )
                    }
                }
            },
        )
    }

    val messages: StateFlow<List<ChatMessage>> = repository.messages.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
    )

    val preferences: StateFlow<BuddyPreferences> = repository.preferences.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = BuddyPreferences(),
    )

    private val _screenMode = MutableStateFlow(AppScreenMode.LIVE)
    val screenMode: StateFlow<AppScreenMode> = _screenMode.asStateFlow()

    val liveCallState: StateFlow<LiveCallUiState> = combine(
        liveEngine.phase,
        liveEngine.isMuted,
        liveEngine.mouthOpenness,
        liveEngine.micAmplitude,
        combine(
            liveEngine.userCaption,
            liveEngine.buddyCaption,
            liveEngine.errorMessage,
            liveEngine.usingLiveApi,
        ) { userCap, buddyCap, err, usingLive ->
            Quad(userCap, buddyCap, err, usingLive)
        },
    ) { phase, muted, mouth, mic, extra ->
        LiveCallUiState(
            phase = phase,
            isMicMuted = muted,
            mouthOpenness = mouth,
            micAmplitude = mic,
            liveUserCaption = extra.first,
            liveBuddyCaption = extra.second,
            errorMessage = extra.third,
            usingLiveApi = extra.fourth,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = LiveCallUiState(),
    )

    private val _replyState = MutableStateFlow<ReplyUiState>(ReplyUiState.Idle)
    val replyState: StateFlow<ReplyUiState> = _replyState.asStateFlow()

    private val _recordingState = MutableStateFlow<VoiceRecordingState>(VoiceRecordingState.Idle)
    val recordingState: StateFlow<VoiceRecordingState> = _recordingState.asStateFlow()

    private val _playbackState = MutableStateFlow<VoicePlaybackState>(VoicePlaybackState.Idle)
    val playbackState: StateFlow<VoicePlaybackState> = _playbackState.asStateFlow()

    private var recordingMeterJob: Job? = null
    private var playbackJob: Job? = null

    private val isBusy: Boolean
        get() = _replyState.value is ReplyUiState.Loading ||
            _replyState.value is ReplyUiState.Streaming ||
            _recordingState.value is VoiceRecordingState.Processing

    fun selectScreenMode(mode: AppScreenMode) {
        if (mode == _screenMode.value) return
        if (mode == AppScreenMode.CHAT) {
            liveEngine.stopCall()
        } else {
            stopVoicePlayback()
            cancelVoiceRecording()
        }
        _screenMode.value = mode
    }

    fun startOrRestartLiveCall() {
        stopVoicePlayback()
        cancelVoiceRecording()
        val prefs = preferences.value
        liveEngine.startCall(
            scope = viewModelScope,
            banterLevel = prefs.banterLevel,
            nickname = prefs.nickname,
            historyProvider = { repository.getMessagesSnapshot() },
        )
    }

    fun stopLiveCall() {
        liveEngine.stopCall()
    }

    fun toggleLiveMute() {
        liveEngine.setMuted(!liveEngine.isMuted.value)
    }

    fun pokeLiveHead() {
        val prefs = preferences.value
        liveEngine.triggerPokeRoast(
            scope = viewModelScope,
            banterLevel = prefs.banterLevel,
            nickname = prefs.nickname,
            historyProvider = { repository.getMessagesSnapshot() },
        )
    }

    fun sendMessage(rawText: String) {
        val text = rawText.trim()
        if (text.isEmpty() || isBusy) return

        stopVoicePlayback()
        viewModelScope.launch {
            val historyBefore = repository.getMessagesSnapshot()
            val currentPrefs = preferences.value

            repository.saveMessage(
                ChatMessage(
                    isFromUser = true,
                    text = text,
                    timestampMillis = System.currentTimeMillis(),
                    banterLevel = currentPrefs.banterLevel,
                    isVoiceInput = false,
                )
            )

            generateReply(
                historyBeforePrompt = historyBefore,
                userPrompt = text,
                prefs = currentPrefs,
            )
        }
    }

    fun sendMoodBoost() {
        val boostPrompt = "Kayfiyatim nolga tushib ketdi, oshna! Bir mazza qilib ustimdan kulib, ko'cha tilida energiyamni ko'tarib yubor!"
        sendMessage(boostPrompt)
    }

    fun startVoiceRecording() {
        if (isBusy || _recordingState.value is VoiceRecordingState.Recording) return
        stopVoicePlayback()

        val started = audioManager.startRecording()
        if (!started) {
            _replyState.value = ReplyUiState.Error(
                message = "Mikrofonni ishga tushirib bo'lmadi, qaytadan urinib ko'r!",
                failedPrompt = null,
            )
            return
        }

        val startTime = System.currentTimeMillis()
        _recordingState.value = VoiceRecordingState.Recording(elapsedMillis = 0L, amplitudeNormalized = 0f)
        recordingMeterJob?.cancel()
        recordingMeterJob = viewModelScope.launch {
            while (isActive && _recordingState.value is VoiceRecordingState.Recording) {
                val elapsed = System.currentTimeMillis() - startTime
                val amp = audioManager.readNormalizedAmplitude()
                _recordingState.value = VoiceRecordingState.Recording(
                    elapsedMillis = elapsed,
                    amplitudeNormalized = amp,
                )
                delay(80L)
            }
        }
    }

    fun cancelVoiceRecording() {
        recordingMeterJob?.cancel()
        recordingMeterJob = null
        audioManager.cancelRecording()
        _recordingState.value = VoiceRecordingState.Idle
    }

    fun stopAndSendVoiceRecording() {
        if (_recordingState.value !is VoiceRecordingState.Recording) return
        recordingMeterJob?.cancel()
        recordingMeterJob = null
        _recordingState.value = VoiceRecordingState.Processing

        viewModelScope.launch {
            val appContext = getApplication<Application>()
            val audioBytes = withContext(Dispatchers.IO) {
                audioManager.stopRecordingAndReadBytes()
            }

            if (audioBytes == null || audioBytes.isEmpty()) {
                _recordingState.value = VoiceRecordingState.Idle
                _replyState.value = ReplyUiState.Error(
                    message = appContext.getString(R.string.voice_too_short),
                    failedPrompt = null,
                )
                return@launch
            }

            val historyBefore = repository.getMessagesSnapshot()
            val currentPrefs = preferences.value
            _replyState.value = ReplyUiState.Loading

            try {
                val turnResult = repository.processVoiceTurn(
                    audioBytes = audioBytes,
                    mimeType = "audio/mp4",
                    historyMessages = historyBefore,
                    banterLevel = currentPrefs.banterLevel,
                    nickname = currentPrefs.nickname,
                )

                repository.saveMessage(
                    ChatMessage(
                        isFromUser = true,
                        text = turnResult.userTranscript,
                        timestampMillis = System.currentTimeMillis(),
                        banterLevel = currentPrefs.banterLevel,
                        isVoiceInput = true,
                    )
                )

                if (turnResult.replyText.isNotBlank()) {
                    val savedReply = ChatMessage(
                        isFromUser = false,
                        text = turnResult.replyText,
                        timestampMillis = System.currentTimeMillis() + 1L,
                        banterLevel = currentPrefs.banterLevel,
                        isVoiceInput = false,
                    )
                    val savedId = repository.saveMessage(savedReply)
                    _replyState.value = ReplyUiState.Idle
                    _recordingState.value = VoiceRecordingState.Idle

                    if (currentPrefs.autoSpeakReplies) {
                        playBuddyMessage(savedReply.copy(id = savedId))
                    }
                } else {
                    _recordingState.value = VoiceRecordingState.Idle
                    _replyState.value = ReplyUiState.Error(
                        message = appContext.getString(R.string.error_empty_reply),
                        failedPrompt = turnResult.userTranscript,
                    )
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Voice turn timed out", e)
                _recordingState.value = VoiceRecordingState.Idle
                _replyState.value = ReplyUiState.Error(
                    message = appContext.getString(R.string.error_timeout),
                    failedPrompt = null,
                )
            } catch (e: CancellationException) {
                _recordingState.value = VoiceRecordingState.Idle
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Voice turn failed: cause=${e.cause}", e)
                _recordingState.value = VoiceRecordingState.Idle
                _replyState.value = ReplyUiState.Error(
                    message = formatFriendlyError(appContext, e),
                    failedPrompt = null,
                )
            }
        }
    }

    fun togglePlayBuddyMessage(message: ChatMessage) {
        val current = _playbackState.value
        if ((current is VoicePlaybackState.Playing || current is VoicePlaybackState.Loading) &&
            (current as? VoicePlaybackState.Playing)?.messageId == message.id ||
            (current as? VoicePlaybackState.Loading)?.messageId == message.id
        ) {
            stopVoicePlayback()
            return
        }
        playBuddyMessage(message)
    }

    private fun playBuddyMessage(message: ChatMessage) {
        playbackJob?.cancel()
        audioManager.stopPlayback()
        _playbackState.value = VoicePlaybackState.Loading(message.id)

        playbackJob = viewModelScope.launch {
            try {
                val cachedFile = withContext(Dispatchers.IO) {
                    audioManager.getCachedReplyAudio(message.id)
                }
                val fileToPlay = if (cachedFile != null) {
                    cachedFile
                } else {
                    val wavBytes = try {
                        repository.synthesizeSpeechWav(
                            text = message.text,
                            banterLevel = message.banterLevel,
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Gemini TTS failed; falling back to system TTS", e)
                        null
                    }
                    if (wavBytes != null && wavBytes.size > 44) {
                        withContext(Dispatchers.IO) {
                            audioManager.saveReplyAudioToCache(message.id, wavBytes)
                        }
                    } else {
                        null
                    }
                }

                if (fileToPlay != null) {
                    _playbackState.value = VoicePlaybackState.Playing(message.id)
                    audioManager.playWavFile(
                        file = fileToPlay,
                        onCompleted = {
                            if ((_playbackState.value as? VoicePlaybackState.Playing)?.messageId == message.id) {
                                _playbackState.value = VoicePlaybackState.Idle
                            }
                        },
                        onError = {
                            fallbackToSystemTts(message)
                        },
                    )
                } else {
                    fallbackToSystemTts(message)
                }
            } catch (e: CancellationException) {
                _playbackState.value = VoicePlaybackState.Idle
                throw e
            }
        }
    }

    private fun fallbackToSystemTts(message: ChatMessage) {
        _playbackState.value = VoicePlaybackState.Playing(message.id)
        val started = audioManager.speakWithSystemTtsFallback(
            text = message.text,
            onCompleted = {
                if ((_playbackState.value as? VoicePlaybackState.Playing)?.messageId == message.id) {
                    _playbackState.value = VoicePlaybackState.Idle
                }
            },
        )
        if (!started) {
            _playbackState.value = VoicePlaybackState.Idle
        }
    }

    fun stopVoicePlayback() {
        playbackJob?.cancel()
        playbackJob = null
        audioManager.stopPlayback()
        _playbackState.value = VoicePlaybackState.Idle
    }

    fun retryFailedReply() {
        val currentError = _replyState.value as? ReplyUiState.Error ?: return
        val failedPrompt = currentError.failedPrompt ?: return
        if (isBusy) return

        viewModelScope.launch {
            val all = repository.getMessagesSnapshot()
            val historyBefore = if (all.lastOrNull()?.isFromUser == true) {
                all.dropLast(1)
            } else {
                all
            }
            generateReply(
                historyBeforePrompt = historyBefore,
                userPrompt = failedPrompt,
                prefs = preferences.value,
            )
        }
    }

    fun regenerateLastReply() {
        if (isBusy) return
        stopVoicePlayback()
        viewModelScope.launch {
            val all = repository.getMessagesSnapshot()
            val lastMessage = all.lastOrNull() ?: return@launch
            if (lastMessage.isFromUser) {
                generateReply(
                    historyBeforePrompt = all.dropLast(1),
                    userPrompt = lastMessage.text,
                    prefs = preferences.value,
                )
                return@launch
            }
            val precedingUserMessage = all.dropLast(1).lastOrNull { it.isFromUser } ?: return@launch
            val promptIndex = all.indexOfLast { it.id == precedingUserMessage.id }
            if (promptIndex < 0) return@launch

            repository.deleteMessage(lastMessage.id)
            val historyBefore = all.take(promptIndex)
            generateReply(
                historyBeforePrompt = historyBefore,
                userPrompt = precedingUserMessage.text,
                prefs = preferences.value,
            )
        }
    }

    fun clearChat() {
        if (isBusy) return
        stopVoicePlayback()
        cancelVoiceRecording()
        viewModelScope.launch {
            repository.clearChat()
            _replyState.value = ReplyUiState.Idle
        }
    }

    fun updatePreferences(
        nickname: String,
        banterLevel: BanterLevel,
        autoSpeakReplies: Boolean,
    ) {
        viewModelScope.launch {
            repository.updatePreferences(
                nickname = nickname,
                banterLevel = banterLevel,
                autoSpeakReplies = autoSpeakReplies,
            )
        }
    }

    fun selectBanterLevel(banterLevel: BanterLevel) {
        viewModelScope.launch {
            repository.updateBanterLevel(banterLevel)
        }
    }

    fun toggleAutoSpeak() {
        val next = !preferences.value.autoSpeakReplies
        if (!next) {
            stopVoicePlayback()
        }
        viewModelScope.launch {
            repository.updateAutoSpeak(next)
        }
    }

    private suspend fun generateReply(
        historyBeforePrompt: List<ChatMessage>,
        userPrompt: String,
        prefs: BuddyPreferences,
    ) {
        val appContext = getApplication<Application>()
        _replyState.value = ReplyUiState.Loading
        try {
            val fullReply = repository.streamReply(
                historyMessages = historyBeforePrompt,
                userPrompt = userPrompt,
                banterLevel = prefs.banterLevel,
                nickname = prefs.nickname,
            ) { partial ->
                _replyState.value = ReplyUiState.Streaming(partial)
            }

            if (fullReply.isNotBlank()) {
                val replyMsg = ChatMessage(
                    isFromUser = false,
                    text = fullReply.trim(),
                    timestampMillis = System.currentTimeMillis(),
                    banterLevel = prefs.banterLevel,
                    isVoiceInput = false,
                )
                val savedId = repository.saveMessage(replyMsg)
                _replyState.value = ReplyUiState.Idle

                if (prefs.autoSpeakReplies) {
                    playBuddyMessage(replyMsg.copy(id = savedId))
                }
            } else {
                _replyState.value = ReplyUiState.Error(
                    message = appContext.getString(R.string.error_empty_reply),
                    failedPrompt = userPrompt,
                )
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "AI reply timed out after fallback attempt", e)
            _replyState.value = ReplyUiState.Error(
                message = appContext.getString(R.string.error_timeout),
                failedPrompt = userPrompt,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "AI reply failed: cause=${e.cause}", e)
            _replyState.value = ReplyUiState.Error(
                message = formatFriendlyError(appContext, e),
                failedPrompt = userPrompt,
            )
        }
    }

    private fun formatFriendlyError(context: Application, e: Exception): String {
        if (e.cause is IOException) {
            return context.getString(R.string.error_network)
        }
        val causeMsg = e.cause?.message?.takeIf { it.isNotBlank() }
        val baseMsg = e.localizedMessage?.takeIf { it.isNotBlank() } ?: "Xatolik yuz berdi."
        val diag = AppCheckDiagnostics.statusDetail?.takeIf {
            "app check" in baseMsg.lowercase() || "403" in baseMsg
        }
        return buildString {
            append(baseMsg)
            if (causeMsg != null && causeMsg != baseMsg) {
                append(" (").append(causeMsg).append(')')
            }
            if (!diag.isNullOrBlank()) {
                append(" [").append(diag).append(']')
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        recordingMeterJob?.cancel()
        playbackJob?.cancel()
        liveEngine.stopCall()
        audioManager.release()
    }
}

private data class Quad<A, B, C, D>(
    val first: A,
    val second: B,
    val third: C,
    val fourth: D,
)
