package com.pilotnav.data

import com.pilotnav.BuildConfig
import com.pilotnav.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

class NavigationRepository {
    private val http = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .callTimeout(45, TimeUnit.SECONDS)
        .build()
    private val searchMutex = Mutex()
    private var lastSearchAt = 0L

    suspend fun search(query: String, bias: GeoPoint? = null): List<PlaceResult> = withContext(Dispatchers.IO) {
        require(query.trim().length >= 3) { "En az 3 karakter yaz." }
        searchMutex.withLock {
            val wait = 1_100L - (System.currentTimeMillis() - lastSearchAt)
            if (wait > 0) delay(wait)
            lastSearchAt = System.currentTimeMillis()

            val apiBase = BuildConfig.PILOTNAV_API_BASE_URL.trimEnd('/')
            val request = if (apiBase.isNotBlank()) {
                val url = apiBase + "/v1/search?q=" +
                    URLEncoder.encode(query.trim(), StandardCharsets.UTF_8.name()) +
                    (bias?.let { "&lat=${it.latitude}&lon=${it.longitude}" } ?: "")
                Request.Builder().url(url).header("User-Agent", "PilotNav/0.3 Android navigation").build()
            } else {
                val url = "https://photon.komoot.io/api/?q=" +
                    URLEncoder.encode(query.trim(), StandardCharsets.UTF_8.name()) +
                    "&limit=8&lang=tr" +
                    (bias?.let { "&lat=${it.latitude}&lon=${it.longitude}" } ?: "")
                Request.Builder().url(url).header("User-Agent", "PilotNav/0.3 Android navigation")
                    .header("Accept-Language", "tr").build()
            }
            val root = JSONObject(execute(request))
            val features = root.optJSONArray("features") ?: JSONArray()
            buildList {
                for (i in 0 until features.length()) {
                    val feature = features.optJSONObject(i) ?: continue
                    val coordinates = feature.optJSONObject("geometry")?.optJSONArray("coordinates") ?: continue
                    if (coordinates.length() < 2) continue
                    val lon = coordinates.optDouble(0, Double.NaN)
                    val lat = coordinates.optDouble(1, Double.NaN)
                    if (!lat.isFinite() || !lon.isFinite()) continue
                    val props = feature.optJSONObject("properties") ?: JSONObject()
                    val name = props.optString("name").ifBlank {
                        props.optString("street").ifBlank {
                            props.optString("city").ifBlank { "İsimsiz konum" }
                        }
                    }
                    val streetLine = listOf(
                        props.optString("street"),
                        props.optString("housenumber")
                    ).filter { it.isNotBlank() }.joinToString(" ")
                    val address = listOf(
                        streetLine,
                        props.optString("district"),
                        props.optString("city"),
                        props.optString("state"),
                        props.optString("country")
                    ).filter { it.isNotBlank() }.distinct().joinToString(", ").ifBlank { name }
                    add(PlaceResult(name, address, GeoPoint(lat, lon)))
                }
            }
        }
    }

    suspend fun route(
        from: GeoPoint,
        to: GeoPoint,
        preference: RoutePreference
    ): List<RouteOption> = routeVia(listOf(from, to), preference, optimize = false)

    suspend fun routeVia(
        locations: List<GeoPoint>,
        preference: RoutePreference,
        optimize: Boolean,
        trafficCells: List<TrafficCell> = emptyList()
    ): List<RouteOption> = withContext(Dispatchers.IO) {
        require(locations.size >= 2) { "En az başlangıç ve varış noktası gerekli." }
        val locationArray = JSONArray()
        locations.forEachIndexed { index, point ->
            locationArray.put(
                JSONObject().put("lat", point.latitude).put("lon", point.longitude)
                    .put("type", if (index == 0 || index == locations.lastIndex) "break" else "break")
            )
        }

        val costingOptions = JSONObject()
        val profileOptions = JSONObject()
        if (preference.shortest) {
            profileOptions.put("shortest", true)
        } else {
            profileOptions.put("use_tolls", preference.useTolls)
            profileOptions.put("use_highways", preference.useHighways)
            preference.useDistance?.let { profileOptions.put("use_distance", it) }
        }
        costingOptions.put(preference.costing, profileOptions)

        val payload = JSONObject()
            .put("locations", locationArray)
            .put("costing", preference.costing)
            .put("costing_options", costingOptions)
            .put("units", "kilometers")
            .put("language", "tr-TR")
            .put("directions_type", "instructions")
            .put("turn_lanes", true)
        val useOptimizer = optimize && locations.size >= 4 && preference.costing == "auto"
        if (!useOptimizer && locations.size == 2) payload.put("alternates", 2)
        var trafficApplied = false
        if (!useOptimizer && trafficCells.isNotEmpty()) {
            val factors = JSONArray()
            trafficCells.filter { it.deviceCount >= 3 && it.freshestSampleSeconds <= 480 }.forEach { cell ->
                val factor = when {
                    cell.medianSpeedKmh < 15.0 -> 2.4
                    cell.medianSpeedKmh < 25.0 -> 1.8
                    cell.medianSpeedKmh < 40.0 -> 1.3
                    else -> 1.0
                }
                if (factor > 1.0) factors.put(trafficFactorFeature(cell, factor))
            }
            if (factors.length() > 0) {
                payload.put("linear_cost_factors", factors)
                trafficApplied = true
            }
        }

        val endpointName = if (useOptimizer) "optimized_route" else "route"
        val endpoint = BuildConfig.ROUTING_BASE_URL.trimEnd('/') + "/" + endpointName
        fun buildRouteRequest(): Request {
            val body = payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
            return Request.Builder().url(endpoint).post(body)
                .header("User-Agent", "PilotNav/0.3 Android navigation")
                .header("Content-Type", "application/json").build()
        }
        val routeResponse = try {
            execute(buildRouteRequest())
        } catch (error: IOException) {
            val message = error.message.orEmpty()
            if (payload.has("linear_cost_factors") && (message.contains("HTTP 400") || message.contains("HTTP 422"))) {
                // Some hosted Valhalla instances disable custom edge factors. Retry without them.
                payload.remove("linear_cost_factors")
                trafficApplied = false
                execute(buildRouteRequest())
            } else {
                throw error
            }
        }
        val root = JSONObject(routeResponse)
        val trips = mutableListOf<JSONObject>()
        root.optJSONObject("trip")?.let { trips += it }
        val alternates = root.optJSONArray("alternates")
        if (alternates != null) {
            for (i in 0 until alternates.length()) {
                val item = alternates.optJSONObject(i) ?: continue
                trips += item.optJSONObject("trip") ?: item
            }
        }
        if (trips.isEmpty()) {
            val message = root.optString("status_message").ifBlank { "Valhalla geçerli rota döndürmedi." }
            throw IOException(message)
        }
        trips.mapNotNull { parseTrip(it, preference, trafficApplied) }
    }


    private fun trafficFactorFeature(cell: TrafficCell, factor: Double): JSONObject {
        val earthRadius = 6_371_000.0
        val halfSegmentMeters = 65.0
        val centerLat = Math.toRadians(cell.point.latitude)
        val centerLon = Math.toRadians(cell.point.longitude)
        val bearing = Math.toRadians(cell.bearing.toDouble())

        fun destinationPoint(direction: Double): Pair<Double, Double> {
            val angular = halfSegmentMeters / earthRadius
            val lat = Math.asin(
                Math.sin(centerLat) * Math.cos(angular) +
                    Math.cos(centerLat) * Math.sin(angular) * Math.cos(direction)
            )
            val lon = centerLon + Math.atan2(
                Math.sin(direction) * Math.sin(angular) * Math.cos(centerLat),
                Math.cos(angular) - Math.sin(centerLat) * Math.sin(lat)
            )
            return Pair(Math.toDegrees(lat), Math.toDegrees(lon))
        }

        val start = destinationPoint(bearing + Math.PI)
        val end = destinationPoint(bearing)
        val coordinates = JSONArray()
            .put(JSONArray().put(start.second).put(start.first))
            .put(JSONArray().put(end.second).put(end.first))
        return JSONObject()
            .put("type", "Feature")
            .put("geometry", JSONObject().put("type", "LineString").put("coordinates", coordinates))
            .put("properties", JSONObject().put("factor", factor))
    }

    private fun parseTrip(trip: JSONObject, preference: RoutePreference, trafficAdjusted: Boolean): RouteOption? {
        val summary = trip.optJSONObject("summary") ?: return null
        val legs = trip.optJSONArray("legs") ?: return null
        val allPoints = mutableListOf<GeoPoint>()
        val allManeuvers = mutableListOf<RouteManeuver>()

        for (legIndex in 0 until legs.length()) {
            val leg = legs.optJSONObject(legIndex) ?: continue
            val shape = leg.optString("shape")
            val points = decodePolyline6(shape)
            if (allPoints.isNotEmpty() && points.isNotEmpty()) allPoints.removeAt(allPoints.lastIndex)
            val adjustedOffset = allPoints.size
            allPoints.addAll(points)

            val maneuvers = leg.optJSONArray("maneuvers") ?: JSONArray()
            for (m in 0 until maneuvers.length()) {
                val maneuver = maneuvers.optJSONObject(m) ?: continue
                val instruction = maneuver.optString("instruction").ifBlank { "Rotayı takip edin." }
                val verbal = maneuver.optString("verbal_pre_transition_instruction")
                    .ifBlank { maneuver.optString("verbal_transition_alert_instruction") }
                    .ifBlank { instruction }
                val laneHints = mutableListOf<String>()
                val lanes = maneuver.optJSONArray("lanes")
                if (lanes != null) {
                    for (laneIndex in 0 until lanes.length()) {
                        val lane = lanes.optJSONObject(laneIndex) ?: continue
                        val directions = lane.optInt("directions")
                        val label = when {
                            directions and 8 != 0 -> "Sol"
                            directions and 64 != 0 -> "Sağ"
                            directions and 2 != 0 -> "Düz"
                            else -> ""
                        }
                        if (label.isNotBlank()) laneHints += label
                    }
                }
                allManeuvers += RouteManeuver(
                    instruction = instruction,
                    verbalInstruction = verbal,
                    distanceMeters = maneuver.optDouble("length", 0.0) * 1_000.0,
                    durationSeconds = maneuver.optDouble("time", 0.0),
                    beginShapeIndex = adjustedOffset + maneuver.optInt("begin_shape_index", 0),
                    endShapeIndex = adjustedOffset + maneuver.optInt("end_shape_index", 0),
                    maneuverType = maneuver.optInt("type", 0),
                    laneHints = laneHints.distinct()
                )
            }
        }
        if (allPoints.size < 2) return null
        return RouteOption(
            points = allPoints,
            distanceMeters = summary.optDouble("length", 0.0) * 1_000.0,
            travelTimeSeconds = summary.optDouble("time", 0.0),
            provider = "Valhalla / OpenStreetMap",
            preference = preference,
            maneuvers = allManeuvers,
            hasToll = summary.optBoolean("has_toll", false),
            hasHighway = summary.optBoolean("has_highway", false),
            hasFerry = summary.optBoolean("has_ferry", false),
            trafficAdjusted = trafficAdjusted
        )
    }

    private fun decodePolyline6(encoded: String): List<GeoPoint> {
        if (encoded.isBlank()) return emptyList()
        val points = ArrayList<GeoPoint>()
        var index = 0
        var lat = 0
        var lon = 0
        while (index < encoded.length) {
            var result = 0
            var shift = 0
            var byte: Int
            do {
                if (index >= encoded.length) return points
                byte = encoded[index++].code - 63
                result = result or ((byte and 0x1f) shl shift)
                shift += 5
            } while (byte >= 0x20)
            val deltaLat = if ((result and 1) != 0) -(result shr 1) else (result shr 1)
            lat += deltaLat

            result = 0
            shift = 0
            do {
                if (index >= encoded.length) return points
                byte = encoded[index++].code - 63
                result = result or ((byte and 0x1f) shl shift)
                shift += 5
            } while (byte >= 0x20)
            val deltaLon = if ((result and 1) != 0) -(result shr 1) else (result shr 1)
            lon += deltaLon
            points += GeoPoint(lat / 1_000_000.0, lon / 1_000_000.0)
        }
        return points
    }

    suspend fun cameras(point: GeoPoint, radiusMeters: Int = 5_000): List<SpeedCamera> = withContext(Dispatchers.IO) {
        val apiBase = BuildConfig.PILOTNAV_API_BASE_URL.trimEnd('/')
        val request = if (apiBase.isNotBlank()) {
            Request.Builder().url("$apiBase/v1/cameras?lat=${point.latitude}&lon=${point.longitude}&radius_m=$radiusMeters")
                .header("User-Agent", "PilotNav/0.3 Android navigation").build()
        } else {
            val query = "[out:json][timeout:20];(" +
                "node(around:$radiusMeters,${point.latitude},${point.longitude})[\"highway\"=\"speed_camera\"];" +
                "node(around:$radiusMeters,${point.latitude},${point.longitude})[\"enforcement\"=\"maxspeed\"];" +
                ");out body;"
            Request.Builder().url("https://overpass-api.de/api/interpreter")
                .post(okhttp3.FormBody.Builder().add("data", query).build())
                .header("User-Agent", "PilotNav/0.3 Android navigation").build()
        }
        val elements = JSONObject(execute(request)).optJSONArray("elements") ?: JSONArray()
        buildList {
            for (i in 0 until elements.length()) {
                val item = elements.optJSONObject(i) ?: continue
                val lat = item.optDouble("lat", Double.NaN)
                val lon = item.optDouble("lon", Double.NaN)
                if (!lat.isFinite() || !lon.isFinite()) continue
                val tags = item.optJSONObject("tags") ?: JSONObject()
                val direction = tags.optString("camera:direction").takeIf { it.isNotBlank() }
                val directionDegrees = direction?.let {
                    Regex("[0-9]+(?:\\.[0-9]+)?").find(it)?.value?.toDoubleOrNull()
                }?.takeIf { it in 0.0..360.0 }
                val description = direction?.let { "Sabit hız kamerası • yön: $it" } ?: "OSM sabit hız kamerası"
                add(SpeedCamera(item.optString("id"), GeoPoint(lat, lon), description, directionDegrees))
            }
        }.distinctBy { it.id }
    }


    suspend fun roadContext(point: GeoPoint): RoadContext? = withContext(Dispatchers.IO) {
        val apiBase = BuildConfig.PILOTNAV_API_BASE_URL.trimEnd('/')
        val request = if (apiBase.isNotBlank()) {
            Request.Builder().url(
                apiBase + "/v1/road-context?lat=" + point.latitude + "&lon=" + point.longitude + "&radius_m=70"
            ).header("User-Agent", "PilotNav/0.3 Android navigation").build()
        } else {
            val query = "[out:json][timeout:15];way(around:70," +
                point.latitude + "," + point.longitude + ")[\"highway\"];out geom tags;"
            Request.Builder().url("https://overpass-api.de/api/interpreter")
                .post(okhttp3.FormBody.Builder().add("data", query).build())
                .header("User-Agent", "PilotNav/0.3 Android navigation").build()
        }
        val ways = JSONObject(execute(request)).optJSONArray("elements") ?: JSONArray()
        var nearest: JSONObject? = null
        var nearestDistance = Double.MAX_VALUE
        for (i in 0 until ways.length()) {
            val way = ways.optJSONObject(i) ?: continue
            val geometry = way.optJSONArray("geometry") ?: continue
            var wayDistance = Double.MAX_VALUE
            for (j in 0 until geometry.length()) {
                val coordinate = geometry.optJSONObject(j) ?: continue
                val lat = coordinate.optDouble("lat", Double.NaN)
                val lon = coordinate.optDouble("lon", Double.NaN)
                if (!lat.isFinite() || !lon.isFinite()) continue
                val distance = haversineMeters(point.latitude, point.longitude, lat, lon)
                if (distance < wayDistance) wayDistance = distance
            }
            if (wayDistance < nearestDistance) {
                nearestDistance = wayDistance
                nearest = way
            }
        }
        val tags = nearest?.optJSONObject("tags") ?: return@withContext null
        val rawLimit = tags.optString("maxspeed")
        val number = Regex("[0-9]+(?:\\.[0-9]+)?").find(rawLimit)?.value?.toDoubleOrNull()
        val speedLimit = number?.let {
            (if (rawLimit.contains("mph", ignoreCase = true)) it * 1.60934 else it).toInt()
        }?.takeIf { it in 10..200 }
        RoadContext(
            roadName = tags.optString("name").takeIf { it.isNotBlank() },
            highwayClass = tags.optString("highway").takeIf { it.isNotBlank() },
            speedLimitKmh = speedLimit,
            surface = tags.optString("surface").takeIf { it.isNotBlank() },
            smoothness = tags.optString("smoothness").takeIf { it.isNotBlank() }
        )
    }

    private fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val earthRadius = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = kotlin.math.sin(dLat / 2) * kotlin.math.sin(dLat / 2) +
            kotlin.math.cos(Math.toRadians(lat1)) * kotlin.math.cos(Math.toRadians(lat2)) *
            kotlin.math.sin(dLon / 2) * kotlin.math.sin(dLon / 2)
        return 2 * earthRadius * kotlin.math.asin(kotlin.math.sqrt(a))
    }

    private fun execute(request: Request): String {
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Servis hatası: HTTP ${response.code}")
            return response.body?.string() ?: throw IOException("Servis boş yanıt döndürdü.")
        }
    }
}
