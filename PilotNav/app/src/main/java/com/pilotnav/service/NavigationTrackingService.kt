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
import android.speech.tts.TextToSpeech
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.location.*
import com.pilotnav.MainActivity
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

private data class NavCoordinate(val latitude: Double, val longitude: Double)
private data class BackgroundManeuver(
    val instruction: String,
    val point: NavCoordinate
)
private data class BackgroundAlert(
    val id: String,
    val type: String,
    val point: NavCoordinate,
    val bearing: Double?
)

class NavigationTrackingService : Service() {
    private lateinit var fused: FusedLocationProviderClient
    private var locationCallback: LocationCallback? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private val pendingSpeech = ArrayDeque<String>()

    private var routePoints = emptyList<NavCoordinate>()
    private var maneuvers = emptyList<BackgroundManeuver>()
    private var cameras = emptyList<BackgroundAlert>()
    private var reports = emptyList<BackgroundAlert>()
    private var speedLimitKmh: Int? = null
    private var nextManeuverIndex = 0
    private val warnedIds = mutableSetOf<String>()
    private var offRouteWarningActive = false
    private var lastSpeedWarningAt = 0L
    private var tripStartedAt = 0L
    private var lastLocation: Location? = null
    private var tripDistanceMeters = 0.0
    private var tripMaxSpeedKmh = 0f
    private var lastManeuverText = "Rota takip ediliyor"

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        fused = LocationServices.getFusedLocationProviderClient(this)
        tts = TextToSpeech(this) { result ->
            ttsReady = result == TextToSpeech.SUCCESS
            if (ttsReady) {
                val language = tts?.setLanguage(Locale("tr", "TR"))
                ttsReady = language != TextToSpeech.LANG_MISSING_DATA &&
                    language != TextToSpeech.LANG_NOT_SUPPORTED
                if (ttsReady) {
                    while (pendingSpeech.isNotEmpty()) {
                        tts?.speak(pendingSpeech.removeFirst(), TextToSpeech.QUEUE_ADD, null, "pilotnav-bg")
                    }
                }
            }
        }
        val saved = getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_SESSION, null)
        if (!saved.isNullOrBlank()) updateSession(saved, resetProgress = true)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopTracking()
                saveTripSummary()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_UPDATE_SESSION -> {
                intent.getStringExtra(EXTRA_SESSION)?.let { updateSession(it, resetProgress = false) }
                return START_STICKY
            }
            else -> {
                intent?.getStringExtra(EXTRA_SESSION)?.let { updateSession(it, resetProgress = true) }
                startAsForeground()
                startLocationUpdates()
                if (tripStartedAt == 0L) tripStartedAt = System.currentTimeMillis()
                speak("Navigasyon başladı.")
                return START_STICKY
            }
        }
    }

    private fun updateSession(raw: String, resetProgress: Boolean) {
        runCatching {
            val root = JSONObject(raw)
            val pointArray = root.optJSONArray("points") ?: JSONArray()
            val parsedRoutePoints = buildList {
                for (i in 0 until pointArray.length()) {
                    val item = pointArray.optJSONObject(i) ?: continue
                    val lat = item.optDouble("lat", Double.NaN)
                    val lon = item.optDouble("lon", Double.NaN)
                    if (lat.isFinite() && lon.isFinite()) add(NavCoordinate(lat, lon))
                }
            }
            val routeChanged = parsedRoutePoints != routePoints
            routePoints = parsedRoutePoints
            val maneuverArray = root.optJSONArray("maneuvers") ?: JSONArray()
            maneuvers = buildList {
                for (i in 0 until maneuverArray.length()) {
                    val item = maneuverArray.optJSONObject(i) ?: continue
                    val lat = item.optDouble("lat", Double.NaN)
                    val lon = item.optDouble("lon", Double.NaN)
                    val instruction = item.optString("instruction").trim()
                    if (lat.isFinite() && lon.isFinite() && instruction.isNotBlank()) {
                        add(BackgroundManeuver(instruction, NavCoordinate(lat, lon)))
                    }
                }
            }
            cameras = parseAlerts(root.optJSONArray("cameras"), "camera")
            reports = parseAlerts(root.optJSONArray("reports"), "report")
            speedLimitKmh = if (root.isNull("speed_limit")) null else root.optInt("speed_limit").takeIf { it in 10..200 }
            if (resetProgress || routeChanged) {
                nextManeuverIndex = 0
                warnedIds.clear()
                offRouteWarningActive = false
            }
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_SESSION, raw).apply()
        }
    }

    private fun parseAlerts(array: JSONArray?, fallbackType: String): List<BackgroundAlert> {
        if (array == null) return emptyList()
        return buildList {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val lat = item.optDouble("lat", Double.NaN)
                val lon = item.optDouble("lon", Double.NaN)
                if (!lat.isFinite() || !lon.isFinite()) continue
                add(
                    BackgroundAlert(
                        id = item.optString("id", "$fallbackType-$i"),
                        type = item.optString("type", fallbackType),
                        point = NavCoordinate(lat, lon),
                        bearing = if (item.isNull("bearing")) null else item.optDouble("bearing")
                    )
                )
            }
        }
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
                recordTripPoint(location, speed)
                processNavigation(location, speed)
                getSharedPreferences(PREFS, MODE_PRIVATE).edit()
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

    private fun recordTripPoint(location: Location, speed: Float) {
        if (tripStartedAt == 0L) tripStartedAt = System.currentTimeMillis()
        lastLocation?.let { previous ->
            val segment = FloatArray(1)
            Location.distanceBetween(
                previous.latitude, previous.longitude,
                location.latitude, location.longitude, segment
            )
            if (segment[0] in 1f..250f) tripDistanceMeters += segment[0]
        }
        lastLocation = Location(location)
        if (speed > tripMaxSpeedKmh) tripMaxSpeedKmh = speed
    }

    private fun processNavigation(location: Location, speed: Float) {
        val current = NavCoordinate(location.latitude, location.longitude)
        val next = maneuvers.getOrNull(nextManeuverIndex)
        if (next != null && distanceMeters(current, next.point) <= 260.0) {
            lastManeuverText = next.instruction
            speak(next.instruction)
            nextManeuverIndex += 1
        }

        val limit = speedLimitKmh
        val now = System.currentTimeMillis()
        if (limit != null && speed > limit + 5 && now - lastSpeedWarningAt > 25_000L) {
            lastSpeedWarningAt = now
            speak("Dikkat. Bu yol için haritada kayıtlı hız sınırı $limit kilometre.")
        }

        val camera = cameras.firstOrNull { alert ->
            val key = "camera:" + alert.id
            val close = distanceMeters(current, alert.point) <= 750.0
            val directionMatches = !location.hasBearing() || alert.bearing == null ||
                angularDifference(location.bearing.toDouble(), alert.bearing) <= 85.0
            close && directionMatches && key !in warnedIds
        }
        if (camera != null) {
            warnedIds += "camera:" + camera.id
            speak("Dikkat. İleride OpenStreetMap kayıtlı sabit hız kamerası var.")
        }

        val report = reports.firstOrNull { alert ->
            val key = "report:" + alert.id
            val close = distanceMeters(current, alert.point) <= 650.0
            val directionMatches = !location.hasBearing() || alert.bearing == null ||
                angularDifference(location.bearing.toDouble(), alert.bearing) <= 85.0
            close && directionMatches && key !in warnedIds
        }
        if (report != null) {
            warnedIds += "report:" + report.id
            val message = when (report.type) {
                "mobile_radar" -> "Topluluk bildirimi. İleride mobil radar var."
                "police" -> "Topluluk bildirimi. İleride polis kontrolü var."
                "accident" -> "Dikkat. İleride kaza bildirimi var."
                "road_closure" -> "Dikkat. İleride yol kapalı bildirimi var."
                "roadwork" -> "Dikkat. İleride yol çalışması bildirimi var."
                "hazard" -> "Dikkat. İleride yolda tehlike bildirimi var."
                "pothole" -> "Dikkat. İleride çukur bildirimi var."
                else -> "İleride topluluk yol bildirimi var."
            }
            speak(message)
        }

        if (routePoints.isNotEmpty()) {
            val nearest = routePoints.minOf { distanceMeters(current, it) }
            if (nearest > 140.0 && speed > 8f && !offRouteWarningActive) {
                offRouteWarningActive = true
                speak("Rotadan uzaklaştınız. Uygulamayı açarak rotayı yenileyin.")
            } else if (nearest < 65.0) {
                offRouteWarningActive = false
            }
        }
    }

    private fun speak(message: String) {
        if (message.isBlank()) return
        if (ttsReady) {
            tts?.speak(message, TextToSpeech.QUEUE_ADD, null, "pilotnav-bg-" + System.currentTimeMillis())
        } else if (pendingSpeech.size < 4) {
            pendingSpeech.addLast(message)
        }
    }

    private fun distanceMeters(a: NavCoordinate, b: NavCoordinate): Double {
        val earth = 6_371_000.0
        val dLat = Math.toRadians(b.latitude - a.latitude)
        val dLon = Math.toRadians(b.longitude - a.longitude)
        val lat1 = Math.toRadians(a.latitude)
        val lat2 = Math.toRadians(b.latitude)
        val h = sin(dLat / 2) * sin(dLat / 2) +
            cos(lat1) * cos(lat2) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * earth * asin(sqrt(h))
    }

    private fun angularDifference(a: Double, b: Double): Double {
        val difference = kotlin.math.abs((a - b) % 360.0)
        return min(difference, 360.0 - difference)
    }

    private fun buildNotification(speed: Int): Notification {
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val guidance = maneuvers.getOrNull(nextManeuverIndex)?.instruction ?: lastManeuverText
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_directions)
            .setContentTitle("PilotNav navigasyon aktif")
            .setContentText(speed.toString() + " km/sa • " + guidance.take(70))
            .setContentIntent(openApp)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun saveTripSummary() {
        if (tripStartedAt == 0L) return
        val endedAt = System.currentTimeMillis()
        val duration = ((endedAt - tripStartedAt) / 1000L).coerceAtLeast(0L)
        val average = if (duration > 0) tripDistanceMeters / 1000.0 / (duration / 3600.0) else 0.0
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
            .putLong("last_trip_started_at", tripStartedAt)
            .putLong("last_trip_ended_at", endedAt)
            .putFloat("last_trip_distance_km", (tripDistanceMeters / 1000.0).toFloat())
            .putLong("last_trip_duration_seconds", duration)
            .putFloat("last_trip_average_speed", average.toFloat())
            .putFloat("last_trip_max_speed", tripMaxSpeedKmh)
            .apply()
        tripStartedAt = 0L
        tripDistanceMeters = 0.0
        tripMaxSpeedKmh = 0f
        lastLocation = null
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "PilotNav sürüş takibi",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Aktif navigasyon sırasında konum ve sesli yönlendirme"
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
        tts?.stop()
        tts?.shutdown()
        tts = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "com.pilotnav.action.START_TRACKING"
        const val ACTION_STOP = "com.pilotnav.action.STOP_TRACKING"
        const val ACTION_UPDATE_SESSION = "com.pilotnav.action.UPDATE_SESSION"
        const val EXTRA_SESSION = "com.pilotnav.extra.SESSION"
        private const val PREFS = "pilotnav-background"
        private const val KEY_SESSION = "navigation_session_json"
        private const val CHANNEL_ID = "pilotnav-navigation"
        private const val NOTIFICATION_ID = 7102
    }
}
