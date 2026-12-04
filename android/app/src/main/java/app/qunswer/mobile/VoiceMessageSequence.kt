package app.qunswer.mobile

import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/** Speaks the fixed English greeting, the user's message in its detected language, then the English sign-off. */
class VoiceMessageSequence(
    private val engine: TextToSpeech,
    private val onStarted: () -> Unit,
    private val onFinished: () -> Unit,
    private val onFailure: (String) -> Unit,
    private val speechRate: Float = 1.0f
) {
    private data class Segment(val text: String, val locale: Locale)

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

        val messageLocale = if (Regex("[\\u0600-\\u06FF]").containsMatchIn(cleanMessage)) Locale("ar") else Locale.US
        segments = listOf(
            Segment("Welcome I'm $cleanName from $cleanCompany Company", Locale.US),
            Segment(cleanMessage, messageLocale),
            Segment("Bye bye.", Locale.US)
        )
        index = 0
        engine.stop()
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                mainHandler.post(onStarted)
            }
            override fun onDone(utteranceId: String?) {
                mainHandler.post { speakNext() }
            }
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
            onFailure("The ${if (segment.locale.language == "ar") "Arabic" else "English"} voice is not installed or supported on this phone.")
            return
        }
        engine.setSpeechRate(speechRate.coerceIn(0.5f, 2.0f))
        val result = engine.speak(segment.text, TextToSpeech.QUEUE_FLUSH, null, "qunswer-segment-${index}")
        if (result != TextToSpeech.SUCCESS) {
            segments = emptyList()
            onFailure("The phone's speech engine rejected the message.")
        }
    }
}
