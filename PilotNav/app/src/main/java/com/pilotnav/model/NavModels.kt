package com.pilotnav.model

data class GeoPoint(val latitude: Double, val longitude: Double)

data class PlaceResult(
    val name: String,
    val address: String,
    val point: GeoPoint
)

enum class RoutePreference(
    val title: String,
    val costing: String,
    val shortest: Boolean = false,
    val useTolls: Double = 0.5,
    val useHighways: Double = 0.5,
    val useDistance: Double? = null
) {
    BALANCED("Dengeli", "auto"),
    FASTEST("En hızlı", "auto", useTolls = 0.5, useHighways = 0.8),
    SHORTEST("En kısa", "auto", shortest = true),
    TOLL_FREE("Ücretli yollardan kaçın", "auto", useTolls = 0.0),
    NO_HIGHWAYS("Otoyollardan kaçın", "auto", useHighways = 0.0),
    FUEL_SAVER("Ekonomik rota", "auto", useTolls = 0.0, useHighways = 0.45, useDistance = 0.7),
    MOTORCYCLE("Motosiklet", "motorcycle"),
    TRUCK("Kamyon", "truck")
}

data class RouteManeuver(
    val instruction: String,
    val verbalInstruction: String,
    val distanceMeters: Double,
    val durationSeconds: Double,
    val beginShapeIndex: Int,
    val endShapeIndex: Int,
    val maneuverType: Int,
    val laneHints: List<String> = emptyList()
)

data class RouteOption(
    val points: List<GeoPoint>,
    val distanceMeters: Double,
    val travelTimeSeconds: Double,
    val provider: String,
    val preference: RoutePreference,
    val maneuvers: List<RouteManeuver>,
    val hasToll: Boolean,
    val hasHighway: Boolean,
    val hasFerry: Boolean,
    val trafficAdjusted: Boolean
)

data class SpeedCamera(
    val id: String,
    val point: GeoPoint,
    val description: String = "OpenStreetMap sabit hız kamerası",
    val bearing: Double? = null
)

enum class ReportType(val apiValue: String, val label: String, val lifetimeMinutes: Int) {
    MOBILE_RADAR("mobile_radar", "Mobil radar", 25),
    POLICE("police", "Polis kontrolü", 25),
    ACCIDENT("accident", "Kaza", 120),
    ROADWORK("roadwork", "Yol çalışması", 720),
    HAZARD("hazard", "Yolda tehlike", 60),
    POTHOLE("pothole", "Çukur", 10080),
    ROAD_CLOSURE("road_closure", "Yol kapalı", 360)
}

data class CommunityReport(
    val id: String,
    val type: ReportType,
    val point: GeoPoint,
    val bearing: Double?,
    val createdAtEpochSeconds: Long,
    val expiresAtEpochSeconds: Long,
    val confirmations: Int,
    val dismissals: Int,
    val isLocalOnly: Boolean
) {
    val confidence: Double
        get() = confirmations.toDouble() / (confirmations + dismissals).coerceAtLeast(1)
}

data class RoadContext(
    val roadName: String?,
    val highwayClass: String?,
    val speedLimitKmh: Int?,
    val surface: String?,
    val smoothness: String?
)

data class TrafficCell(
    val point: GeoPoint,
    val bearing: Int,
    val medianSpeedKmh: Double,
    val deviceCount: Int,
    val freshestSampleSeconds: Int
)
