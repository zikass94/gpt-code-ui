package com.example.skydrivevoice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Loop: listen (on-device speech recognition) -> ask OpenAI for a plan ->
 * execute the plan through the accessibility service -> listen again.
 */
class VoiceController(
    private val context: Context,
    private val apiKey: String,
    private val onStatus: (String) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private val network = Executors.newSingleThreadExecutor()
    private var recognizer: SpeechRecognizer? = null
    private var running = false

    fun start() {
        running = true
        main.post {
            if (recognizer == null) {
                recognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
                    setRecognitionListener(listener)
                }
            }
            listen()
        }
    }

    fun stop() {
        running = false
        main.post {
            recognizer?.cancel()
            recognizer?.destroy()
            recognizer = null
            onStatus("Arrêté")
        }
    }

    private fun listen() {
        if (!running) return
        if (ScreenControlService.instance == null) {
            onStatus("Activez le service d'accessibilité, puis redémarrez l'écoute")
            running = false
            return
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
        }
        recognizer?.startListening(intent)
        onStatus("Je vous écoute…")
    }

    private val listener = object : RecognitionListener {
        override fun onResults(results: Bundle?) {
            val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
            if (text.isNullOrBlank()) {
                listenSoon()
            } else {
                handle(text)
            }
        }

        override fun onError(error: Int) {
            if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                onStatus("Permission micro manquante")
                running = false
            } else {
                listenSoon()
            }
        }

        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onPartialResults(partialResults: Bundle?) = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private fun listenSoon() {
        main.postDelayed({ listen() }, 300)
    }

    private fun handle(utterance: String) {
        val svc = ScreenControlService.instance
        if (svc == null) {
            onStatus("Service d'accessibilité désactivé")
            running = false
            return
        }
        onStatus("Commande: $utterance")
        val screen = svc.describeScreen()

        svc.captureScreen { bitmap ->
            network.execute {
                try {
                    val image = bitmap?.let { OpenAiClient.encodeJpeg(it) }
                    val plan = OpenAiClient(apiKey).plan(utterance, screen, image)
                    main.post { execute(plan.actions, 0, plan.reply) }
                } catch (e: Exception) {
                    main.post {
                        onStatus("Erreur: ${e.message}")
                        listenSoon()
                    }
                }
            }
        }
    }

    private fun execute(actions: List<JSONObject>, index: Int, reply: String) {
        if (!running) return
        if (index >= actions.size) {
            onStatus(if (reply.isNotBlank()) reply else "Terminé")
            listenSoon()
            return
        }
        val svc = ScreenControlService.instance
        if (svc == null) {
            onStatus("Service d'accessibilité désactivé")
            running = false
            return
        }

        val action = actions[index]
        val next = { main.postDelayed({ execute(actions, index + 1, reply) }, 500) }

        when (action.optString("type")) {
            "tap" -> {
                val ok = svc.tap(action.optInt("id", -1)) { next() }
                if (!ok) next()
            }
            "scroll" -> svc.scroll(action.optString("direction") != "up") { next() }
            "type" -> {
                svc.typeText(action.optString("text"))
                next()
            }
            "back" -> {
                svc.back()
                next()
            }
            "home" -> {
                svc.home()
                next()
            }
            "wait" -> main.postDelayed({ execute(actions, index + 1, reply) }, action.optLong("ms", 500))
            else -> next()
        }
    }
}
