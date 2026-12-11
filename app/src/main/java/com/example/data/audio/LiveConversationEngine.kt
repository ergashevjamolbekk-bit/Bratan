package com.example.data.audio

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.util.Log
import com.example.core.AppCheckDiagnostics
import com.example.data.ai.BratanAiService
import com.example.model.BanterLevel
import com.example.model.ChatMessage
import com.example.model.LiveCallPhase
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.AudioTranscriptionConfig
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.InlineData
import com.google.firebase.ai.type.InlineDataPart
import com.google.firebase.ai.type.LiveServerContent
import com.google.firebase.ai.type.LiveServerSetupComplete
import com.google.firebase.ai.type.LiveSession
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.SpeechConfig
import com.google.firebase.ai.type.TextPart
import com.google.firebase.ai.type.Voice
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.liveGenerationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

private const val TAG = "LiveConversationEngine"
private const val LIVE_MODEL_NAME = "gemini-3.1-flash-live-preview"
private const val INPUT_SAMPLE_RATE = 16_000
private const val OUTPUT_SAMPLE_RATE = 24_000

// VAD thresholds for automatic fallback loop
private const val VAD_SPEECH_RMS_THRESHOLD = 0.045f
private const val VAD_SILENCE_FINISH_MS = 950L
private const val VAD_MIN_UTTERANCE_BYTES = 16_000 // ~0.5s at 16kHz 16-bit mono

data class LiveTurnCompleted(
    val userText: String,
    val buddyText: String,
)

class LiveConversationEngine(
    private val aiService: BratanAiService,
    private val onTurnCompleted: (LiveTurnCompleted) -> Unit,
) {
    private val _phase = MutableStateFlow(LiveCallPhase.IDLE)
    val phase: StateFlow<LiveCallPhase> = _phase.asStateFlow()

    private val _mouthOpenness = MutableStateFlow(0f)
    val mouthOpenness: StateFlow<Float> = _mouthOpenness.asStateFlow()

    private val _micAmplitude = MutableStateFlow(0f)
    val micAmplitude: StateFlow<Float> = _micAmplitude.asStateFlow()

    private val _userCaption = MutableStateFlow("")
    val userCaption: StateFlow<String> = _userCaption.asStateFlow()

    private val _buddyCaption = MutableStateFlow("")
    val buddyCaption: StateFlow<String> = _buddyCaption.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _isMuted = MutableStateFlow(false)
    val isMuted: StateFlow<Boolean> = _isMuted.asStateFlow()

    private val _usingLiveApi = MutableStateFlow(true)
    val usingLiveApi: StateFlow<Boolean> = _usingLiveApi.asStateFlow()

    private var sessionJob: Job? = null
    @OptIn(PublicPreviewAPI::class)
    private var liveSession: LiveSession? = null
    private val audioTrackLock = Any()
    private var audioTrack: AudioTrack? = null
    private var audioRecord: AudioRecord? = null

    fun setMuted(muted: Boolean) {
        _isMuted.value = muted
        if (muted) {
            _micAmplitude.value = 0f
        }
    }

    @OptIn(PublicPreviewAPI::class)
    fun startCall(
        scope: CoroutineScope,
        banterLevel: BanterLevel,
        nickname: String,
        historyProvider: suspend () -> List<ChatMessage>,
    ) {
        stopCall()
        _errorMessage.value = null
        _userCaption.value = ""
        _buddyCaption.value = ""
        _phase.value = LiveCallPhase.CONNECTING

        sessionJob = scope.launch(Dispatchers.IO) {
            try {
                runLiveApiSession(
                    scope = this,
                    banterLevel = banterLevel,
                    nickname = nickname,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = e.message.orEmpty().lowercase()
                if ("app check" in msg || "403" in msg || "401" in msg) {
                    Log.e(TAG, "Live API auth/AppCheck error", e)
                    val detail = AppCheckDiagnostics.statusDetail
                    val base = e.localizedMessage ?: "App Check yoki ruxsat xatoligi."
                    _errorMessage.value = if (!detail.isNullOrBlank()) "$base ($detail)" else base
                    _phase.value = LiveCallPhase.ERROR
                    return@launch
                }
                Log.w(TAG, "Gemini Live API unavailable (${e.message}); switching to Auto-VAD live loop", e)
                _usingLiveApi.value = false
                try {
                    runVadFallbackLoop(
                        banterLevel = banterLevel,
                        nickname = nickname,
                        historyProvider = historyProvider,
                    )
                } catch (c: CancellationException) {
                    throw c
                } catch (vadEx: Exception) {
                    Log.e(TAG, "Auto-VAD live loop failed", vadEx)
                    _errorMessage.value = vadEx.localizedMessage ?: "Jonli suhbatda xatolik yuz berdi."
                    _phase.value = LiveCallPhase.ERROR
                }
            } finally {
                cleanupAudioHardware()
            }
        }
    }

    @OptIn(PublicPreviewAPI::class)
    fun triggerPokeRoast(
        scope: CoroutineScope,
        banterLevel: BanterLevel,
        nickname: String,
        historyProvider: suspend () -> List<ChatMessage>,
    ) {
        val activeSession = liveSession
        if (activeSession != null && _usingLiveApi.value && _phase.value != LiveCallPhase.IDLE) {
            scope.launch(Dispatchers.IO) {
                try {
                    _phase.value = LiveCallPhase.THINKING
                    activeSession.send("Menga hoziroq bir zo'r ko'cha hazili yoki podkol aytib kayfiyatimni ko'tar!")
                } catch (e: Exception) {
                    Log.w(TAG, "Failed sending poke to LiveSession", e)
                }
            }
            return
        }

        // If call isn't running or using VAD mode, perform an instant spoken roast with lip-sync!
        if (_phase.value == LiveCallPhase.IDLE || _phase.value == LiveCallPhase.ERROR) {
            stopCall()
            sessionJob = scope.launch(Dispatchers.IO) {
                try {
                    _errorMessage.value = null
                    _phase.value = LiveCallPhase.THINKING
                    val history = historyProvider()
                    val replyBuffer = StringBuilder()
                    val prompt = "Oshna, barmoq bilan boshingni bosib qo'ydim — hozirning o'zida bitta qisqa, kulgili ko'cha podkoli bilan kayfiyatimni ko'tar!"
                    val reply = aiService.streamChatReply(
                        historyMessages = history,
                        userMessage = prompt,
                        banterLevel = banterLevel,
                        nickname = nickname,
                    ) { partial ->
                        replyBuffer.clear()
                        replyBuffer.append(partial)
                        _buddyCaption.value = partial
                    }
                    if (reply.isNotBlank()) {
                        _buddyCaption.value = reply
                        onTurnCompleted(LiveTurnCompleted(userText = "👆 Podkol so'radi", buddyText = reply))
                        speakReplyWithLipSync(reply, banterLevel)
                    }
                } catch (c: CancellationException) {
                    throw c
                } catch (e: Exception) {
                    Log.e(TAG, "Poke roast failed", e)
                    _errorMessage.value = e.localizedMessage ?: "Xatolik yuz berdi."
                    _phase.value = LiveCallPhase.ERROR
                } finally {
                    _mouthOpenness.value = 0f
                    if (_phase.value != LiveCallPhase.ERROR) {
                        _phase.value = LiveCallPhase.IDLE
                    }
                    cleanupAudioHardware()
                }
            }
        }
    }

    @OptIn(PublicPreviewAPI::class)
    fun stopCall() {
        try {
            liveSession?.stopReceiving()
        } catch (_: Exception) {
        }
        sessionJob?.cancel()
        sessionJob = null
        cleanupAudioHardware()
        _mouthOpenness.value = 0f
        _micAmplitude.value = 0f
        _phase.value = LiveCallPhase.IDLE
    }

    @OptIn(PublicPreviewAPI::class)
    private suspend fun runLiveApiSession(
        scope: CoroutineScope,
        banterLevel: BanterLevel,
        nickname: String,
    ) {
        _usingLiveApi.value = true
        val liveSystemInstruction = buildLiveSystemInstruction(banterLevel = banterLevel, nickname = nickname)

        val liveModel = Firebase.ai(backend = GenerativeBackend.googleAI()).liveModel(
            modelName = LIVE_MODEL_NAME,
            generationConfig = liveGenerationConfig {
                temperature = 0.9f
                responseModality = ResponseModality.AUDIO
                speechConfig = SpeechConfig(voice = Voice("Achird"))
                inputAudioTranscription = AudioTranscriptionConfig()
                outputAudioTranscription = AudioTranscriptionConfig()
            },
            systemInstruction = content { text(liveSystemInstruction) },
        )

        val session = liveModel.connect()
        liveSession = session
        initAudioTrack()
        _phase.value = LiveCallPhase.LISTENING

        // Send initial warm/sassy greeting prompt so Bratan speaks right as the call connects!
        session.send("Alo oshna! Qani, o'zbekcha ko'cha uslubida salomlashib bir qisqa hazil bilan boshlab yubor!")

        val micJob = scope.launch(Dispatchers.IO) {
            streamMicToLiveSession(session)
        }

        val inputTranscriptBuf = StringBuilder()
        val outputTranscriptBuf = StringBuilder()

        try {
            session.receive().collect { message ->
                when (message) {
                    is LiveServerSetupComplete -> {
                        Log.d(TAG, "Gemini Live session setup complete")
                    }

                    is LiveServerContent -> {
                        if (message.interrupted) {
                            flushAudioTrackForBargeIn()
                            _mouthOpenness.value = 0f
                            _phase.value = LiveCallPhase.LISTENING
                        }

                        val inputText = message.inputTranscription?.text?.trim()
                        if (!inputText.isNullOrEmpty()) {
                            if (inputTranscriptBuf.isNotEmpty() && !inputTranscriptBuf.endsWith(" ")) {
                                inputTranscriptBuf.append(' ')
                            }
                            inputTranscriptBuf.append(inputText)
                            _userCaption.value = inputTranscriptBuf.toString().trim()
                        }

                        val outputText = message.outputTranscription?.text
                        if (!outputText.isNullOrEmpty()) {
                            outputTranscriptBuf.append(outputText)
                            _buddyCaption.value = outputTranscriptBuf.toString().trim()
                        }

                        val parts = message.content?.parts.orEmpty()
                        var playedAudioThisChunk = false

                        if (!message.interrupted) {
                            for (part in parts) {
                                when (part) {
                                    is InlineDataPart -> {
                                        if (part.mimeType.startsWith("audio/")) {
                                            playedAudioThisChunk = true
                                            _phase.value = LiveCallPhase.SPEAKING
                                            playPcm24kChunkWithLipSync(part.inlineData)
                                        }
                                    }

                                    is TextPart -> {
                                        if (part.text.isNotBlank() && outputText.isNullOrEmpty()) {
                                            outputTranscriptBuf.append(part.text)
                                            _buddyCaption.value = outputTranscriptBuf.toString().trim()
                                        }
                                    }

                                    else -> Unit
                                }
                            }
                        }

                        if (message.turnComplete) {
                            if (!playedAudioThisChunk) {
                                delay(140L)
                            }
                            _mouthOpenness.value = 0f
                            val finalUser = inputTranscriptBuf.toString().trim()
                            val finalBuddy = outputTranscriptBuf.toString().trim()
                            if (finalUser.isNotBlank() || finalBuddy.isNotBlank()) {
                                onTurnCompleted(
                                    LiveTurnCompleted(
                                        userText = finalUser.ifBlank { "🎙️ Jonli suhbat" },
                                        buddyText = finalBuddy,
                                    )
                                )
                            }
                            inputTranscriptBuf.clear()
                            outputTranscriptBuf.clear()
                            _phase.value = LiveCallPhase.LISTENING
                        }
                    }

                    else -> Unit
                }
            }
        } finally {
            micJob.cancel()
            try {
                session.close()
            } catch (_: Exception) {
            }
            liveSession = null
        }
    }

    @SuppressLint("MissingPermission")
    @OptIn(PublicPreviewAPI::class)
    private suspend fun streamMicToLiveSession(session: LiveSession) {
        val minBuf = AudioRecord.getMinBufferSize(
            INPUT_SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(3200)

        val recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            INPUT_SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuf * 2,
        )
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            throw IllegalStateException("Mikrofon ishga tushmadi (AudioRecord uninitialized)")
        }
        audioRecord = recorder
        val aec = attachEchoCanceler(recorder.audioSessionId)
        val ns = attachNoiseSuppressor(recorder.audioSessionId)
        val chunkBytes = ByteArray(1600) // ~50ms at 16kHz 16-bit mono

        try {
            recorder.startRecording()
            while (coroutineContextIsActive() && _phase.value != LiveCallPhase.IDLE) {
                val read = recorder.read(chunkBytes, 0, chunkBytes.size)
                if (read > 0) {
                    if (_isMuted.value) {
                        _micAmplitude.value = 0f
                    } else {
                        val rms = computePcm16Rms(chunkBytes, read)
                        _micAmplitude.value = (rms * 4.5f).coerceIn(0f, 1f)
                        val payload = if (read == chunkBytes.size) chunkBytes.copyOf() else chunkBytes.copyOf(read)
                        session.sendAudioRealtime(InlineData(data = payload, mimeType = "audio/pcm"))
                    }
                }
            }
        } finally {
            try {
                aec?.release()
            } catch (_: Exception) {
            }
            try {
                ns?.release()
            } catch (_: Exception) {
            }
            try {
                recorder.stop()
            } catch (_: Exception) {
            }
            recorder.release()
            audioRecord = null
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun runVadFallbackLoop(
        banterLevel: BanterLevel,
        nickname: String,
        historyProvider: suspend () -> List<ChatMessage>,
    ) {
        initAudioTrack()

        // First greet the user live!
        _phase.value = LiveCallPhase.THINKING
        val greetHistory = historyProvider()
        val greetText = aiService.streamChatReply(
            historyMessages = greetHistory,
            userMessage = "Alo oshna! Jonli ovozli suhbatga kirdik, ko'cha tilida qisqa va hazilkash salomlashib boshla!",
            banterLevel = banterLevel,
            nickname = nickname,
        ) { partial ->
            _buddyCaption.value = partial
        }
        if (greetText.isNotBlank()) {
            _buddyCaption.value = greetText
            onTurnCompleted(LiveTurnCompleted(userText = "🎙️ Jonli suhbat boshlandi", buddyText = greetText))
            speakReplyWithLipSync(greetText, banterLevel)
        }

        val minBuf = AudioRecord.getMinBufferSize(
            INPUT_SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(3200)

        val recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            INPUT_SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuf * 2,
        )
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            throw IllegalStateException("Mikrofon ishga tushmadi (AudioRecord uninitialized)")
        }
        audioRecord = recorder
        val aec = attachEchoCanceler(recorder.audioSessionId)
        val ns = attachNoiseSuppressor(recorder.audioSessionId)
        val buffer = ByteArray(1600)
        val utteranceStream = ByteArrayOutputStream()
        var isCapturingSpeech = false
        var lastVoiceTimeMs = 0L

        try {
            recorder.startRecording()
            _phase.value = LiveCallPhase.LISTENING

            while (coroutineContextIsActive() && _phase.value != LiveCallPhase.IDLE) {
                val read = recorder.read(buffer, 0, buffer.size)
                if (read <= 0) continue

                if (_isMuted.value || _phase.value == LiveCallPhase.SPEAKING || _phase.value == LiveCallPhase.THINKING) {
                    _micAmplitude.value = 0f
                    continue
                }

                val rms = computePcm16Rms(buffer, read)
                val normAmp = (rms * 5f).coerceIn(0f, 1f)
                _micAmplitude.value = normAmp
                val now = System.currentTimeMillis()

                if (rms >= VAD_SPEECH_RMS_THRESHOLD) {
                    if (!isCapturingSpeech) {
                        isCapturingSpeech = true
                        utteranceStream.reset()
                    }
                    utteranceStream.write(buffer, 0, read)
                    lastVoiceTimeMs = now
                } else if (isCapturingSpeech) {
                    utteranceStream.write(buffer, 0, read)
                    if (now - lastVoiceTimeMs >= VAD_SILENCE_FINISH_MS) {
                        isCapturingSpeech = false
                        val pcmBytes = utteranceStream.toByteArray()
                        utteranceStream.reset()
                        _micAmplitude.value = 0f

                        if (pcmBytes.size >= VAD_MIN_UTTERANCE_BYTES) {
                            _phase.value = LiveCallPhase.THINKING
                            val wavBytes = wrapPcm16AsWav(pcmBytes, INPUT_SAMPLE_RATE)
                            val history = historyProvider()
                            val result = aiService.processVoiceTurn(
                                audioBytes = wavBytes,
                                mimeType = "audio/wav",
                                historyMessages = history,
                                banterLevel = banterLevel,
                                nickname = nickname,
                            )
                            _userCaption.value = result.userTranscript
                            if (result.replyText.isNotBlank()) {
                                _buddyCaption.value = result.replyText
                                onTurnCompleted(
                                    LiveTurnCompleted(
                                        userText = result.userTranscript,
                                        buddyText = result.replyText,
                                    )
                                )
                                speakReplyWithLipSync(result.replyText, banterLevel)
                            }
                            _phase.value = LiveCallPhase.LISTENING
                        }
                    }
                }
            }
        } finally {
            try {
                aec?.release()
            } catch (_: Exception) {
            }
            try {
                ns?.release()
            } catch (_: Exception) {
            }
            try {
                recorder.stop()
            } catch (_: Exception) {
            }
            recorder.release()
            audioRecord = null
        }
    }

    private suspend fun speakReplyWithLipSync(text: String, banterLevel: BanterLevel) {
        _phase.value = LiveCallPhase.SPEAKING
        initAudioTrack()
        val wavBytes = try {
            aiService.synthesizeSpeechWav(text = text, banterLevel = banterLevel)
        } catch (c: CancellationException) {
            throw c
        } catch (e: Exception) {
            Log.w(TAG, "Gemini TTS failed in live loop; simulating lip cadence", e)
            null
        }

        if (wavBytes != null && wavBytes.size > 44) {
            // Strip 44-byte RIFF WAV header and stream PCM chunks into AudioTrack with real RMS lip-sync
            val pcmStart = 44
            val chunkSize = 1920 // 40ms at 24kHz 16-bit mono
            var offset = pcmStart
            while (offset < wavBytes.size && coroutineContextIsActive()) {
                val len = minOf(chunkSize, wavBytes.size - offset)
                val slice = wavBytes.copyOfRange(offset, offset + len)
                playPcm24kChunkWithLipSync(slice)
                offset += len
            }
            _mouthOpenness.value = 0f
        } else {
            // Synthetic expressive lip cadence fallback if TTS audio bytes unavailable
            val steps = (text.length / 3).coerceIn(10, 45)
            for (i in 0 until steps) {
                if (!coroutineContextIsActive()) break
                val wave = if (i % 3 == 0) 0.78f else if (i % 2 == 0) 0.45f else 0.22f
                _mouthOpenness.value = wave
                delay(95L)
            }
            _mouthOpenness.value = 0f
        }
    }

    private fun initAudioTrack() {
        synchronized(audioTrackLock) {
            if (audioTrack != null) return
            val minBuf = AudioTrack.getMinBufferSize(
                OUTPUT_SAMPLE_RATE,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            ).coerceAtLeast(4800)

            // Use USAGE_MEDIA for full-range 24kHz speaker warmth instead of narrowband call DSP
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(OUTPUT_SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf * 4)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            track.play()
            audioTrack = track
        }
    }

    private fun attachEchoCanceler(audioSessionId: Int): AcousticEchoCanceler? {
        return try {
            if (AcousticEchoCanceler.isAvailable()) {
                AcousticEchoCanceler.create(audioSessionId)?.apply { enabled = true }
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun attachNoiseSuppressor(audioSessionId: Int): NoiseSuppressor? {
        return try {
            if (NoiseSuppressor.isAvailable()) {
                NoiseSuppressor.create(audioSessionId)?.apply { enabled = true }
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun flushAudioTrackForBargeIn() {
        synchronized(audioTrackLock) {
            try {
                audioTrack?.pause()
                audioTrack?.flush()
                audioTrack?.play()
            } catch (_: Exception) {
            }
        }
    }

    private fun playPcm24kChunkWithLipSync(pcmBytes: ByteArray) {
        if (pcmBytes.isEmpty()) return
        val rms = computePcm16Rms(pcmBytes, pcmBytes.size)
        val mapped = ((rms - 0.008f) * 5.6f).coerceIn(0f, 1f)
        // Smooth syllable-to-syllable transitions so mouth movement looks organic
        _mouthOpenness.value = (_mouthOpenness.value * 0.35f + mapped * 0.65f).coerceIn(0f, 1f)
        synchronized(audioTrackLock) {
            val track = audioTrack ?: return
            try {
                track.write(pcmBytes, 0, pcmBytes.size)
            } catch (_: Exception) {
            }
        }
    }

    private fun cleanupAudioHardware() {
        try {
            audioRecord?.stop()
        } catch (_: Exception) {
        }
        try {
            audioRecord?.release()
        } catch (_: Exception) {
        }
        audioRecord = null

        synchronized(audioTrackLock) {
            try {
                audioTrack?.pause()
                audioTrack?.flush()
                audioTrack?.release()
            } catch (_: Exception) {
            }
            audioTrack = null
        }
    }

    private suspend fun coroutineContextIsActive(): Boolean = currentCoroutineContext().isActive

    private fun computePcm16Rms(bytes: ByteArray, length: Int): Float {
        val sampleCount = length / 2
        if (sampleCount <= 0) return 0f
        var sumSq = 0.0
        var i = 0
        while (i + 1 < length) {
            val lo = bytes[i].toInt() and 0xFF
            val hi = bytes[i + 1].toInt()
            val sample = (hi shl 8) or lo
            val normalized = sample / 32768.0
            sumSq += normalized * normalized
            i += 2
        }
        return sqrt(sumSq / sampleCount).toFloat()
    }

    private fun wrapPcm16AsWav(pcm: ByteArray, sampleRate: Int): ByteArray {
        val totalDataLen = pcm.size + 36
        val byteRate = sampleRate * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(totalDataLen)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1)
            putShort(1)
            putInt(sampleRate)
            putInt(byteRate)
            putShort(2)
            putShort(16)
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(pcm.size)
        }.array()
        return header + pcm
    }

    private fun buildLiveSystemInstruction(banterLevel: BanterLevel, nickname: String): String {
        val nameHint = if (nickname.isNotBlank()) {
            "Call your friend \"$nickname\" or \"oshna\", \"jigar\", \"bratan\"."
        } else {
            "Call your friend \"oshna\", \"jigar\", \"bratan\"."
        }
        val levelRule = when (banterLevel) {
            BanterLevel.CHILL -> "Keep banter warm, teasing, relaxed, and genuinely supportive."
            BanterLevel.STREET -> "Speak in lively, natural Tashkent Uzbek street slang with friendly teasing (\"tormoz\", \"shumtaka\", \"kalla\", \"gazini bos\", \"bo'sh kelma\") to lift their mood."
            BanterLevel.SAVAGE -> "Go full hilarious best-friend roast mode in Uzbek street slang — tease them playfully, chuckle, then hype them up with real warmth!"
        }
        return """
            RESPOND IN UZBEK. YOU MUST RESPOND UNMISTAKABLY IN UZBEK.
            You are Oshna Bek, a real human childhood best friend talking on a casual live voice call.
            $nameHint
            $levelRule
            VOICE & HUMAN DELIVERY RULES:
            - Speak like a real human guy talking naturally, NEVER like a robotic assistant, news anchor, or textbook narrator.
            - Use natural spoken Uzbek phrasing and contractions ("qalesan o'zi", "nima qivosan", "bo'pti", "kettik", "gap yo'q") and spontaneous conversational openers ("Eee...", "Ha-a...", "Voy to'xta...", "Qara-chi...", "Yo'g'-e!").
            - Vary your rhythm and pitch naturally: pause briefly, laugh or chuckle softly when teasing, react emotionally to the user's tone.
            - Keep each turn punchy and spontaneous (1-3 short spoken sentences) so it feels like a real phone conversation.
        """.trimIndent()
    }
}
