package app.tidybox

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import java.util.Locale

internal val ENGLISH_SPEECH_LOCALE: Locale = Locale.US

/** One short, foreground dictation using Android's explicitly on-device service. */
internal class DeviceSpeech(private val context: Context) {
    private var recognizer: SpeechRecognizer? = null

    fun isAvailable(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        SpeechRecognizer.isOnDeviceRecognitionAvailable(context)

    fun start(onTranscript: (String) -> Unit, onError: (Int) -> Unit) {
        if (!isAvailable()) {
            onError(R.string.speech_unavailable)
            return
        }
        close()
        try {
            val session = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            recognizer = session
            session.setRecognitionListener(object : RecognitionListener {
                override fun onResults(results: Bundle?) {
                    if (recognizer !== session) return
                    val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()?.trim().orEmpty()
                    close()
                    if (text.isEmpty()) onError(R.string.speech_no_match) else onTranscript(text)
                }

                override fun onError(error: Int) {
                    if (recognizer !== session) return
                    close()
                    onError(when (error) {
                        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
                        SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> R.string.speech_language_unavailable
                        SpeechRecognizer.ERROR_NO_MATCH,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> R.string.speech_no_match
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> R.string.speech_permission
                        else -> R.string.speech_failed
                    })
                }

                override fun onReadyForSpeech(params: Bundle?) = Unit
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() = Unit
                override fun onPartialResults(partialResults: Bundle?) = Unit
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
            session.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, ENGLISH_SPEECH_LOCALE.toLanguageTag())
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            })
        } catch (_: RuntimeException) {
            close()
            onError(R.string.speech_failed)
        }
    }

    fun stop() {
        recognizer?.stopListening()
    }

    fun close() {
        val session = recognizer
        recognizer = null
        session?.destroy()
    }
}
