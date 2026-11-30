package com.pilotnav.data

import android.content.Context
import com.pilotnav.BuildConfig
import com.pilotnav.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

class CommunityRepository(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("pilotnav-community", Context.MODE_PRIVATE)
    private val http = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS).callTimeout(15, TimeUnit.SECONDS).build()
    private val baseUrl = BuildConfig.PILOTNAV_API_BASE_URL.trimEnd('/')
    val isConnected: Boolean get() = baseUrl.isNotBlank()
    private val clientId: String by lazy {
        preferences.getString("client_id", null) ?: UUID.randomUUID().toString().also {
            preferences.edit().putString("client_id", it).apply()
        }
    }

    suspend fun createReport(type: ReportType, point: GeoPoint, bearing: Double?): CommunityReport =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis() / 1000L
            if (isConnected) {
                runCatching {
                    val body = JSONObject()
                        .put("kind", type.apiValue)
                        .put("lat", point.latitude)
                        .put("lon", point.longitude)
                        .put("client_id", clientId)
                    if (bearing != null) body.put("bearing", bearing)
                    val request = Request.Builder().url("$baseUrl/v1/reports")
                        .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                        .header("User-Agent", "PilotNav/0.3 Android navigation").build()
                    val result = JSONObject(execute(request))
                    val report = CommunityReport(
                        id = result.optString("id"),
                        type = type,
                        point = GeoPoint(result.optDouble("lat", point.latitude), result.optDouble("lon", point.longitude)),
                        bearing = bearing,
                        createdAtEpochSeconds = result.optLong("created_at", now),
                        expiresAtEpochSeconds = result.optLong("expires_at", now + type.lifetimeMinutes * 60L),
                        confirmations = result.optInt("confirmations", 1),
                        dismissals = result.optInt("dismissals", 0),
                        isLocalOnly = false
                    )
                    saveLocal(report)
                    report
                }.getOrElse {
                    createLocal(type, point, bearing, now)
                }
            } else {
                createLocal(type, point, bearing, now)
            }
        }

    suspend fun nearbyReports(point: GeoPoint): List<CommunityReport> = withContext(Dispatchers.IO) {
        val local = readLocal().filter { it.expiresAtEpochSeconds > System.currentTimeMillis() / 1000L }
        if (!isConnected) return@withContext local
        runCatching {
            val url = "$baseUrl/v1/reports/nearby?lat=${point.latitude}&lon=${point.longitude}&radius_km=8"
            val root = JSONObject(execute(Request.Builder().url(url).header("User-Agent", "PilotNav/0.3 Android navigation").build()))
            val array = root.optJSONArray("reports") ?: JSONArray()
            val remote = buildList {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val type = ReportType.entries.firstOrNull { it.apiValue == item.optString("kind") } ?: continue
                    add(CommunityReport(
                        id = item.optString("id"),
                        type = type,
                        point = GeoPoint(item.optDouble("lat"), item.optDouble("lon")),
                        bearing = if (item.isNull("bearing")) null else item.optDouble("bearing"),
                        createdAtEpochSeconds = item.optLong("created_at"),
                        expiresAtEpochSeconds = item.optLong("expires_at"),
                        confirmations = item.optInt("confirmations", 1),
                        dismissals = item.optInt("dismissals", 0),
                        isLocalOnly = false
                    ))
                }
            }
            (remote + local).distinctBy { it.id }.filter { it.expiresAtEpochSeconds > System.currentTimeMillis() / 1000L }
        }.getOrElse { local }
    }


    suspend fun voteReport(reportId: String, confirm: Boolean): Boolean = withContext(Dispatchers.IO) {
        if (!isConnected || reportId.startsWith("local-")) return@withContext false
        runCatching {
            val body = JSONObject()
                .put("vote", if (confirm) "confirm" else "dismiss")
                .put("client_id", clientId)
            val request = Request.Builder().url(baseUrl + "/v1/reports/" + reportId + "/vote")
                .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .header("User-Agent", "PilotNav/0.3 Android navigation").build()
            execute(request)
            true
        }.getOrDefault(false)
    }

    suspend fun submitTrafficSample(point: GeoPoint, speedKmh: Double, bearing: Double): Boolean =
        withContext(Dispatchers.IO) {
            if (!isConnected || speedKmh < 5.0) return@withContext false
            runCatching {
                // Reduce location precision to roughly a 100 m cell before it leaves the phone.
                val coarseLat = kotlin.math.round(point.latitude * 1000.0) / 1000.0
                val coarseLon = kotlin.math.round(point.longitude * 1000.0) / 1000.0
                val body = JSONObject()
                    .put("lat", coarseLat)
                    .put("lon", coarseLon)
                    .put("speed_kmh", speedKmh)
                    .put("bearing", bearing)
                    .put("client_id", clientId)
                val request = Request.Builder().url("$baseUrl/v1/traffic/samples")
                    .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .header("User-Agent", "PilotNav/0.3 Android navigation").build()
                JSONObject(execute(request)).optBoolean("accepted", false)
            }.getOrDefault(false)
        }

    suspend fun nearbyTraffic(point: GeoPoint): List<TrafficCell> = withContext(Dispatchers.IO) {
        if (!isConnected) return@withContext emptyList()
        runCatching {
            val url = "$baseUrl/v1/traffic/nearby?lat=${point.latitude}&lon=${point.longitude}&radius_km=8"
            val root = JSONObject(execute(Request.Builder().url(url).header("User-Agent", "PilotNav/0.3 Android navigation").build()))
            val array = root.optJSONArray("segments") ?: JSONArray()
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    add(TrafficCell(
                        point = GeoPoint(item.optDouble("lat"), item.optDouble("lon")),
                        bearing = item.optInt("bearing"),
                        medianSpeedKmh = item.optDouble("median_speed_kmh"),
                        deviceCount = item.optInt("device_count"),
                        freshestSampleSeconds = item.optInt("freshest_sample_seconds")
                    ))
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun createLocal(type: ReportType, point: GeoPoint, bearing: Double?, now: Long): CommunityReport {
        val report = CommunityReport(
            id = "local-${UUID.randomUUID()}",
            type = type,
            point = point,
            bearing = bearing,
            createdAtEpochSeconds = now,
            expiresAtEpochSeconds = now + type.lifetimeMinutes * 60L,
            confirmations = 1,
            dismissals = 0,
            isLocalOnly = true
        )
        saveLocal(report)
        return report
    }

    private fun saveLocal(report: CommunityReport) {
        val all = readLocal().filter { it.expiresAtEpochSeconds > System.currentTimeMillis() / 1000L && it.id != report.id } + report
        val array = JSONArray()
        all.takeLast(150).forEach { item ->
            array.put(JSONObject()
                .put("id", item.id)
                .put("type", item.type.apiValue)
                .put("lat", item.point.latitude)
                .put("lon", item.point.longitude)
                .put("bearing", item.bearing ?: JSONObject.NULL)
                .put("created", item.createdAtEpochSeconds)
                .put("expires", item.expiresAtEpochSeconds)
                .put("confirmations", item.confirmations)
                .put("dismissals", item.dismissals)
                .put("local", item.isLocalOnly))
        }
        preferences.edit().putString("local_reports", array.toString()).apply()
    }

    private fun readLocal(): List<CommunityReport> {
        val array = runCatching { JSONArray(preferences.getString("local_reports", "[]")) }.getOrDefault(JSONArray())
        return buildList {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val type = ReportType.entries.firstOrNull { it.apiValue == item.optString("type") } ?: continue
                add(CommunityReport(
                    id = item.optString("id"),
                    type = type,
                    point = GeoPoint(item.optDouble("lat"), item.optDouble("lon")),
                    bearing = if (item.isNull("bearing")) null else item.optDouble("bearing"),
                    createdAtEpochSeconds = item.optLong("created"),
                    expiresAtEpochSeconds = item.optLong("expires"),
                    confirmations = item.optInt("confirmations", 1),
                    dismissals = item.optInt("dismissals", 0),
                    isLocalOnly = item.optBoolean("local", true)
                ))
            }
        }
    }

    private fun execute(request: Request): String {
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Community API HTTP ${response.code}")
            return response.body?.string() ?: throw IOException("Boş community API yanıtı")
        }
    }
}
