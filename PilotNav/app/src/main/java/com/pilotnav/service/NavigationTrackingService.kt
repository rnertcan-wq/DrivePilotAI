package com.pilotnav.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.location.*
import com.pilotnav.MainActivity
import com.pilotnav.R

class NavigationTrackingService : Service() {
    private lateinit var fused: FusedLocationProviderClient
    private var locationCallback: LocationCallback? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        fused = LocationServices.getFusedLocationProviderClient(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopTracking()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        startAsForeground()
        startLocationUpdates()
        return START_STICKY
    }

    private fun startAsForeground() {
        val notification = buildNotification(0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun startLocationUpdates() {
        val fine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) {
            stopSelf()
            return
        }
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 3_000L)
            .setMinUpdateDistanceMeters(5f).build()
        locationCallback?.let { fused.removeLocationUpdates(it) }
        locationCallback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                val location: Location = result.lastLocation ?: return
                val speed = (location.speed * 3.6f).coerceAtLeast(0f)
                getSharedPreferences("pilotnav-background", MODE_PRIVATE).edit()
                    .putString("latitude", location.latitude.toString())
                    .putString("longitude", location.longitude.toString())
                    .putFloat("speed_kmh", speed)
                    .putFloat("bearing", if (location.hasBearing()) location.bearing else 0f)
                    .putLong("updated_at", System.currentTimeMillis())
                    .apply()
                getSystemService(NotificationManager::class.java)
                    .notify(NOTIFICATION_ID, buildNotification(speed.toInt()))
            }
        }
        try {
            fused.requestLocationUpdates(request, locationCallback!!, mainLooper)
        } catch (_: SecurityException) {
            stopSelf()
        }
    }

    private fun buildNotification(speed: Int): Notification {
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_directions)
            .setContentTitle("PilotNav navigasyon aktif")
            .setContentText("Arka planda konum takibi • " + speed + " km/sa")
            .setContentIntent(openApp)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "PilotNav sürüş takibi",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Aktif navigasyon sırasında konum takibi bildirimi"
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun stopTracking() {
        locationCallback?.let { fused.removeLocationUpdates(it) }
        locationCallback = null
    }

    override fun onDestroy() {
        stopTracking()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "com.pilotnav.action.START_TRACKING"
        const val ACTION_STOP = "com.pilotnav.action.STOP_TRACKING"
        private const val CHANNEL_ID = "pilotnav-navigation"
        private const val NOTIFICATION_ID = 7102
    }
}
