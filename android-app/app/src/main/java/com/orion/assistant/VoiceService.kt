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
import com.orion.assistant.core.VoiceActivationPolicy
import java.util.Locale
import kotlin.concurrent.thread
import android.speech.tts.UtteranceProgressListener

class VoiceService : Service() {
    companion object {
        const val ACTION_START = "com.orion.assistant.START"
        const val ACTION_SLEEP = "com.orion.assistant.SLEEP"
        const val ACTION_STOP = "com.orion.assistant.STOP"
        private const val CHANNEL = "orion_voice"
        private const val NOTIFICATION_ID = 801
    }
    private var recognizer: SpeechRecognizer? = null
    private var active = false
    private val sessionTimeout = Runnable {
        if (active) {
            active = false
            updateNotification("Session vocale terminée — veille")
        }
    }
    private var listening = false
    private var restarting = false
    private var retryCount = 0
    private var serviceRunning = false
    private var tts: android.speech.tts.TextToSpeech? = null
    private var ttsReady = false
    private var responding = false
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private lateinit var orionCore: OrionCore

    override fun onCreate() {
        super.onCreate()
        createChannel()
        orionCore = OrionCore.get(applicationContext)
        tts = android.speech.tts.TextToSpeech(this) { result ->
            if (result == android.speech.tts.TextToSpeech.SUCCESS) {
                val language = tts?.setLanguage(Locale.FRENCH)
                ttsReady = language != android.speech.tts.TextToSpeech.LANG_MISSING_DATA &&
                    language != android.speech.tts.TextToSpeech.LANG_NOT_SUPPORTED
            } else ttsReady = false
        }
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) { finishResponseSpeech() }
            override fun onError(utteranceId: String?) { finishResponseSpeech() }
        })
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    setVoiceRunning(false)
                    stopSelf()
                    return START_NOT_STICKY
                }
                try {
                    startForeground(NOTIFICATION_ID, notification("Initialisation du microphone…"))
                } catch (_: SecurityException) {
                    setVoiceRunning(false)
                    stopSelf()
                    return START_NOT_STICKY
                }
                serviceRunning = true
                setVoiceRunning(true)
                active = false
                mainHandler.removeCallbacks(sessionTimeout)
                if (Build.VERSION.SDK_INT < 31 || !SpeechRecognizer.isOnDeviceRecognitionAvailable(this)) {
                    updateNotification("Reconnaissance française hors ligne indisponible. Installe le pack vocal français Android.")
                    mainHandler.postDelayed({
                        stopRecognition()
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    }, 5000L)
                    return START_NOT_STICKY
                }
                updateNotification("Veille — dites « ORION, réveille-toi » pour activer")
                startRecognition()
            }
            ACTION_SLEEP -> {
                active = false
                responding = false
                tts?.stop()
                mainHandler.removeCallbacks(sessionTimeout)
                updateNotification("Veille — dites « ORION, réveille-toi » pour activer")
                restartSoon()
            }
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
        if (!SpeechRecognizer.isRecognitionAvailable(this)) { updateNotification("Reconnaissance vocale indisponible"); return }
        try {
            recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(this)
            recognizer?.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: android.os.Bundle?) {
                    listening = true
                    updateNotification(if (active) "Actif — ORION écoute votre demande" else "Veille — dites « ORION, réveille-toi »")
                }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() { listening = false }
                override fun onError(error: Int) {
                    if (!serviceRunning) return
                    listening = false
                    if (error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ||
                        error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE) {
                        updateNotification("Reconnaissance française hors ligne indisponible sur cet appareil")
                        stopRecognition()
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    } else {
                        restartSoon()
                    }
                }
                override fun onResults(results: android.os.Bundle?) {
                    if (!serviceRunning) return
                    listening = false
                    val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    if (text.isNotBlank()) retryCount = 0
                    handleSpeech(text)
                    if (!responding) restartSoon()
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

    private fun handleSpeech(raw: String) {
        val decision = VoiceActivationPolicy.evaluate(
            raw,
            if (active) VoiceActivationPolicy.State.ACTIVE else VoiceActivationPolicy.State.STANDBY
        )
        when (decision.event) {
            VoiceActivationPolicy.Event.SLEEP -> {
                active = false
                mainHandler.removeCallbacks(sessionTimeout)
                updateNotification("Veille — dites « ORION, réveille-toi » pour activer")
            }
            VoiceActivationPolicy.Event.WAKE -> {
                active = true
                renewSessionTimeout()
                updateNotification("Actif — écoute de votre demande")
                if (decision.command.length >= 3) sendToOrion(decision.command)
            }
            VoiceActivationPolicy.Event.NONE -> {
                if (active && raw.isNotBlank()) {
                    renewSessionTimeout()
                    sendToOrion(raw)
                }
            }
        }
    }

    private fun renewSessionTimeout() {
        mainHandler.removeCallbacks(sessionTimeout)
        mainHandler.postDelayed(sessionTimeout, 60_000L)
    }

    private fun sendToOrion(message: String) {
        if (responding || message.isBlank()) return
        responding = true
        thread {
            val reply = try {
                orionCore.respond(message)
            } catch (_: Exception) {
                "Une erreur du moteur ORION est survenue. Réessaie depuis l'application."
            }
            mainHandler.post {
                if (!active) {
                    finishResponseSpeech()
                    return@post
                }
                updateNotification("ORION : ${reply.take(100)}")
                if (ttsReady && tts != null) {
                    val result = tts?.speak(
                        reply.take(1200),
                        android.speech.tts.TextToSpeech.QUEUE_FLUSH,
                        null,
                        "orion_reply"
                    )
                    if (result == android.speech.tts.TextToSpeech.ERROR) finishResponseSpeech()
                } else {
                    finishResponseSpeech()
                }
            }
        }
    }

    private fun finishResponseSpeech() {
        mainHandler.post {
            if (!responding) return@post
            responding = false
            if (isForegroundServiceActive()) restartSoon()
        }
    }

    private fun restartSoon() {
        if (restarting || responding || !isForegroundServiceActive()) return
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

    private fun setVoiceRunning(running: Boolean) {
        getSharedPreferences("orion_hud", MODE_PRIVATE)
            .edit().putBoolean("voice_service_running", running).apply()
    }
    private fun stopRecognition() {
        mainHandler.removeCallbacksAndMessages(null)
        recognizer?.cancel()
        recognizer?.destroy()
        recognizer = null
        listening = false
        restarting = false
        active = false
        responding = false
        mainHandler.removeCallbacks(sessionTimeout)
        serviceRunning = false
        setVoiceRunning(false)
    }
    override fun onDestroy() {
        stopRecognition()
        tts?.stop()
        tts?.shutdown()
        tts = null
        ttsReady = false
        responding = false
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null
}
