package com.kormi.assistant.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

class BanglaVoiceManager(
    private val context: Context,
    private val onListeningChanged: (Boolean, String) -> Unit,
    private val onPartialResult: (String) -> Unit,
    private val onFinalTranscript: (text: String, isUnsure: Boolean) -> Unit,
    private val onVoiceError: (String) -> Unit,
    private val onTtsFinished: () -> Unit = {}
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var speechRecognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var selectedBanglaLocale: Locale? = null
    private var isListening = false

    init {
        initTts()
    }

    private fun initTts() {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val bd = Locale("bn", "BD")
                val inLocale = Locale("bn", "IN")
                val resBd = tts?.setLanguage(bd) ?: TextToSpeech.LANG_NOT_SUPPORTED
                if (resBd >= TextToSpeech.LANG_AVAILABLE) {
                    selectedBanglaLocale = bd
                    ttsReady = true
                } else {
                    val resIn = tts?.setLanguage(inLocale) ?: TextToSpeech.LANG_NOT_SUPPORTED
                    if (resIn >= TextToSpeech.LANG_AVAILABLE) {
                        selectedBanglaLocale = inLocale
                        ttsReady = true
                    } else {
                        selectedBanglaLocale = null
                        ttsReady = false
                    }
                }
                tts?.setSpeechRate(0.95f)
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) {
                        mainHandler.post { onTtsFinished() }
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        mainHandler.post { onTtsFinished() }
                    }
                })
            } else {
                ttsReady = false
            }
        }
    }

    fun getVoiceDiagnostics(): String {
        val srAvailable = SpeechRecognizer.isRecognitionAvailable(context)
        val srText = if (srAvailable) "SpeechRecognizer (bn-BD): প্রস্তুত" else "SpeechRecognizer পাওয়া যায়নি (Google অ্যাপ আপডেট করুন)"
        val ttsText = when {
            ttsReady && selectedBanglaLocale?.country == "BD" -> "বাংলা TTS (bn-BD): প্রস্তুত"
            ttsReady -> "বাংলা TTS (bn-IN ফলব্যাক): প্রস্তুত"
            else -> "বাংলা TTS পাওয়া যায়নি — ফোনের Settings > Text-to-speech থেকে Google Speech Services ও বাংলা ভয়েস ডাউনলোড করুন"
        }
        return "$srText\n$ttsText"
    }

    fun speakBangla(text: String, utteranceId: String = "kormi_reply") {
        val clean = text.trim()
        if (clean.isEmpty()) return
        if (!ttsReady) {
            onVoiceError("বাংলা TTS ভয়েস চালু নেই। Google Speech Services থেকে বাংলা ডাউনলোড করুন।")
            onTtsFinished()
            return
        }
        tts?.speak(clean, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
    }

    fun stopSpeaking() {
        tts?.stop()
    }

    fun runVoiceTest() {
        val sample = "আসসালামু আলাইকুম! আমি কর্মী, আপনার বাংলা ভয়েস সহায়ক। এখন আমি bn-BD বাংলা শুনতে ও বলতে প্রস্তুত।"
        speakBangla(sample, "voice_test")
    }

    fun startListening() {
        mainHandler.post {
            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                onVoiceError("এই ফোনে SpeechRecognizer সার্ভিস পাওয়া যায়নি। Google অ্যাপ সক্রিয় করুন।")
                return@post
            }
            stopSpeaking()
            destroyRecognizer()

            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context.applicationContext).apply {
                setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        isListening = true
                        onListeningChanged(true, "শুনছি (বাংলা bn-BD)... কথা বলুন")
                    }

                    override fun onBeginningOfSpeech() {
                        onListeningChanged(true, "কথা ধরা হচ্ছে...")
                    }

                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}

                    override fun onEndOfSpeech() {
                        isListening = false
                        onListeningChanged(false, "কথা বোঝা হচ্ছে...")
                    }

                    override fun onError(error: Int) {
                        isListening = false
                        onListeningChanged(false, "আবার চেষ্টা করুন")
                        val msg = when (error) {
                            SpeechRecognizer.ERROR_NO_MATCH -> "স্পষ্টভাবে বুঝতে পারিনি। দয়া করে আবার বলুন।"
                            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "কোনো কথা শোনা যায়নি। মাইকে ট্যাপ করে আবার বলুন।"
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "মাইক্রোফোন অনুমতি দেওয়া নেই।"
                            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "ইন্টারনেট সংযোগ দুর্বল বা নেই (বাংলা bn-BD প্যাক অফলাইন ডাউনলোড না থাকলে ইন্টারনেট লাগে)।"
                            else -> "ভয়েস এরর কোড: $error — আবার চেষ্টা করুন।"
                        }
                        onVoiceError(msg)
                    }

                    override fun onResults(results: Bundle?) {
                        isListening = false
                        onListeningChanged(false, "সম্পন্ন")
                        val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val scores = results?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)
                        val best = matches?.firstOrNull()?.trim().orEmpty()
                        val confidence = scores?.firstOrNull() ?: 0.8f
                        val unsure = best.length < 2 || confidence in 0.01f..0.55f
                        if (best.isEmpty()) {
                            onVoiceError("ঠিক বুঝতে পারিনি। দয়া করে আবার বলুন বা লিখে দিন।")
                        } else {
                            onFinalTranscript(best, unsure)
                        }
                    }

                    override fun onPartialResults(partialResults: Bundle?) {
                        val partial = partialResults
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()
                            .orEmpty()
                        if (partial.isNotBlank()) {
                            onPartialResult(partial)
                        }
                    }

                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })
            }

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "bn-BD")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "bn-BD")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            }
            speechRecognizer?.startListening(intent)
        }
    }

    fun stopListening() {
        mainHandler.post {
            isListening = false
            speechRecognizer?.stopListening()
            onListeningChanged(false, "থামানো হয়েছে")
        }
    }

    fun isCurrentlyListening(): Boolean = isListening

    private fun destroyRecognizer() {
        try {
            speechRecognizer?.destroy()
        } catch (_: Exception) {
        }
        speechRecognizer = null
    }

    fun release() {
        stopListening()
        destroyRecognizer()
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (_: Exception) {
        }
    }
}
