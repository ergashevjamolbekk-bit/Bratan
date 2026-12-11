package com.example.data.audio

import android.content.Context
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import java.io.File
import java.util.Locale
import java.util.UUID

private const val TAG = "VoiceAudioManager"

class VoiceAudioManager(private val context: Context) {

    private var recorder: MediaRecorder? = null
    private var currentRecordingFile: File? = null
    private var mediaPlayer: MediaPlayer? = null
    private var systemTts: TextToSpeech? = null
    private var isSystemTtsReady = false

    private val voiceCacheDir: File by lazy {
        File(context.cacheDir, "bratan_voice_cache").apply { mkdirs() }
    }

    init {
        initSystemTtsFallback()
    }

    private fun initSystemTtsFallback() {
        try {
            systemTts = TextToSpeech(context.applicationContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    val tts = systemTts ?: return@TextToSpeech
                    val uzLocale = Locale("uz", "UZ")
                    val result = tts.setLanguage(uzLocale)
                    if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                        tts.setLanguage(Locale.getDefault())
                    }
                    tts.setPitch(0.96f)
                    tts.setSpeechRate(1.0f)
                    isSystemTtsReady = true
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "System TTS fallback initialization skipped", e)
        }
    }

    fun startRecording(): Boolean {
        stopPlayback()
        releaseRecorder()
        return try {
            val outFile = File(voiceCacheDir, "rec_${System.currentTimeMillis()}.m4a")
            val newRecorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            newRecorder.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioEncodingBitRate(96_000)
                setAudioSamplingRate(16_000)
                setOutputFile(outFile.absolutePath)
                prepare()
                start()
            }
            recorder = newRecorder
            currentRecordingFile = outFile
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start MediaRecorder", e)
            releaseRecorder()
            false
        }
    }

    fun readNormalizedAmplitude(): Float {
        return try {
            val amp = recorder?.maxAmplitude ?: 0
            (amp / 22_000f).coerceIn(0f, 1f)
        } catch (_: Exception) {
            0f
        }
    }

    fun stopRecordingAndReadBytes(): ByteArray? {
        val file = currentRecordingFile
        return try {
            recorder?.apply {
                stop()
                reset()
                release()
            }
            recorder = null
            currentRecordingFile = null
            if (file != null && file.exists() && file.length() > 512) {
                val bytes = file.readBytes()
                file.delete()
                bytes
            } else {
                file?.delete()
                null
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed stopping recording", e)
            releaseRecorder()
            file?.delete()
            null
        }
    }

    fun cancelRecording() {
        val file = currentRecordingFile
        releaseRecorder()
        file?.delete()
    }

    private fun releaseRecorder() {
        try {
            recorder?.release()
        } catch (_: Exception) {
        }
        recorder = null
        currentRecordingFile = null
    }

    fun getCachedReplyAudio(messageId: Long): File? {
        val file = File(voiceCacheDir, "reply_$messageId.wav")
        return if (file.exists() && file.length() > 44) file else null
    }

    fun saveReplyAudioToCache(messageId: Long, wavBytes: ByteArray): File {
        val file = File(voiceCacheDir, "reply_$messageId.wav")
        file.writeBytes(wavBytes)
        return file
    }

    fun playWavFile(
        file: File,
        onCompleted: () -> Unit,
        onError: () -> Unit,
    ) {
        stopPlayback()
        try {
            val player = MediaPlayer().apply {
                setDataSource(file.absolutePath)
                setOnCompletionListener {
                    stopPlayback()
                    onCompleted()
                }
                setOnErrorListener { _, _, _ ->
                    stopPlayback()
                    onError()
                    true
                }
                prepare()
                start()
            }
            mediaPlayer = player
        } catch (e: Exception) {
            Log.e(TAG, "MediaPlayer failed playing WAV file", e)
            stopPlayback()
            onError()
        }
    }

    fun speakWithSystemTtsFallback(
        text: String,
        onCompleted: () -> Unit,
    ): Boolean {
        stopPlayback()
        val tts = systemTts
        if (tts == null || !isSystemTtsReady) {
            onCompleted()
            return false
        }
        val utteranceId = UUID.randomUUID().toString()
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) = Unit
            override fun onDone(id: String?) {
                if (id == utteranceId) onCompleted()
            }

            @Deprecated("Deprecated in Java")
            override fun onError(id: String?) {
                if (id == utteranceId) onCompleted()
            }

            override fun onError(id: String?, errorCode: Int) {
                if (id == utteranceId) onCompleted()
            }
        })
        val cleaned = text
            .replace(Regex("<[^>]+>"), " ")
            .replace(Regex("[\\p{So}\\p{Cn}]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        tts.speak(cleaned, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        return true
    }

    fun stopPlayback() {
        try {
            mediaPlayer?.apply {
                if (isPlaying) stop()
                release()
            }
        } catch (_: Exception) {
        }
        mediaPlayer = null
        try {
            systemTts?.stop()
        } catch (_: Exception) {
        }
    }

    fun release() {
        cancelRecording()
        stopPlayback()
        try {
            systemTts?.shutdown()
        } catch (_: Exception) {
        }
        systemTts = null
    }
}
