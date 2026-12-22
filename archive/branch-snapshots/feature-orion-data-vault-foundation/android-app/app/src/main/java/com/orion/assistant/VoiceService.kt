package com.orion.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.orion.assistant.core.OrionCore
import java.text.Normalizer
import java.util.Locale
import kotlin.concurrent.thread
import java.util.concurrent.atomic.AtomicBoolean

class VoiceService : Service() {
    companion object {
        const val ACTION_START = "com.orion.assistant.START"
        const val ACTION_SLEEP = "com.orion.assistant.SLEEP"
        const val ACTION_STOP = "com.orion.assistant.STOP"
        private const val CHANNEL = "orion_voice"
        private const val NOTIFICATION_ID = 801
    }
    private var recognizer: SpeechRecognizer? = null
    @Volatile private var active = false
    private var listening = false
    private var restarting = false
    private var retryCount = 0
    @Volatile private var serviceRunning = false
    private val responseInProgress = AtomicBoolean(false)
    private var usingOnDeviceRecognition = false
    private var tts: android.speech.tts.TextToSpeech? = null
    private var ttsReady = false
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private lateinit var orionCore: OrionCore

    override fun onCreate() {
        super.onCreate()
        createChannel()
        orionCore = OrionCore.get(applicationContext)
        tts = android.speech.tts.TextToSpeech(this) { result ->
            ttsReady = result == android.speech.tts.TextToSpeech.SUCCESS
            if (ttsReady) {
                tts?.language = Locale.FRENCH
                tts?.setSpeechRate(0.94f)
                tts?.setPitch(0.92f)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                startForeground(NOTIFICATION_ID, notification("Initialisation du microphone…"))
                serviceRunning = true
                active = false
                usingOnDeviceRecognition = Build.VERSION.SDK_INT >= 31 &&
                    SpeechRecognizer.isOnDeviceRecognitionAvailable(this)
                updateNotification(
                    if (usingOnDeviceRecognition) "Veille vocale hors ligne — dites « ORION, réveille-toi »"
                    else "Veille vocale via le service Android installé — dites « ORION, réveille-toi »"
                )
                startRecognition()
            }
            ACTION_SLEEP -> { active = false; updateNotification("Veille — dites « ORION, réveille-toi » pour activer") }
            ACTION_STOP -> { stopRecognition(); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
        }
        return START_NOT_STICKY
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL, "ORION — écoute vocale", NotificationManager.IMPORTANCE_LOW)
            channel.description = "Indique clairement lorsque le microphone ORION est actif"
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun notification(status: String): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        fun action(title: String, command: String, id: Int): Notification.Action {
            val i = Intent(this, VoiceService::class.java).setAction(command)
            val p = PendingIntent.getService(this, id, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            return Notification.Action.Builder(null, title, p).build()
        }
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else Notification.Builder(this)
        return builder.setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("ORION — assistant vocal").setContentText(status)
            .setContentIntent(open).setOngoing(true)
            .addAction(action("Veille", ACTION_SLEEP, 1)).addAction(action("Arrêter", ACTION_STOP, 2))
            .build()
    }
    private fun updateNotification(text: String) {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(text))
    }

    private fun startRecognition() {
        if (listening || restarting) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            updateNotification("Aucun service de reconnaissance vocale installé.")
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        try {
            recognizer = if (usingOnDeviceRecognition && Build.VERSION.SDK_INT >= 31) {
                SpeechRecognizer.createOnDeviceSpeechRecognizer(this)
            } else {
                SpeechRecognizer.createSpeechRecognizer(this)
            }
            recognizer?.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: android.os.Bundle?) { listening = true; retryCount = 0 }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() { listening = false }
                override fun onError(error: Int) {
                    listening = false
                    if (error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ||
                        error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE) {
                        updateNotification(
                            if (usingOnDeviceRecognition) "Pack français hors ligne indisponible; installe-le dans les services vocaux Android."
                            else "Le service vocal Android ne prend pas en charge le français."
                        )
                        stopRecognition()
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    } else {
                        restartSoon()
                    }
                }
                override fun onResults(results: android.os.Bundle?) {
                    listening = false
                    val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    if (!handleSpeech(text)) restartSoon()
                }
                override fun onPartialResults(partialResults: android.os.Bundle?) {}
                override fun onEvent(eventType: Int, params: android.os.Bundle?) {}
            })
            val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fr-FR")
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            }
            recognizer?.startListening(request)
        } catch (_: Exception) { listening = false; restartSoon() }
    }

    private fun normalize(value: String): String = Normalizer.normalize(value.lowercase(Locale.FRENCH), Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "").trim()

    private fun handleSpeech(raw: String): Boolean {
        val text = normalize(raw)
        if (text.isBlank()) return false
        if (text.contains("orion veille") || text.contains("orion endors-toi") || text.contains("orion mets-toi en veille") || text == "veille") {
            active = false
            updateNotification("Veille — dites « ORION, réveille-toi » pour activer")
            return false
        }
        val wake = text.contains("orion reveille-toi") || text.contains("orion reveille toi")
        if (!active && wake) {
            active = true
            updateNotification("Actif — écoute de votre demande")
            val request = text.replace(Regex(".*?orion\\s+reveille[- ]?toi"), "").trim()
            return if (request.length >= 3) sendToOrion(request) else false
        }
        return if (active) sendToOrion(raw) else false
    }

    private fun sendToOrion(message: String): Boolean {
        if (!responseInProgress.compareAndSet(false, true)) return false
        thread(name = "orion-voice-response") {
            val reply = try {
                orionCore.respond(message)
            } catch (_: Exception) {
                "Une erreur du moteur ORION est survenue. Réessaie depuis l'application."
            } finally {
                responseInProgress.set(false)
            }
            mainHandler.post {
                if (!serviceRunning) return@post
                updateNotification("ORION : ${reply.take(100)}")
                if (ttsReady && tts != null) {
                    tts?.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {}
                        override fun onDone(utteranceId: String?) {
                            mainHandler.post { if (serviceRunning) restartSoon() }
                        }
                        override fun onError(utteranceId: String?) {
                            mainHandler.post { if (serviceRunning) restartSoon() }
                        }
                    })
                    val result = tts?.speak(
                        reply.take(1200), android.speech.tts.TextToSpeech.QUEUE_FLUSH,
                        null, "orion_reply"
                    ) ?: android.speech.tts.TextToSpeech.ERROR
                    if (result != android.speech.tts.TextToSpeech.SUCCESS && serviceRunning) restartSoon()
                } else {
                    mainHandler.postDelayed({ if (serviceRunning) restartSoon() }, 700L)
                }
            }
        }
        return true
    }

    private fun restartSoon() {
        if (restarting || !isForegroundServiceActive()) return
        restarting = true
        retryCount = (retryCount + 1).coerceAtMost(6)
        val delay = (700L shl (retryCount - 1)).coerceAtMost(30_000L)
        mainHandler.postDelayed({
            restarting = false
            if (isForegroundServiceActive()) {
                recognizer?.destroy()
                recognizer = null
                startRecognition()
            }
        }, delay)
    }

    private fun isForegroundServiceActive(): Boolean = serviceRunning
    private fun stopRecognition() {
        mainHandler.removeCallbacksAndMessages(null)
        recognizer?.cancel()
        recognizer?.destroy()
        recognizer = null
        listening = false
        restarting = false
        active = false
        serviceRunning = false
    }
    override fun onDestroy() {
        stopRecognition()
        tts?.stop()
        tts?.shutdown()
        tts = null
        ttsReady = false
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null
}
