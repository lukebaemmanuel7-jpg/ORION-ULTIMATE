package com.orion.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.Process
import androidx.core.app.NotificationCompat
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicBoolean

/** Reconnaissance locale : seul le texte final, jamais l'audio, peut être envoyé au serveur. */
class VoiceRecognitionService : Service() {
    inner class LocalBinder : Binder() { fun service(): VoiceRecognitionService = this@VoiceRecognitionService }
    private val binder = LocalBinder()
    private val running = AtomicBoolean(false)
    @Volatile var onTranscript: ((text: String, isFinal: Boolean) -> Unit)? = null
    @Volatile var onStatus: ((String) -> Unit)? = null
    @Volatile private var audioRecord: AudioRecord? = null
    private var worker: Thread? = null
    private var selectedLanguage = "fr"

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> stopRecognition()
            ACTION_START -> {
                selectedLanguage = intent.getStringExtra(EXTRA_LANGUAGE)?.takeIf { it == "en" } ?: "fr"
                createChannel()
                val notification = buildNotification("Reconnaissance hors ligne active · ${selectedLanguage.uppercase()}")
                if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
                else startForeground(NOTIFICATION_ID, notification)
                startRecognition()
            }
        }
        return START_NOT_STICKY
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "ORION — écoute vocale", NotificationManager.IMPORTANCE_LOW))
        }
    }

    private fun buildNotification(text: String): Notification = NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(android.R.drawable.ic_btn_speak_now)
        .setContentTitle("ORION ULTIMATE")
        .setContentText(text)
        .setOngoing(true)
        .setCategory(NotificationCompat.CATEGORY_SERVICE)
        .build()

    private fun startRecognition() {
        if (!running.compareAndSet(false, true)) return
        worker = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
            var loadedModel: Model? = null
            var localRecognizer: Recognizer? = null
            try {
                onStatus?.invoke("Chargement du modèle ${selectedLanguage.uppercase()}…")
                val modelDir = File(filesDir, "vosk/model-$selectedLanguage")
                if (!File(modelDir, "conf/model.conf").exists()) copyAssetTree("model-$selectedLanguage", modelDir)
                val model = Model(modelDir.absolutePath)
                loadedModel = model
                val recognizer = Recognizer(model, SAMPLE_RATE.toFloat())
                localRecognizer = recognizer
                val minBuffer = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                if (minBuffer <= 0) throw IllegalStateException("Configuration audio indisponible")
                val recorder = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                    maxOf(minBuffer * 2, 8192)
                )
                if (recorder.state != AudioRecord.STATE_INITIALIZED) throw IllegalStateException("Microphone non initialisé")
                audioRecord = recorder
                recorder.startRecording()
                onStatus?.invoke("Reconnaissance hors ligne ${selectedLanguage.uppercase()} prête.")
                val buffer = ByteArray(4096)
                while (running.get() && !Thread.currentThread().isInterrupted) {
                    val count = recorder.read(buffer, 0, buffer.size)
                    if (count > 0) {
                        if (recognizer.acceptWaveForm(buffer, count)) {
                            val text = JSONObject(recognizer.result).optString("text").trim()
                            if (text.isNotEmpty()) onTranscript?.invoke(text, true)
                        } else {
                            val partial = JSONObject(recognizer.partialResult).optString("partial").trim()
                            if (partial.isNotEmpty()) onTranscript?.invoke(partial, false)
                        }
                    }
                }
                val finalText = runCatching { JSONObject(recognizer.finalResult).optString("text").trim() }.getOrDefault("")
                if (finalText.isNotEmpty()) onTranscript?.invoke(finalText, true)
                runCatching { recorder.stop() }
            } catch (error: Exception) {
                onStatus?.invoke("Voix hors ligne : ${error.message ?: "erreur inconnue"}")
            } finally {
                audioRecord?.let {
                    runCatching {
                        if (it.recordingState == AudioRecord.RECORDSTATE_RECORDING) it.stop()
                        it.release()
                    }
                }
                audioRecord = null
                runCatching { localRecognizer?.close() }
                runCatching { loadedModel?.close() }
                running.set(false)
            }
        }, "ORION-Vosk-Audio").also { it.start() }
    }

    private fun copyAssetTree(assetPath: String, destination: File) {
        destination.mkdirs()
        val children = assets.list(assetPath).orEmpty()
        if (children.isEmpty()) {
            assets.open(assetPath).use { input -> FileOutputStream(destination).use { output -> input.copyTo(output) } }
            return
        }
        children.forEach { child -> copyAssetTree("$assetPath/$child", File(destination, child)) }
    }

    private fun stopRecognition() {
        running.set(false)
        runCatching { audioRecord?.stop() }
        worker?.interrupt()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        stopRecognition()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.orion.assistant.voice.START"
        const val ACTION_STOP = "com.orion.assistant.voice.STOP"
        const val EXTRA_LANGUAGE = "language"
        private const val CHANNEL_ID = "orion_voice"
        private const val NOTIFICATION_ID = 2901
        private const val SAMPLE_RATE = 16000
    }
}
