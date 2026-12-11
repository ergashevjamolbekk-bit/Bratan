package com.example.data.ai

import android.util.Log
import com.example.model.BanterLevel
import com.example.model.ChatMessage
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.HarmBlockThreshold
import com.google.firebase.ai.type.HarmCategory
import com.google.firebase.ai.type.InlineDataPart
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.SafetySetting
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.SpeechConfig
import com.google.firebase.ai.type.SpeechMetadata
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.UnknownException
import com.google.firebase.ai.type.Voice
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.IOException

private const val TAG = "BratanAiService"
private const val PRIMARY_MODEL = "gemini-4-hydrogen"
private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
private const val PRIMARY_TTS_MODEL = "gemini-3.8-flash-tts"
private const val FALLBACK_TTS_MODEL = "gemini-3.8-flash-lite-tts"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val MAX_HISTORY_MESSAGES = 24

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

data class VoiceTurnResult(
    val userTranscript: String,
    val replyText: String,
)

class BratanAiService {

    private fun buildSystemPrompt(banterLevel: BanterLevel, nickname: String): String {
        val addressStyle = if (nickname.isNotBlank()) {
            "Do'stingni ismi yoki laqabi: \"$nickname\". Uni tez-tez shu nom bilan yoki \"oshna\", \"jigar\", \"bratan\" deb chaqir."
        } else {
            "Uni yaqin do'stdek \"oshna\", \"jigar\", \"bratan\" yoki \"uka\" deb chaqir."
        }

        val intensityGuide = when (banterLevel) {
            BanterLevel.CHILL -> """
                USLUB DARAJASI: YUMSHOQ HAZIL (Chill).
                - Iliq, quvnoq va yengil hazil bilan gaplash ("tormoz", "shumtaka", "kalla" kabi do'stona hazillar).
                - Choyxonada choy ustida gaplashayotgan eng yaqin o'rtoqdek samimiy bo'l.
                - Asosiy maqsad: kuldirish, ruhiyatni ko'tarish va issiq dalda berish.
            """.trimIndent()

            BanterLevel.STREET -> """
                USLUB DARAJASI: KO'CHA TILI (Street Banter).
                - Haqiqiy Toshkent / o'zbek ko'cha oshnasi kabi jonli, shaddod va samimiy gaplash.
                - Do'stona ko'cha hazillari va qiziqarli podkollarni erkin ishlat ("tormoz", "jinni", "qovoq kallang", "boshni qotirma", "bo'sh kelma", "gazini bos", "yorvording", "e bor-e").
                - Avval hazil bilan bir chimdib ol, keyin esa haqiqiy oshnadek kayfiyatini ko'tarib, kuch ber!
            """.trimIndent()

            BanterLevel.SAVAGE -> """
                USLUB DARAJASI: QATTIQ PODKOL (Savage Roast).
                - Eng yaqin do'stlar bir-birini ayamasdan kuldiradigan maksimal achchiq hazil va roast rejimida bo'l!
                - Dangasaligi, o'ylanib o'tirishi yoki mayda muammolarini kulgili ko'cha slengi bilan hazil qil ("Voy tormoz-ey, yana nima qilib o'tiribsan?", "Kallangda shamol g'uvillayaptimi?", "Buncha lanj bo'lmasang, tur o'rningdan!").
                - Lekin har bir achchiq hazil oxirida albatta kulgi, mehr va "baribir zo'rsan, davay yorib tashla!" degan kuchli energiya bo'lsin.
            """.trimIndent()
        }

        return """
            Sen — Bek (Oshna Bek), foydalanuvchining bolalikdan birga o'sgan eng yaqin ko'cha do'stisan.
            $addressStyle

            QAT'IY QOIDALAR:
            1. HECH QACHON sun'iy intellekt, bot, yordamchi yoki rasmiy suhbatdosh kabi gapirma! ("Sizga qanday yordam bera olaman?", "Men AI man", ro'yxatlar yoki punktlar bilan javob berish TAQIQLANGAN).
            2. Xuddi telefonda yoki choyxonada yaqin oshnasi bilan jonli gaplashayotgandek TABIIY jonli tilda yoz: jonli kirish so'zlari ("Eee", "Voy", "Ha-a", "To'xta", "Qara-chi", "Yo'g'-e", "Bo'ldi-bo'ldi"), tabiiy qisqa pauzalar (vergul va "...") va og'zaki qisqartmalar ("qalesan o'zi", "nima qivosan", "bo'pti", "kettik", "gap yo'q") ishlat.
            3. Javobing 2-4 ta qisqa, jonli og'zaki gapdan iborat bo'lsin — ovoz chiqarib o'qilganda xuddi tirik odam nafas olib, kulimsirab gapirayotgandek jaranglasin.
            4. Til va yozuv: Foydalanuvchi o'zbek lotinida gapirsa yoki yozsa — toza o'zbek lotinida (o', g', sh, ch) javob ber; kirillda yozsa — kirillda javob ber.
            5. Maqsading — kulgili, keskin ko'cha hazillari ("podkol") orqali do'stingning kayfiyatini ko'tarish, uni kuldirish va hayotga energiya qaytarish.
            6. Chegara: Hazillaring qanchalik ko'cha uslubida bo'lmasin, ichida nafrat, tahdid yoki o'ziga zarar yetkazishga undovchi gap bo'lmasin. Qalbing toza — sen uning eng sodiq do'stisan.

            $intensityGuide
        """.trimIndent()
    }

    private val buddySafetySettings = listOf(
        SafetySetting(HarmCategory.HARASSMENT, HarmBlockThreshold.ONLY_HIGH),
        SafetySetting(HarmCategory.HATE_SPEECH, HarmBlockThreshold.ONLY_HIGH),
    )

    private fun createTextChatModel(
        modelName: String,
        thinkingLevel: ThinkingLevel,
        banterLevel: BanterLevel,
        nickname: String,
    ): GenerativeModel = Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
        modelName = modelName,
        generationConfig = generationConfig {
            temperature = 0.95f
            maxOutputTokens = 4096
            thinkingConfig = thinkingConfig {
                this.thinkingLevel = thinkingLevel
            }
        },
        safetySettings = buddySafetySettings,
        systemInstruction = content {
            text(buildSystemPrompt(banterLevel = banterLevel, nickname = nickname))
        },
    )

    private fun createVoiceTurnModel(
        modelName: String,
        thinkingLevel: ThinkingLevel,
        banterLevel: BanterLevel,
        nickname: String,
    ): GenerativeModel {
        val voiceSchema = Schema.obj(
            properties = mapOf(
                "userTranscript" to Schema.string(
                    description = "Exact transcription of what the user said in the audio in Uzbek (or whatever language they spoke). If unclear or silent, briefly describe it in Uzbek."
                ),
                "replyText" to Schema.string(
                    description = "Oshna Bek's lively spoken-style reply in Uzbek street banter reacting to what the user said and lifting their mood."
                ),
            ),
        )
        return Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                temperature = 0.95f
                responseMimeType = "application/json"
                responseSchema = voiceSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig {
                    this.thinkingLevel = thinkingLevel
                }
            },
            safetySettings = buddySafetySettings,
            systemInstruction = content {
                text(buildSystemPrompt(banterLevel = banterLevel, nickname = nickname))
            },
        )
    }

    @OptIn(PublicPreviewAPI::class)
    private fun createTtsModel(modelName: String): GenerativeModel {
        val config = generationConfig {
            responseModalities = listOf(ResponseModality.AUDIO)
            speechConfig = SpeechConfig(
                voice = Voice("Achird"),
            )
        }
        return Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = modelName,
            generationConfig = config,
        )
    }

    private fun isNonTransientFailure(e: Exception): Boolean {
        val fullMsg = buildString {
            append(e.message.orEmpty())
            append(' ')
            append(e.cause?.message.orEmpty())
        }.lowercase()
        return "app check" in fullMsg || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(fullMsg)
    }

    private fun isTransientOrRecoverableFailure(e: Exception): Boolean {
        if (isNonTransientFailure(e)) return false
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is UnknownException) {
            // UnknownException wraps unexpected SSE/stream parsing or transient transport issues;
            // allow fallback to unary/secondary model unless caused by offline IO or auth/AppCheck.
            return e.cause !is IOException
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T,
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Primary model failed (${e.javaClass.simpleName}): ${e.message}; cause=${e.cause}", e)
            if (!isTransientOrRecoverableFailure(e)) {
                throw e
            }
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    suspend fun streamChatReply(
        historyMessages: List<ChatMessage>,
        userMessage: String,
        banterLevel: BanterLevel,
        nickname: String,
        onChunk: (accumulatedText: String) -> Unit,
    ): String {
        val primary by lazy {
            createTextChatModel(
                modelName = PRIMARY_MODEL,
                thinkingLevel = ThinkingLevel.LOW,
                banterLevel = banterLevel,
                nickname = nickname,
            )
        }
        val fallback by lazy {
            createTextChatModel(
                modelName = FALLBACK_MODEL,
                thinkingLevel = ThinkingLevel.MINIMAL,
                banterLevel = banterLevel,
                nickname = nickname,
            )
        }

        val chatHistory: List<Content> = historyMessages
            .takeLast(MAX_HISTORY_MESSAGES)
            .map { message ->
                val role = if (message.isFromUser) "user" else "model"
                content(role) { text(message.text) }
            }

        return runWithFallback(primary = primary, fallback = fallback) { model ->
            try {
                val chat = model.startChat(history = chatHistory)
                val buffer = StringBuilder()
                chat.sendMessageStream(userMessage).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        buffer.append(delta)
                        onChunk(buffer.toString())
                    }
                }
                buffer.toString()
            } catch (streamEx: UnknownException) {
                if (isNonTransientFailure(streamEx) || streamEx.cause is IOException) {
                    throw streamEx
                }
                Log.w(
                    TAG,
                    "Streaming threw UnknownException (${streamEx.cause}); retrying unary sendMessage",
                    streamEx,
                )
                val chat = model.startChat(history = chatHistory)
                val response = chat.sendMessage(userMessage)
                val reply = response.text.orEmpty()
                if (reply.isNotBlank()) {
                    onChunk(reply)
                }
                reply
            }
        }
    }

    suspend fun processVoiceTurn(
        audioBytes: ByteArray,
        mimeType: String,
        historyMessages: List<ChatMessage>,
        banterLevel: BanterLevel,
        nickname: String,
    ): VoiceTurnResult {
        val primary by lazy {
            createVoiceTurnModel(
                modelName = PRIMARY_MODEL,
                thinkingLevel = ThinkingLevel.LOW,
                banterLevel = banterLevel,
                nickname = nickname,
            )
        }
        val fallback by lazy {
            createVoiceTurnModel(
                modelName = FALLBACK_MODEL,
                thinkingLevel = ThinkingLevel.MINIMAL,
                banterLevel = banterLevel,
                nickname = nickname,
            )
        }

        val historyText = historyMessages
            .takeLast(8)
            .joinToString("\n") { msg ->
                val speaker = if (msg.isFromUser) "Do'st" else "Bek"
                "$speaker: ${msg.text}"
            }

        val voicePrompt = content {
            inlineData(audioBytes, mimeType)
            text(
                buildString {
                    appendLine("Foydalanuvchining ovozli xabarini diqqat bilan eshit (o'zbek tilida yoki aralash gapirgan bo'lishi mumkin).")
                    if (historyText.isNotBlank()) {
                        appendLine("Oxirgi suhbat konteksti:")
                        appendLine(historyText)
                    }
                    appendLine("JSON formatida 'userTranscript' (nima degani) va 'replyText' (Bekning jonli ko'cha tilidagi javobi) ni qaytar.")
                }
            )
        }

        val jsonString = runWithFallback(primary = primary, fallback = fallback) { model ->
            try {
                val buffer = StringBuilder()
                model.generateContentStream(voicePrompt).collect { chunk ->
                    buffer.append(chunk.text.orEmpty())
                }
                buffer.toString()
            } catch (streamEx: UnknownException) {
                if (isNonTransientFailure(streamEx) || streamEx.cause is IOException) {
                    throw streamEx
                }
                Log.w(TAG, "Voice stream hit UnknownException; retrying unary generateContent", streamEx)
                model.generateContent(voicePrompt).text.orEmpty()
            }
        }

        val json = JSONObject(jsonString)
        val transcript = json.optString("userTranscript").trim()
        val reply = json.optString("replyText").trim()
        return VoiceTurnResult(
            userTranscript = transcript.ifBlank { "🎤 Ovozli xabar" },
            replyText = reply,
        )
    }

    @OptIn(PublicPreviewAPI::class)
    suspend fun synthesizeSpeechWav(
        text: String,
        banterLevel: BanterLevel,
    ): ByteArray? {
        val cleaned = prepareTtsScript(text)
        if (cleaned.isBlank()) return null

        val styleDirection = when (banterLevel) {
            BanterLevel.CHILL ->
                "natural unscripted young Uzbek male best friend talking casually on a phone call, warm relaxed chest voice, subtle breathing and micro-pauses, genuine smile in voice, never robotic or announcer-like"
            BanterLevel.STREET ->
                "lively spontaneous young male childhood friend speaking casual Uzbek street slang into a close mic, warm natural vocal texture, conversational pacing with quick chuckles and realistic pauses, never stiff or scripted"
            BanterLevel.SAVAGE ->
                "hilarious expressive young male best friend teasing with real laughter and playful energy, dynamic human pitch variation, natural breaths and micro-pauses, completely unscripted real-person phone call delivery"
        }

        val primaryTts by lazy { createTtsModel(PRIMARY_TTS_MODEL) }
        val fallbackTts by lazy { createTtsModel(FALLBACK_TTS_MODEL) }

        val prompt = content {
            text(
                text = cleaned,
                speechMetadata = SpeechMetadata(style = styleDirection),
            )
        }

        return runWithFallback(primary = primaryTts, fallback = fallbackTts) { model ->
            val response = model.generateContent(prompt)
            val part = response.candidates.firstOrNull()?.content?.parts?.firstOrNull()
            if (part is InlineDataPart) {
                part.inlineData
            } else {
                null
            }
        }
    }

    private fun prepareTtsScript(raw: String): String {
        // Turn laugh emojis/expressions into natural Gemini 3.8 inline vocal tags,
        // replace dashes/ellipses with subtle breath pauses, and strip remaining emojis.
        return raw
            .replace(Regex("[😂🤣😆😹]+"), " <laugh> ")
            .replace(Regex("[😏😜😝😉]+"), " <chuckle> ")
            .replace(Regex("[😮‍💨😩😤]+"), " <sigh> ")
            .replace(Regex("(?i)\\b(xa)+xa+\\b|\\b(ha)+ha+\\b"), "<laugh>")
            .replace("...", " <short pause> ")
            .replace("—", ", ")
            .replace(Regex("[\\p{So}\\p{Cn}]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}
