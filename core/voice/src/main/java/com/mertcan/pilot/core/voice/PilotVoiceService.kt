package com.mertcan.pilot.core.voice

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.util.Locale

/**
 * Offline Turkish wake-word and command listener backed by Vosk.
 *
 * The microphone service is started only after an explicit user action in the app.
 * Android may stop it when microphone permissions or foreground-service eligibility change.
 */
class PilotVoiceService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile private var pilotAwake = false
    @Volatile private var speaking = false
    @Volatile private var stopRequested = false
    @Volatile private var listenerStarted = false

    private var audioRecord: AudioRecord? = null
    private var voskModel: Model? = null
    private var recognizer: Recognizer? = null
    private var textToSpeech: TextToSpeech? = null
    private var ttsReady = false

    override fun onBind(intent: Intent?): IBinder? = null

    private val speakReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == ACTION_SPEAK_TEXT) {
                speak(intent.getStringExtra(EXTRA_SPEAK_TEXT).orEmpty())
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        initializeTextToSpeech()
        ContextCompat.registerReceiver(
            this,
            speakReceiver,
            IntentFilter(ACTION_SPEAK_TEXT),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startAsForeground()
        getSharedPreferences(VOICE_STATE_PREFS, MODE_PRIVATE).edit()
            .putBoolean(KEY_VOICE_ACTIVE, true)
            .apply()
        if (intent?.action == ACTION_SPEAK_TEXT) {
            speak(intent.getStringExtra(EXTRA_SPEAK_TEXT).orEmpty())
            return START_STICKY
        }
        stopRequested = false
        if (!listenerStarted) {
            listenerStarted = true
            serviceScope.launch { runOfflineListener() }
        }
        return START_STICKY
    }

    private fun startAsForeground() {
        createNotificationChannel()
        val notification = buildNotification("Türkçe çevrimdışı model bekleniyor")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun initializeTextToSpeech() {
        if (textToSpeech != null) return
        textToSpeech = TextToSpeech(applicationContext) { status ->
            ttsReady = status == TextToSpeech.SUCCESS
            if (ttsReady) {
                textToSpeech?.language = Locale.forLanguageTag("tr-TR")
                textToSpeech?.setOnUtteranceProgressListener(
                    object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) = Unit

                        override fun onDone(utteranceId: String?) {
                            mainHandler.post { speaking = false }
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            mainHandler.post { speaking = false }
                        }
                    }
                )
            }
        }
    }

    private suspend fun runOfflineListener() {
        while (serviceScope.isActive && !stopRequested) {
            val modelDirectory = File(
                filesDir,
                "pilot-models/stt/vosk-model-small-tr-0.3"
            )

            if (!isVoskModelReady(modelDirectory)) {
                updateNotification("Türkçe ses modeli Wi-Fi üzerinden indiriliyor")
                delay(MODEL_RETRY_DELAY_MS)
                continue
            }

            try {
                voskModel = Model(modelDirectory.absolutePath)
                recognizer = Recognizer(voskModel, SAMPLE_RATE.toFloat()).apply {
                    setMaxAlternatives(1)
                }
                captureLoop()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                updateNotification("Çevrimdışı ses motoru başlatılamadı: ${error.message ?: "hata"}")
                delay(RESTART_DELAY_MS)
            } finally {
                releaseCapture()
                runCatching { recognizer?.close() }
                recognizer = null
                runCatching { voskModel?.close() }
                voskModel = null
            }

            if (!stopRequested) delay(RESTART_DELAY_MS)
        }
    }

    private suspend fun captureLoop() {
        val minBufferSize = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBufferSize <= 0) {
            throw IllegalStateException("Bu cihaz 16 kHz mono mikrofon akışını desteklemiyor.")
        }

        val bufferSize = maxOf(minBufferSize * 2, SAMPLE_RATE)
        val recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            bufferSize
        )

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            throw IllegalStateException("Mikrofon başlatılamadı.")
        }

        audioRecord = recorder
        recorder.startRecording()
        updateNotification("Türkçe çevrimdışı dinliyor • “Hey Pilot”")

        val audioBuffer = ShortArray(4096)
        while (serviceScope.isActive && !stopRequested && recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
            if (speaking) {
                val discarded = recorder.read(audioBuffer, 0, audioBuffer.size)
                if (discarded > 0) runCatching { recognizer?.reset() }
                continue
            }

            val count = recorder.read(audioBuffer, 0, audioBuffer.size)
            if (count > 0) {
                val activeRecognizer = recognizer ?: break
                if (activeRecognizer.acceptWaveForm(audioBuffer, count)) {
                    val finalText = runCatching {
                        JSONObject(activeRecognizer.result).optString("text")
                    }.getOrDefault("")
                    if (finalText.isNotBlank()) processTranscript(finalText)
                }
            } else if (count < 0) {
                throw IllegalStateException("Mikrofon akışı kesildi: $count")
            }
        }
    }

    private fun processTranscript(transcript: String) {
        val normalized = normalize(transcript)

        if (normalized.contains("pilot tamamen kapan") ||
            normalized.contains("pilot tamamen kapat") ||
            normalized.contains("pilot dinlemeyi birak")
        ) {
            closePilotCompletely()
            return
        }

        if (normalized.contains("pilot kapan") || normalized.contains("pilot kapat")) {
            closePilotSession()
            return
        }

        val wakeIndex = normalized.indexOf("hey pilot")
        if (!pilotAwake && wakeIndex >= 0) {
            pilotAwake = true
            updateNotification("Pilot uyandı • komutunu bekliyor")
            sendPilotBroadcast(ACTION_WAKE_DETECTED)

            val trailingCommand = transcript.substring(
                minOf(transcript.length, wakeIndex + "hey pilot".length)
            ).trim().trimStart(',', '.', ' ')
            if (trailingCommand.isNotBlank()) {
                sendVoiceCommand(trailingCommand)
            } else {
                speak("Buradayım. Seni dinliyorum.")
            }
            return
        }

        if (pilotAwake && transcript.isNotBlank()) {
            sendVoiceCommand(transcript)
        }
    }

    private fun sendVoiceCommand(command: String) {
        updateNotification("Komut alındı • PILOT işliyor")
        sendPilotBroadcast(ACTION_VOICE_COMMAND) {
            putExtra(EXTRA_COMMAND, command)
        }
    }

    private fun speak(message: String) {
        if (!ttsReady || textToSpeech == null) {
            updateNotification(message)
            return
        }

        speaking = true
        mainHandler.post {
            textToSpeech?.speak(
                message,
                TextToSpeech.QUEUE_FLUSH,
                null,
                TTS_UTTERANCE_ID
            )
        }
    }

    private fun closePilotSession() {
        pilotAwake = false
        updateNotification("Türkçe çevrimdışı dinliyor • “Hey Pilot”")
        sendPilotBroadcast(ACTION_SESSION_CLOSED)
        speak("Tamam. Bekleme modundayım.")
    }

    private fun closePilotCompletely() {
        pilotAwake = false
        stopRequested = true
        sendPilotBroadcast(ACTION_SESSION_CLOSED)
        stopSelf()
    }

    private fun normalize(value: String): String =
        value.lowercase(Locale.forLanguageTag("tr-TR"))
            .replace('ı', 'i')
            .replace('ş', 's')
            .replace('ğ', 'g')
            .replace('ü', 'u')
            .replace('ö', 'o')
            .replace('ç', 'c')
            .trim()

    private fun isVoskModelReady(directory: File): Boolean =
        File(directory, "final.mdl").isFile &&
            File(directory, "Gr.fst").isFile &&
            File(directory, "HCLr.fst").isFile

    private fun sendPilotBroadcast(action: String, extras: Intent.() -> Unit = {}) {
        sendBroadcast(Intent(action).setPackage(packageName).apply(extras))
    }

    private fun releaseCapture() {
        runCatching { audioRecord?.stop() }
        runCatching { audioRecord?.release() }
        audioRecord = null
    }

    private fun updateNotification(message: String) {
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, buildNotification(message))
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Pilot sesli asistan",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Pilot'un çevrimdışı Türkçe sesli komut dinleme durumu"
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(message: String): Notification {
        val openAppIntent = packageManager.getLaunchIntentForPackage(packageName)
        val pendingIntent = openAppIntent?.let {
            PendingIntent.getActivity(
                this,
                0,
                it,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("PILOT aktif")
            .setContentText(message)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    override fun onDestroy() {
        stopRequested = true
        releaseCapture()
        runCatching { recognizer?.close() }
        recognizer = null
        runCatching { voskModel?.close() }
        voskModel = null
        textToSpeech?.stop()
        textToSpeech?.shutdown()
        textToSpeech = null
        listenerStarted = false
        getSharedPreferences(VOICE_STATE_PREFS, MODE_PRIVATE).edit()
            .putBoolean(KEY_VOICE_ACTIVE, false)
            .apply()
        runCatching { unregisterReceiver(speakReceiver) }
        serviceScope.cancel()
        sendPilotBroadcast(ACTION_LISTENING_STOPPED)
        super.onDestroy()
    }

    companion object {
        const val ACTION_WAKE_DETECTED = "com.mertcan.pilot.action.WAKE_DETECTED"
        const val ACTION_VOICE_COMMAND = "com.mertcan.pilot.action.VOICE_COMMAND"
        const val ACTION_SESSION_CLOSED = "com.mertcan.pilot.action.SESSION_CLOSED"
        const val ACTION_LISTENING_STOPPED = "com.mertcan.pilot.action.LISTENING_STOPPED"
        const val ACTION_SPEAK_TEXT = "com.mertcan.pilot.action.SPEAK_TEXT"
        const val EXTRA_COMMAND = "extra_command"
        const val EXTRA_SPEAK_TEXT = "extra_speak_text"

        const val VOICE_STATE_PREFS = "pilot_voice_state"
        const val KEY_VOICE_ACTIVE = "active"
        private const val CHANNEL_ID = "pilot_voice"
        private const val NOTIFICATION_ID = 4101
        private const val TTS_UTTERANCE_ID = "pilot_wake_response"
        private const val SAMPLE_RATE = 16_000
        private const val MODEL_RETRY_DELAY_MS = 5_000L
        private const val RESTART_DELAY_MS = 1_000L
    }
}
