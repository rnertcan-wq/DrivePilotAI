package com.pilotnav.data

import com.pilotnav.BuildConfig
import com.pilotnav.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

class NavigationRepository {
    private val http = OkHttpClient.Builder().connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS).callTimeout(25, TimeUnit.SECONDS).build()
    private val searchMutex = Mutex()
    private var lastSearchAt = 0L
    val hasTomTomKey: Boolean get() = BuildConfig.TOMTOM_API_KEY.isNotBlank()

    suspend fun search(query: String): List<PlaceResult> = withContext(Dispatchers.IO) {
        require(query.trim().length >= 3) { "En az 3 karakter yaz." }
        searchMutex.withLock {
            val wait = 1_100L - (System.currentTimeMillis() - lastSearchAt)
            if (wait > 0) delay(wait)
            lastSearchAt = System.currentTimeMillis()
            val q = URLEncoder.encode(query.trim(), StandardCharsets.UTF_8.name())
            val request = Request.Builder()
                .url("https://nominatim.openstreetmap.org/search?q=" + q + "&format=jsonv2&limit=6&countrycodes=tr")
                .header("User-Agent", "PilotNav/0.1 Android navigation app")
                .header("Accept-Language", "tr").build()
            val array = JSONArray(execute(request))
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val lat = item.optString("lat").toDoubleOrNull() ?: continue
                    val lon = item.optString("lon").toDoubleOrNull() ?: continue
                    val address = item.optString("display_name")
                    val name = item.optString("name").ifBlank { address.substringBefore(",") }
                    add(PlaceResult(name, address, GeoPoint(lat, lon)))
                }
            }
        }
    }

    suspend fun route(from: GeoPoint, to: GeoPoint): List<RouteOption> =
        if (hasTomTomKey) tomTomRoute(from, to) else osrmRoute(from, to)

    private suspend fun tomTomRoute(from: GeoPoint, to: GeoPoint): List<RouteOption> = withContext(Dispatchers.IO) {
        val key = URLEncoder.encode(BuildConfig.TOMTOM_API_KEY, StandardCharsets.UTF_8.name())
        val coords = from.latitude.toString() + "," + from.longitude + ":" + to.latitude + "," + to.longitude
        val url = "https://api.tomtom.com/routing/1/calculateRoute/" + coords + "/json" +
            "?key=" + key + "&traffic=true&routeType=fastest&maxAlternatives=2&routeRepresentation=polyline&computeTravelTimeFor=all"
        val root = JSONObject(execute(Request.Builder().url(url).build()))
        val routes = root.optJSONArray("routes") ?: JSONArray()
        buildList {
            for (i in 0 until routes.length()) {
                val item = routes.optJSONObject(i) ?: continue
                val summary = item.optJSONObject("summary") ?: continue
                val legs = item.optJSONArray("legs") ?: JSONArray()
                val points = mutableListOf<GeoPoint>()
                for (j in 0 until legs.length()) {
                    val arr = legs.optJSONObject(j)?.optJSONArray("points") ?: JSONArray()
                    for (k in 0 until arr.length()) {
                        val p = arr.optJSONObject(k) ?: continue
                        val lat = p.optDouble("latitude", Double.NaN)
                        val lon = p.optDouble("longitude", Double.NaN)
                        if (lat.isFinite() && lon.isFinite()) points += GeoPoint(lat, lon)
                    }
                }
                if (points.size >= 2) add(RouteOption(
                    points, summary.optDouble("lengthInMeters"),
                    summary.optDouble("travelTimeInSeconds"),
                    summary.optDouble("trafficDelayInSeconds"), "TomTom", true
                ))
            }
        }.ifEmpty { throw IOException("TomTom rota döndürmedi.") }
    }

    private suspend fun osrmRoute(from: GeoPoint, to: GeoPoint): List<RouteOption> = withContext(Dispatchers.IO) {
        val url = "https://router.project-osrm.org/route/v1/driving/" +
            from.longitude + "," + from.latitude + ";" + to.longitude + "," + to.latitude +
            "?overview=full&geometries=geojson&alternatives=true"
        val root = JSONObject(execute(Request.Builder().url(url).header("User-Agent", "PilotNav development").build()))
        if (root.optString("code") != "Ok") throw IOException("OSRM rota bulamadı.")
        val routes = root.optJSONArray("routes") ?: JSONArray()
        buildList {
            for (i in 0 until routes.length()) {
                val item = routes.optJSONObject(i) ?: continue
                val coords = item.optJSONObject("geometry")?.optJSONArray("coordinates") ?: JSONArray()
                val points = mutableListOf<GeoPoint>()
                for (j in 0 until coords.length()) {
                    val pair = coords.optJSONArray(j) ?: continue
                    if (pair.length() >= 2) points += GeoPoint(pair.optDouble(1), pair.optDouble(0))
                }
                if (points.size >= 2) add(RouteOption(points, item.optDouble("distance"), item.optDouble("duration"), 0.0, "OSRM demo", false))
            }
        }.ifEmpty { throw IOException("OSRM rota döndürmedi.") }
    }

    suspend fun traffic(point: GeoPoint): TrafficFlow? {
        if (!hasTomTomKey) return null
        return withContext(Dispatchers.IO) {
            val key = URLEncoder.encode(BuildConfig.TOMTOM_API_KEY, StandardCharsets.UTF_8.name())
            val url = "https://api.tomtom.com/traffic/services/4/flowSegmentData/absolute/10/json?key=" +
                key + "&point=" + point.latitude + "," + point.longitude + "&unit=KMPH"
            val flow = JSONObject(execute(Request.Builder().url(url).build())).optJSONObject("flowSegmentData")
                ?: return@withContext null
            TrafficFlow(flow.optDouble("currentSpeed"), flow.optDouble("freeFlowSpeed"))
        }
    }

    suspend fun cameras(point: GeoPoint): List<SpeedCamera> = withContext(Dispatchers.IO) {
        val s = point.latitude - 0.045
        val w = point.longitude - 0.055
        val n = point.latitude + 0.045
        val e = point.longitude + 0.055
        val q = "[out:json][timeout:20];node[\"highway\"=\"speed_camera\"](" + s + "," + w + "," + n + "," + e + ");out body;"
        val request = Request.Builder().url("https://overpass-api.de/api/interpreter")
            .post(FormBody.Builder().add("data", q).build())
            .header("User-Agent", "PilotNav/0.1 Android navigation app").build()
        val arr = JSONObject(execute(request)).optJSONArray("elements") ?: JSONArray()
        buildList {
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val lat = item.optDouble("lat", Double.NaN)
                val lon = item.optDouble("lon", Double.NaN)
                if (lat.isFinite() && lon.isFinite()) add(SpeedCamera(item.optString("id"), GeoPoint(lat, lon)))
            }
        }
    }

    private fun execute(request: Request): String {
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP " + response.code)
            return response.body?.string() ?: throw IOException("Boş servis yanıtı")
        }
    }
}
