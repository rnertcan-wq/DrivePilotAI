package com.pilotnav.model

data class GeoPoint(val latitude: Double, val longitude: Double)
data class PlaceResult(val name: String, val address: String, val point: GeoPoint)
data class RouteOption(
    val points: List<GeoPoint>,
    val distanceMeters: Double,
    val travelTimeSeconds: Double,
    val trafficDelaySeconds: Double,
    val provider: String,
    val trafficAware: Boolean
)
data class SpeedCamera(val id: String, val point: GeoPoint)
data class TrafficFlow(val currentSpeedKmh: Double, val freeFlowSpeedKmh: Double)
