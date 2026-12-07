package com.mertcan.pilot.notification

import android.app.Notification
import android.content.ComponentName
import android.content.Intent
import android.service.notification.NotificationListenerService
import android.speech.tts.TextToSpeech
import com.mertcan.pilot.core.voice.PilotVoiceService
import android.service.notification.StatusBarNotification
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

class PilotNotificationListenerService : NotificationListenerService() {

    private var textToSpeech: TextToSpeech? = null
    @Volatile private var ttsReady = false

    override fun onCreate() {
        super.onCreate()
        textToSpeech = TextToSpeech(this) { status ->
            ttsReady = status == TextToSpeech.SUCCESS
            if (ttsReady) textToSpeech?.language = Locale.forLanguageTag("tr-TR")
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        if (sbn.packageName !in SUPPORTED_MESSAGING_PACKAGES) return
        if (sbn.isOngoing || sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return

        val extras = sbn.notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val messagingStyleText = extras
            .getParcelableArray(Notification.EXTRA_MESSAGES)
            ?.lastOrNull()
            ?.let { it as? Notification.MessagingStyle.Message }
            ?.text

        val text = (
            extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
                ?: extras.getCharSequence(Notification.EXTRA_TEXT)
                ?: messagingStyleText
            )?.toString()?.trim().orEmpty()

        if (title.isBlank() && text.isBlank()) return

        val item = JSONObject().apply {
            put("packageName", sbn.packageName)
            put("title", title)
            put("text", text)
            put("timestamp", sbn.postTime)
        }

        synchronized(STORE_LOCK) {
            val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
            val current = runCatching {
                JSONArray(prefs.getString(KEY_ITEMS, "[]"))
            }.getOrDefault(JSONArray())

            val next = JSONArray()
            next.put(item)
            for (index in 0 until minOf(current.length(), MAX_ITEMS - 1)) {
                val old = current.optJSONObject(index) ?: continue
                if (old.optLong("timestamp") != sbn.postTime) next.put(old)
            }
            prefs.edit().putString(KEY_ITEMS, next.toString()).apply()
        }

        if (getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_READ_ALOUD, false)) {
            val appName = if (sbn.packageName.startsWith("com.whatsapp")) "WhatsApp" else "Telegram"
            val spoken = listOf(appName, title, text)
                .filter { it.isNotBlank() }
                .joinToString(". ")
            val voiceServiceActive = getSharedPreferences(
                PilotVoiceService.VOICE_STATE_PREFS,
                MODE_PRIVATE
            ).getBoolean(PilotVoiceService.KEY_VOICE_ACTIVE, false)

            if (spoken.isNotBlank() && voiceServiceActive) {
                sendBroadcast(
                    Intent(PilotVoiceService.ACTION_SPEAK_TEXT)
                        .setPackage(packageName)
                        .putExtra(PilotVoiceService.EXTRA_SPEAK_TEXT, spoken)
                )
            } else if (ttsReady && spoken.isNotBlank()) {
                textToSpeech?.speak(
                    spoken,
                    TextToSpeech.QUEUE_ADD,
                    null,
                    "pilot_incoming_message_${sbn.postTime}"
                )
            }
        }

        sendBroadcast(
            Intent(ACTION_MESSAGES_UPDATED).setPackage(packageName)
        )
    }

    override fun onDestroy() {
        textToSpeech?.stop()
        textToSpeech?.shutdown()
        textToSpeech = null
        super.onDestroy()
    }

    companion object {
        const val ACTION_MESSAGES_UPDATED = "com.mertcan.pilot.action.MESSAGES_UPDATED"
        const val PREFS = "pilot_private_message_notifications"
        const val KEY_ITEMS = "items"
        const val KEY_READ_ALOUD = "read_aloud"
        const val MAX_ITEMS = 30

        private const val STORE_LOCK = "pilot-notification-store"
        private val SUPPORTED_MESSAGING_PACKAGES = setOf(
            "com.whatsapp",
            "com.whatsapp.w4b",
            "org.telegram.messenger"
        )

        fun component(context: android.content.Context) =
            ComponentName(context, PilotNotificationListenerService::class.java)
    }
}
