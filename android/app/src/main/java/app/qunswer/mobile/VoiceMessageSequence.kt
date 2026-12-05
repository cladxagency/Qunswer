package app.qunswer.mobile

import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import java.util.Locale

/** Local preview only. This class does not inject audio into a cellular-call uplink. */
class VoiceMessageSequence(
    private val engine: TextToSpeech,
    private val onStarted: () -> Unit,
    private val onFinished: () -> Unit,
    private val onFailure: (String) -> Unit,
    private val speechRate: Float = 1.0f
) {
    private data class Segment(val text: String, val locale: Locale, val egyptianArabic: Boolean = false)

    private val mainHandler = Handler(Looper.getMainLooper())
    private var segments: List<Segment> = emptyList()
    private var index = 0

    fun speak(name: String, company: String, message: String) {
        val cleanName = name.trim()
        val cleanCompany = company.trim()
        val cleanMessage = message.trim()
        require(cleanName.isNotBlank()) { "Enter your name and save your profile first." }
        require(cleanCompany.isNotBlank()) { "Enter your company name and save your profile first." }
        require(cleanMessage.isNotBlank()) { "Write your voice message first." }

        val isArabic = Regex("[\u0600-\u06FF]").containsMatchIn(cleanMessage)
        segments = if (isArabic) {
            val egyptian = Locale("ar", "EG")
            listOf(
                Segment("أهلاً، معك $cleanName، من شركة $cleanCompany،", egyptian, true),
                Segment(cleanMessage, egyptian, true),
                Segment("مع السلامة.", egyptian, true)
            )
        } else {
            listOf(
                Segment("Welcome I'm $cleanName from $cleanCompany Company", Locale.US),
                Segment(cleanMessage, Locale.US),
                Segment("Bye bye.", Locale.US)
            )
        }
        index = 0
        engine.stop()
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) { mainHandler.post(onStarted) }
            override fun onDone(utteranceId: String?) { mainHandler.post { speakNext() } }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                mainHandler.post {
                    segments = emptyList()
                    onFailure("Text-to-speech failed. Check the installed voice data.")
                }
            }
            override fun onError(utteranceId: String?, errorCode: Int) {
                mainHandler.post {
                    segments = emptyList()
                    onFailure("Text-to-speech failed (code $errorCode).")
                }
            }
        })
        speakNext()
    }

    fun stop() {
        engine.stop()
        segments = emptyList()
        index = 0
    }

    private fun chooseEgyptianFemaleVoice(): Boolean {
        val available = runCatching { engine.voices.orEmpty() }.getOrDefault(emptySet())
        val egyptian = available.filter { it.locale.language.equals("ar", true) && it.locale.country.equals("EG", true) }
        val female = egyptian.firstOrNull { voice ->
            voice.name.contains("female", true) || voice.name.contains("fem", true) ||
                voice.features.any { it.contains("female", true) }
        }
        val chosen = female ?: egyptian.firstOrNull() ?: available.firstOrNull { it.locale.language.equals("ar", true) }
        if (chosen != null) {
            engine.voice = chosen
            return chosen.locale.country.equals("EG", true) && (female != null)
        }
        return false
    }

    private fun speakNext() {
        if (index >= segments.size) {
            segments = emptyList()
            onFinished()
            return
        }
        val segment = segments[index++]
        val languageStatus = engine.setLanguage(segment.locale)
        if (languageStatus == TextToSpeech.LANG_MISSING_DATA || languageStatus == TextToSpeech.LANG_NOT_SUPPORTED) {
            segments = emptyList()
            onFailure("The ${if (segment.egyptianArabic) "Arabic (Egypt)" else "English"} voice is not installed or supported on this phone.")
            return
        }
        if (segment.egyptianArabic) {
            val exactFemaleEgyptian = chooseEgyptianFemaleVoice()
            if (!exactFemaleEgyptian) {
                // Android TTS engines do not expose a portable gender guarantee. Use the best
                // available Egyptian/Arabic voice and make the limitation explicit in the UI.
            }
        }
        engine.setSpeechRate(speechRate.coerceIn(0.5f, 2.0f))
        val result = engine.speak(segment.text, TextToSpeech.QUEUE_FLUSH, null, "qunswer-segment-${index}")
        if (result != TextToSpeech.SUCCESS) {
            segments = emptyList()
            onFailure("The phone's speech engine rejected the message.")
        }
    }
}
