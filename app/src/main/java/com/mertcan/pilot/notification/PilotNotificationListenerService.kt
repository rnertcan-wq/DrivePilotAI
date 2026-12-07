package com.mertcan.pilot.notification

import android.app.Notification
import android.content.ComponentName
import android.content.Intent
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import org.json.JSONArray
import org.json.JSONObject

class PilotNotificationListenerService : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        if (sbn.packageName !in SUPPORTED_MESSAGING_PACKAGES) return
        if (sbn.isOngoing || sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return

        val extras = sbn.notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = (
            extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
                ?: extras.getCharSequence(Notification.EXTRA_TEXT)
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

        sendBroadcast(
            Intent(ACTION_MESSAGES_UPDATED).setPackage(packageName)
        )
    }

    companion object {
        const val ACTION_MESSAGES_UPDATED = "com.mertcan.pilot.action.MESSAGES_UPDATED"
        const val PREFS = "pilot_private_message_notifications"
        const val KEY_ITEMS = "items"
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
