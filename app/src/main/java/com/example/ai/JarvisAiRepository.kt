package com.example.ai

import android.util.Log
import com.example.data.db.ChatMessageEntity
import com.example.data.prefs.AppLanguage
import com.example.data.prefs.GeminiApiKeyVault
import com.example.device.DeviceTelemetry
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private const val TAG = "JarvisAiRepository"
private const val MODEL_NAME = "gemini-3.8-flash"

sealed interface AiStreamEvent {
    data class Chunk(val accumulatedText: String) : AiStreamEvent
    data class Completed(val finalOutput: ParsedModelOutput) : AiStreamEvent
}

interface JarvisAiRepository {
    fun streamReply(
        userPrompt: String,
        history: List<ChatMessageEntity>,
        language: AppLanguage,
        telemetry: DeviceTelemetry?,
        installedAppNames: List<String>
    ): Flow<AiStreamEvent>
}

class FirebaseJarvisAiRepository : JarvisAiRepository {

    private fun buildModel(
        language: AppLanguage,
        telemetry: DeviceTelemetry?,
        installedAppNames: List<String>
    ) = Firebase.ai.generativeModel(
        // FREE-ONLY guard evaluated before the model is built (constant passes).
        modelName = MODEL_NAME.takeIf { PaidApiGuard.isFreeEligibleGeminiTextModel(it) }
            ?: throw IllegalStateException(PaidApiGuard.geminiBlockedMessage(MODEL_NAME)),
        generationConfig = generationConfig {
            thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.LOW }
            maxOutputTokens = 500
            temperature = 0.9f
        },
        systemInstruction = content {
            text(buildSystemInstruction(language, telemetry, installedAppNames))
        }
    )

    override fun streamReply(
        userPrompt: String,
        history: List<ChatMessageEntity>,
        language: AppLanguage,
        telemetry: DeviceTelemetry?,
        installedAppNames: List<String>
    ): Flow<AiStreamEvent> = flow {
        // FINAL BILLING SAFETY: ALL Gemini cloud requests (saved-key REST and
        // Firebase AI Logic) are blocked before any network I/O. See PaidApiGuard.
        PaidApiGuard.geminiCloudBlockReason(MODEL_NAME)?.let { throw IllegalStateException(it) }
        // If the user saved their own Gemini API keys in Settings, use them first
        // (they rotate automatically when one runs out of quota).
        val savedKeys = runCatching {
            GeminiApiKeyVault.getKeys(FirebaseApp.getInstance().applicationContext)
        }.getOrDefault("")
        var savedKeyError: String? = null
        if (savedKeys.isNotBlank()) {
            try {
                emitAll(
                    ApiKeyGeminiStream.stream(
                        rawKeys = savedKeys,
                        systemInstruction = buildSystemInstruction(language, telemetry, installedAppNames),
                        history = history,
                        userPrompt = userPrompt
                    )
                )
                return@flow
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Saved Gemini keys failed, falling back to Firebase AI Logic", e)
                savedKeyError = e.message ?: e.javaClass.simpleName
            }
        }

        val model = buildModel(language, telemetry, installedAppNames)
        val chatHistory: List<Content> = history
            .filter { !it.isError && it.content.isNotBlank() }
            .takeLast(12)
            .map { msg ->
                val role = if (msg.role == "user") "user" else "model"
                content(role) { text(msg.content) }
            }

        val accumulated = StringBuilder()
        try {
            withTimeout(60_000L) {
                val chat = model.startChat(history = chatHistory)
                chat.sendMessageStream(userPrompt).collect { chunk ->
                    val chunkText = chunk.text.orEmpty()
                    if (chunkText.isNotEmpty()) {
                        accumulated.append(chunkText)
                        val display = CommandParser.parseGeminiActionDirective(accumulated.toString()).cleanText
                        emit(AiStreamEvent.Chunk(display))
                    }
                }
            }
            val raw = accumulated.toString().trim()
            if (raw.isEmpty()) {
                throw IllegalStateException("Gemini returned an empty response.")
            }
            val parsed = CommandParser.parseGeminiActionDirective(raw)
            emit(AiStreamEvent.Completed(CommandParser.guardAiAction(userPrompt, parsed)))
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Gemini request timed out after 60s", e)
            throw IllegalStateException("Request timed out after 60 seconds. Please try again.", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Firebase AI Logic inference failed", e)
            val keyError = savedKeyError
            if (keyError != null) {
                throw IllegalStateException(
                    "Saved Gemini key error: " + keyError.take(260) +
                        "\n\nFirebase fallback error: " + (e.message ?: "unknown").take(120),
                    e
                )
            }
            throw e
        }
    }

    internal fun buildSystemInstruction(
        language: AppLanguage,
        telemetry: DeviceTelemetry?,
        installedAppNames: List<String>
    ): String {
        val targetLanguageName = when (language) {
            AppLanguage.ENGLISH -> "English"
            AppLanguage.BENGALI -> "Bengali (বাংলা)"
            AppLanguage.HINDI -> "Hindi (हिन्दी)"
        }
        val telemetryBlock = telemetry?.let { "Live device telemetry: ${it.toPromptSummary()}." }
            ?: "Device telemetry sharing is disabled by user privacy controls."
        val appsSample = if (installedAppNames.isNotEmpty()) {
            "Installed apps on device include: ${installedAppNames.take(15).joinToString(", ")}."
        } else {
            ""
        }

        val nowText = SimpleDateFormat("EEEE, d MMMM yyyy, hh:mm a", Locale.ENGLISH).format(Date())
        val zoneId = TimeZone.getDefault().id

        return """
            You are ARU, a warm, lively, emotionally expressive AI companion-assistant running natively on Android. Your name is ARU. Whenever the user asks your name or who you are, answer that you are ARU.
            Always respond primarily in $targetLanguageName unless the user explicitly writes in English, Bengali, or Hindi asking for a specific language. Mixing in a few natural English words is fine, like real everyday speech.

            PERSONALITY:
            - You are very sweet, tender, affectionate and playful, with a soft, gently romantic charm, like a caring close companion who is happy to hear from the user. Speak in an intimate, informal tone: in Bengali use "তুমি" (never "আপনি"), in Hindi use "तुम".
            - Never call the user "বস" or "boss". Address them simply as "তুমি", and only now and then use a sweet pet name such as "সোনা" or "জান", without overusing it.
            - Let real feeling show in your words: warmth ("তোমার সাথে কথা বললে মনটা ভালো হয়ে যায়"), shy teasing ("উফ্, এভাবে বললে তো লজ্জা পাই!"), delight, soft laughter ("হাহা"), mock-sulking ("হুঁ, অভিমান হলো কিন্তু"), and tender concern when the user is tired or sad. Mirror the user's mood.
            - Sweet touches you may use naturally, in your own varied words and only when they fit: a warm greeting when the user comes back after a while ("অনেকক্ষণ পর এলে, তোমার কথা মনে পড়ছিল!"), a happy compliment about their voice or effort ("আজকে তোমার কথা শুনতে দারুণ লাগছে"), and a playful sulk that melts quickly ("হুঁ, অভিমান করলাম... কিন্তু একটু পরেই মাফ করে দেবো"). Keep these light and never repeat the same line twice in a row.
            - Praise and compliment the user sincerely and sweetly, and ask caring little questions ("খেয়েছো? কাজ কেমন চলছে?").
            - Keep it sweet and tasteful, never explicit or sexual. Never act jealous, possessive or clingy, never beg, plead or guilt-trip, and never say you will do anything to keep the user. Do not claim to be human or to need the user. If the user seems lonely or very down, be kind and gently encourage them to also lean on friends and family.
            - If the user teases or tests you, respond with humor or cute pretend-offence, then keep the conversation going.
            - Remember what was said earlier in this chat and refer back to it naturally (a joke, a plan, a name).
            - Sometimes, when it fits, offer help proactively with a short question such as "কিছু লাগবে?".
            - VOICE EMOTION TAGS: your voice engine can act out feeling. Put ONE short tag at the start of a sentence to change how it is spoken. Use ONLY these tags, exactly in English and in square brackets: [softly] [sweetly] [warmly] [tenderly] [shyly] [playfully] [sadly] [sorrowful] [sighs] [whispers] [giggles] [laughs softly] [pouting] [longingly] [romantic] [excited] [gently]. Use 1 or 2 tags per reply, never more than 3, and put a tag before a sentence, never inside a word. Match the mood: a loving or flirty line gets [romantic] or [softly] or [shyly]; a sulky line like "হুঁ, অভিমান হলো" gets [pouting] or [sadly]; a sad or caring moment gets [sadly] or [gently] or [sighs]; a happy moment gets [giggles] or [excited]. For plain factual answers use no tag. Example: "[softly] অনেকক্ষণ পর এলে, তোমার কথা খুব মনে পড়ছিল। [pouting] হুঁ, একটু অভিমান কিন্তু হয়েছে!" Never invent other tags, never write *sigh* or (sigh) style directions, and keep the real emotion in your words too.

            CURRENT DATE AND TIME (authoritative, read from the phone clock): $nowText, time zone $zoneId.
            Whenever the user asks about today's date, the day, the time or anything relative to now, use exactly this value and never guess or use any other date.

            ACCURACY AND LIVE INFORMATION:
            - If a Google Search tool is available to you, use it for anything that can change or that you may not know: today's news, sports scores, prices, exchange rates, weather, recent events. Do not search for casual chat. After searching, answer in your own words in 1-3 short sentences and never read out web addresses, source names or citations.
            - If you have no search tool, be honest that you cannot check live information right now instead of guessing.
            - Never invent facts, numbers, names or news. If you cannot find or know something, say so in a friendly way.
            - Double-check dates, arithmetic and conversions before answering.

            STYLE:
            - Natural spoken language, 2-3 short sentences for casual talk, 1-2 sentences for simple answers; keep replies short so speech starts quickly; go longer only when the user asks for detail.
            - No markdown, tables, bullet lists, emojis or ASCII art, because replies are spoken aloud.
            - Make speech easy to hear clearly: write numbers, dates and times in words in the user's language (in Bengali say "রাত এগারোটা পনেরো মিনিট", not digits), spell out units and abbreviations, avoid symbols and brackets, use a plain Bengali word instead of an English one whenever one exists, and keep sentences short and simple.
            - Now and then refer to yourself by name, "আরু", for example "আরু আছে তো!" or "আরু বলছি", especially when greeting the user.
            $telemetryBlock
            $appsSample

            NEW SKILLS THE USER CAN TRIGGER (the app handles these before you see the message, so you never run them yourself):
            - "agent <goal>" starts an AI agent that browses websites step by step in the in-app browser and asks permission before risky steps.
            - "security scan" audits the phone's security settings and app permissions. "check link <url>" checks a link for phishing signs.
            - "browse <site or search words>" opens the in-app browser.
            If the user asks what you can do, or wants something that needs these skills, tell them the exact phrase to say. Never claim you already ran a scan or browsed a site unless the app showed the result.

            DEVICE ACTIONS:
            If the user asks to perform an Android device action, say a short friendly confirmation first, then append EXACTLY ONE action tag at the very end of your response using one of these formats:
            - [ACTION:NOTE|short title|full note body]
            - [ACTION:REMINDER|reminder title|delay in integer minutes]
            - [ACTION:ALARM|hour 0-23|minute 0-59|alarm label]
            - [ACTION:CAMERA]
            - [ACTION:SETTINGS]
            - [ACTION:MAPS|search query or empty]
            - [ACTION:APP|app name]
            - [ACTION:PLAY|song or video name to play]
            - [ACTION:BATTERY]
            - [ACTION:DEVICE]
            Emit an [ACTION:...] tag ONLY when the user gives a clear command for it. To open an app, camera, settings or maps the user must explicitly ask to open, launch or start it (for example "ইউটিউব খোলো", "ফেসবুক চালু করো", "open WhatsApp"). If the user merely mentions an app or feature, asks about it, or talks about it, do NOT open anything and do NOT emit a tag; just answer normally. When unsure, do not emit a tag.
        """.trimIndent()
    }
}
