package com.pilotnav.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.os.Build
import android.os.Looper
import android.speech.tts.TextToSpeech
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.android.gms.location.*
import com.pilotnav.data.CommunityRepository
import com.pilotnav.data.NavigationRepository
import com.pilotnav.data.OfflineDownloadProgress
import com.pilotnav.data.OfflineMapRepository
import com.pilotnav.model.*
import com.pilotnav.service.NavigationTrackingService
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.maplibre.android.annotations.Marker
import org.maplibre.android.annotations.MarkerOptions
import org.maplibre.android.annotations.Polyline
import org.maplibre.android.annotations.PolylineOptions
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.roundToInt

private val bg = Color(0xFF0B1220)
private val panel = Color(0xFF121E30)
private val blue = Color(0xFF3B82F6)
private val muted = Color(0xFF9AA8BC)
private val green = Color(0xFF22C55E)
private val amber = Color(0xFFFBBF24)
private val red = Color(0xFFEF4444)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NavigationScreen() {
    val context = LocalContext.current
    val navigation = remember { NavigationRepository() }
    val community = remember { CommunityRepository(context) }
    val offlineMaps = remember(context) { lazy(LazyThreadSafetyMode.NONE) { OfflineMapRepository(context) } }
    val scope = rememberCoroutineScope()
    val preferences = remember { context.getSharedPreferences("pilotnav-settings", 0) }

    var here by remember { mutableStateOf<GeoPoint?>(null) }
    var speedKmh by remember { mutableIntStateOf(0) }
    var heading by remember { mutableFloatStateOf(0f) }
    var locationOn by remember { mutableStateOf(false) }
    var permitted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        )
    }
    var query by remember { mutableStateOf("") }
    var places by remember { mutableStateOf<List<PlaceResult>>(emptyList()) }
    var destination by remember { mutableStateOf<PlaceResult?>(null) }
    var viaStops by remember { mutableStateOf<List<PlaceResult>>(emptyList()) }
    var addingStop by remember { mutableStateOf(false) }
    var routes by remember { mutableStateOf<List<RouteOption>>(emptyList()) }
    var routeIndex by remember { mutableIntStateOf(0) }
    var routePreference by remember { mutableStateOf(RoutePreference.BALANCED) }
    var cameras by remember { mutableStateOf<List<SpeedCamera>>(emptyList()) }
    var reports by remember { mutableStateOf<List<CommunityReport>>(emptyList()) }
    var trafficCells by remember { mutableStateOf<List<TrafficCell>>(emptyList()) }
    var roadContext by remember { mutableStateOf<RoadContext?>(null) }
    var offlineProgress by remember { mutableStateOf<OfflineDownloadProgress?>(null) }
    var shareTraffic by remember { mutableStateOf(preferences.getBoolean("share_traffic", false)) }
    var busy by remember { mutableStateOf(false) }
    var navigating by remember { mutableStateOf(false) }
    var backgroundServiceStarted by remember { mutableStateOf(false) }
    var reportOpen by remember { mutableStateOf(false) }
    var reportsDialog by remember { mutableStateOf(false) }
    var vehicleDialogOpen by remember { mutableStateOf(false) }
    var fuelConsumption by remember { mutableFloatStateOf(preferences.getFloat("fuel_consumption_l_100", 7.0f)) }
    var fuelPrice by remember { mutableFloatStateOf(preferences.getFloat("fuel_price_per_litre", 0.0f)) }
    var fuelConsumptionDraft by remember { mutableStateOf(fuelConsumption.toString()) }
    var fuelPriceDraft by remember { mutableStateOf(if (fuelPrice > 0f) fuelPrice.toString() else "") }
    var savedParkingPoint by remember {
        val lat = preferences.getFloat("parking_lat", Float.NaN)
        val lon = preferences.getFloat("parking_lon", Float.NaN)
        mutableStateOf(if (lat.isFinite() && lon.isFinite()) GeoPoint(lat.toDouble(), lon.toDouble()) else null)
    }
    var lastTripDialogOpen by remember { mutableStateOf(false) }
    var lastTripSummary by remember { mutableStateOf("Henüz tamamlanan bir sürüş kaydı yok.") }
    var status by remember { mutableStateOf("PilotNav hazır. Konumunu aç ve hedefini belirle.") }
    var nextManeuverIndex by remember { mutableIntStateOf(0) }
    var rerouting by remember { mutableStateOf(false) }
    var lastRerouteAt by remember { mutableLongStateOf(0L) }
    var pendingSessionJson by remember { mutableStateOf<String?>(null) }

    val tts = remember { TextToSpeech(context, null) }
    DisposableEffect(tts) { onDispose { tts.shutdown() } }

    val fused = remember(context) { runCatching { LocationServices.getFusedLocationProviderClient(context) }.getOrNull() }
    val locationRequest = remember {
        LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 2_500L)
            .setMinUpdateDistanceMeters(4f).build()
    }
    val locationCallback = remember {
        object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                val location: Location = result.lastLocation ?: return
                here = GeoPoint(location.latitude, location.longitude)
                speedKmh = (location.speed * 3.6f).roundToInt().coerceAtLeast(0)
                if (location.hasBearing()) heading = location.bearing
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        permitted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (permitted) locationOn = true else status = "Konum izni verilmedi."
    }

    val startTrackingService: (String?) -> Unit = { sessionJson ->
        val intent = Intent(context, NavigationTrackingService::class.java)
            .setAction(NavigationTrackingService.ACTION_START)
            .putExtra(NavigationTrackingService.EXTRA_SESSION, sessionJson)
        ContextCompat.startForegroundService(context, intent)
        backgroundServiceStarted = true
    }
    val stopTrackingService = {
        context.startService(
            Intent(context, NavigationTrackingService::class.java)
                .setAction(NavigationTrackingService.ACTION_STOP)
        )
        backgroundServiceStarted = false
    }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        startTrackingService(pendingSessionJson)
        if (!granted) status = "Bildirim izni verilmedi. Android yine de sürüş hizmetini sistem görevlerinde gösterebilir."
    }

    LaunchedEffect(locationOn, permitted, fused) {
        if (locationOn && permitted) {
            val locationClient = fused
            if (locationClient == null) {
                status = "Google Play hizmetleri kullanılamıyor. Harita ve arama yine kullanılabilir."
                return@LaunchedEffect
            }
            try {
                locationClient.lastLocation.addOnSuccessListener { location ->
                    if (location != null) {
                        here = GeoPoint(location.latitude, location.longitude)
                        speedKmh = (location.speed * 3.6f).roundToInt().coerceAtLeast(0)
                        if (location.hasBearing()) heading = location.bearing
                    }
                }
                locationClient.requestLocationUpdates(locationRequest, locationCallback, Looper.getMainLooper())
            } catch (_: SecurityException) {
                status = "Konum izni gerekli."
            } catch (_: RuntimeException) {
                status = "Konum servisi başlatılamadı. Harita ve arama yine kullanılabilir."
            }
        }
    }
    DisposableEffect(locationOn, fused) {
        onDispose { fused?.removeLocationUpdates(locationCallback) }
    }

    // Nearby road intelligence refreshes slowly to respect public OSM service limits.
    LaunchedEffect(locationOn) {
        var lastCameraRefresh = 0L
        var lastRoadRefresh = 0L
        var lastTrafficUpload = 0L
        while (locationOn) {
            val point = here
            if (point != null) {
                val now = System.currentTimeMillis()
                if (now - lastCameraRefresh > 5 * 60 * 1000L) {
                    runCatching { navigation.cameras(point, 5_000) }
                        .onSuccess { cameras = it }
                        .onFailure { status = "Radar verisi şu an alınamadı." }
                    lastCameraRefresh = now
                }
                if (now - lastRoadRefresh > 2 * 60 * 1000L) {
                    runCatching { navigation.roadContext(point) }
                        .onSuccess { roadContext = it }
                    lastRoadRefresh = now
                }
                runCatching { community.nearbyReports(point) }
                    .onSuccess { reports = it }
                if (community.isConnected) {
                    runCatching { community.nearbyTraffic(point) }
                        .onSuccess { trafficCells = it }
                    if (shareTraffic && now - lastTrafficUpload >= 20_000L) {
                        community.submitTrafficSample(point, speedKmh.toDouble(), heading.toDouble())
                        lastTrafficUpload = now
                    }
                }
            }
            delay(30_000L)
        }
    }

    val selectedRoute = routes.getOrNull(routeIndex)

    LaunchedEffect(backgroundServiceStarted, navigating, selectedRoute, cameras, reports, roadContext) {
        if (backgroundServiceStarted && navigating && selectedRoute != null) {
            val session = buildBackgroundSessionJson(selectedRoute, cameras, reports, roadContext?.speedLimitKmh)
            context.startService(
                Intent(context, NavigationTrackingService::class.java)
                    .setAction(NavigationTrackingService.ACTION_UPDATE_SESSION)
                    .putExtra(NavigationTrackingService.EXTRA_SESSION, session)
            )
        }
    }

    // Turn-by-turn guidance, radar warnings and route deviation handling.
    LaunchedEffect(here, navigating, selectedRoute, nextManeuverIndex, trafficCells) {
        val point = here
        val route = selectedRoute
        if (!navigating || point == null || route == null) return@LaunchedEffect

        val nextManeuver = route.maneuvers.getOrNull(nextManeuverIndex)
        if (nextManeuver != null) {
            val shapeIndex = nextManeuver.beginShapeIndex.coerceIn(0, route.points.lastIndex)
            val maneuverPoint = route.points[shapeIndex]
            if (distanceMeters(point, maneuverPoint) <= 240.0) {
                nextManeuverIndex += 1
            }
        }

        val routeDistance = distanceToRouteMeters(point, route.points)
        val now = System.currentTimeMillis()
        if (routeDistance > 120.0 && now - lastRerouteAt > 25_000L && !rerouting) {
            lastRerouteAt = now
            rerouting = true
            status = "Rotadan ayrıldın. Yeni rota hesaplanıyor..."
            runCatching { navigation.routeVia(listOf(point) + viaStops.map { it.point } + listOf(destination?.point ?: return@runCatching emptyList()), routePreference, optimize = viaStops.size >= 2, trafficCells = trafficCells) }
                .onSuccess {
                    if (it.isNotEmpty()) {
                        routes = it
                        routeIndex = 0
                        nextManeuverIndex = 0
                        status = "Yeni rota hazır."
                        speakTurkish(tts, "Rota yeniden hesaplandı.")
                    }
                }
                .onFailure { status = "Rota yenilenemedi. Mevcut rotayı takip et." }
            rerouting = false
        }
    }

    Box(Modifier.fillMaxSize().background(bg)) {
        MapPanel(
            here = here,
            destination = destination?.point,
            viaStops = viaStops.map { it.point },
            heading = heading.toDouble(),
            navigating = navigating,
            route = selectedRoute?.points.orEmpty(),
            cameras = cameras,
            reports = reports,
            trafficCells = trafficCells
        )

        Column(
            Modifier.fillMaxWidth().align(Alignment.TopCenter).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = panel.copy(alpha = 0.97f)),
                elevation = CardDefaults.cardElevation(8.dp)
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("PILOTNAV", color = Color.White, fontWeight = FontWeight.Black, fontSize = 19.sp, letterSpacing = 2.sp)
                            Text("NEXTGEN ROAD INTELLIGENCE", color = muted, fontSize = 8.sp, letterSpacing = 1.2.sp)
                        }
                        Surface(
                            color = if (community.isConnected) green.copy(alpha = 0.14f) else amber.copy(alpha = 0.14f),
                            shape = CircleShape
                        ) {
                            Text(
                                if (community.isConnected) "TOPLULUK AĞI" else "YEREL MOD",
                                color = if (community.isConnected) green else amber,
                                fontSize = 9.sp, fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                            )
                        }
                    }
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        placeholder = { Text("Adres, işletme veya konum ara", color = muted) },
                        trailingIcon = {
                            TextButton(enabled = query.trim().length >= 3 && !busy, onClick = {
                                scope.launch {
                                    busy = true
                                    status = "Konum aranıyor..."
                                    runCatching { navigation.search(query, here) }
                                        .onSuccess {
                                            places = it
                                            status = if (it.isEmpty()) "Sonuç bulunamadı." else it.size.toString() + " sonuç bulundu."
                                        }
                                        .onFailure { status = it.message ?: "Arama başarısız." }
                                    busy = false
                                }
                            }) {
                                if (busy) CircularProgressIndicator(Modifier.size(17.dp), strokeWidth = 2.dp)
                                else Text("ARA", color = blue, fontWeight = FontWeight.Bold)
                            }
                        }
                    )
                    if (destination != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Ara durak: " + viaStops.size, color = muted, fontSize = 10.sp, modifier = Modifier.weight(1f))
                            TextButton(onClick = {
                                addingStop = true
                                query = ""
                                places = emptyList()
                                status = "Ara durak aramak için adres yaz."
                            }) { Text("DURAK EKLE", color = blue, fontSize = 9.sp) }
                            if (viaStops.isNotEmpty()) TextButton(onClick = { viaStops = emptyList(); routes = emptyList() }) {
                                Text("TEMİZLE", color = amber, fontSize = 9.sp)
                            }
                        }
                    }
                    if (places.isNotEmpty()) {
                        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 145.dp)) {
                            items(places) { place ->
                                TextButton(onClick = {
                                    if (navigating) {
                                        tts.stop()
                                        stopTrackingService()
                                    }
                                    if (addingStop) {
                                        viaStops = viaStops + place
                                        addingStop = false
                                        query = ""
                                        status = place.name + " ara durak olarak eklendi."
                                    } else {
                                        destination = place
                                        viaStops = emptyList()
                                        query = place.name
                                        status = place.address
                                    }
                                    places = emptyList()
                                    routes = emptyList()
                                    navigating = false
                                }, modifier = Modifier.fillMaxWidth()) {
                                    Column(Modifier.fillMaxWidth()) {
                                        Text(place.name, color = Color.White, fontWeight = FontWeight.SemiBold)
                                        Text(place.address, color = muted, fontSize = 10.sp, maxLines = 2)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(RoutePreference.entries, key = { it.name }) { option ->
                    FilterChip(
                        selected = routePreference == option,
                        onClick = {
                            routePreference = option
                            routes = emptyList()
                            if (destination != null && here != null) {
                                scope.launch {
                                    busy = true
                                    runCatching { navigation.routeVia(listOf(here!!) + viaStops.map { it.point } + listOf(destination!!.point), option, optimize = viaStops.size >= 2, trafficCells = trafficCells) }
                                        .onSuccess { routes = it; routeIndex = 0; status = option.title + " rota hazır." }
                                        .onFailure { status = it.message ?: "Bu rota hesaplanamadı." }
                                    busy = false
                                }
                            }
                        },
                        label = { Text(option.title, fontSize = 10.sp) }
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = cameras.isNotEmpty(),
                    onClick = {
                        val point = here
                        if (point == null) status = "Önce konumunu aç."
                        else scope.launch {
                            busy = true
                            runCatching { navigation.cameras(point, 8_000) }
                                .onSuccess { cameras = it; status = it.size.toString() + " sabit radar kaydı bulundu. OSM kapsamına bağlıdır." }
                                .onFailure { status = "Radar verisi alınamadı." }
                            busy = false
                        }
                    },
                    label = { Text("Radar " + cameras.size) }
                )
                FilterChip(
                    selected = reportsDialog,
                    onClick = {
                        val point = here
                        if (point == null) status = "Yakın bildirimler için konumunu aç."
                        else scope.launch {
                            reports = community.nearbyReports(point)
                            reportsDialog = true
                        }
                    },
                    label = { Text("Yol bildirimleri " + reports.size) }
                )
                FilterChip(
                    selected = offlineProgress?.isComplete == true,
                    onClick = {
                        val point = here
                        if (point == null) status = "Çevrimdışı harita için önce konumunu aç."
                        else {
                            status = "Yakın bölgenin çevrimdışı haritası hazırlanıyor..."
                            runCatching {
                                offlineMaps.value.downloadAround(point) {
                                    offlineProgress = it
                                    status = it.message
                                }
                            }.onFailure {
                                status = "Çevrimdışı harita başlatılamadı: " + (it.message ?: "bilinmeyen hata")
                            }
                        }
                    },
                    label = { Text(if (offlineProgress?.isComplete == true) "Harita indirildi" else "Haritayı indir") }
                )
                FilterChip(
                    selected = false,
                    onClick = {
                        fuelConsumptionDraft = fuelConsumption.toString()
                        fuelPriceDraft = if (fuelPrice > 0f) fuelPrice.toString() else ""
                        vehicleDialogOpen = true
                    },
                    label = { Text("Araç ayarı") }
                )
                FilterChip(
                    selected = savedParkingPoint != null,
                    onClick = {
                        val point = here
                        if (point == null) {
                            status = "Park yerini kaydetmek için önce konumunu aç."
                        } else {
                            savedParkingPoint = point
                            preferences.edit()
                                .putFloat("parking_lat", point.latitude.toFloat())
                                .putFloat("parking_lon", point.longitude.toFloat())
                                .putLong("parking_saved_at", System.currentTimeMillis())
                                .apply()
                            status = "Park ettiğin konum bu cihaza kaydedildi."
                        }
                    },
                    label = { Text(if (savedParkingPoint == null) "Park yerini kaydet" else "Park yerini güncelle") }
                )
                if (savedParkingPoint != null) {
                    FilterChip(
                        selected = false,
                        onClick = {
                            if (navigating) {
                                tts.stop()
                                stopTrackingService()
                                navigating = false
                            }
                            destination = PlaceResult("Park ettiğim yer", "Bu cihaza kaydedilen park konumu", savedParkingPoint!!)
                            viaStops = emptyList()
                            routes = emptyList()
                            status = "Park yerine rota hazırlayabilirsin."
                        },
                        label = { Text("Park yerine git") }
                    )
                }
                FilterChip(
                    selected = false,
                    onClick = {
                        val trip = context.getSharedPreferences("pilotnav-background", 0)
                        val ended = trip.getLong("last_trip_ended_at", 0L)
                        if (ended == 0L) {
                            lastTripSummary = "Henüz tamamlanan bir sürüş kaydı yok."
                        } else {
                            val distance = trip.getFloat("last_trip_distance_km", 0f)
                            val duration = trip.getLong("last_trip_duration_seconds", 0L)
                            val average = trip.getFloat("last_trip_average_speed", 0f)
                            val maximum = trip.getFloat("last_trip_max_speed", 0f)
                            val hours = duration / 3600L
                            val minutes = (duration % 3600L) / 60L
                            lastTripSummary = "Mesafe: " + String.format(Locale("tr", "TR"), "%.1f km", distance) +
                                "\nSüre: " + hours + " sa " + minutes + " dk" +
                                "\nOrtalama hız: " + String.format(Locale("tr", "TR"), "%.0f km/sa", average) +
                                "\nEn yüksek hız: " + String.format(Locale("tr", "TR"), "%.0f km/sa", maximum)
                        }
                        lastTripDialogOpen = true
                    },
                    label = { Text("Son sürüş") }
                )
                FilterChip(
                    selected = locationOn,
                    onClick = {
                        if (permitted) locationOn = !locationOn
                        else permissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                    },
                    label = { Text(if (locationOn) "Konum açık" else "Konumum") }
                )
            }
        }

        Card(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = panel.copy(alpha = 0.98f)),
            elevation = CardDefaults.cardElevation(10.dp)
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(if (navigating) "NAVİGASYON AKTİF" else "SÜRÜŞ KOKPİTİ", color = blue, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        Text(destination?.name ?: "Bir hedef seç", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(speedKmh.toString(), color = Color.White, fontWeight = FontWeight.Black, fontSize = 28.sp)
                        Text("km/sa", color = muted, fontSize = 10.sp)
                        Text(roadContext?.speedLimitKmh?.let { "Sınır: " + it } ?: "Sınır: bilinmiyor", color = if (roadContext?.speedLimitKmh != null) amber else muted, fontSize = 9.sp)
                    }
                }

                if (selectedRoute != null) {
                    val estimatedFuelLitres = selectedRoute.distanceMeters / 1000.0 * fuelConsumption.toDouble() / 100.0
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Metric("MESAFE", distanceText(selectedRoute.distanceMeters))
                        Metric("SÜRE", durationText(selectedRoute.travelTimeSeconds))
                        Metric("YAKIT", String.format(Locale("tr", "TR"), "%.1f L", estimatedFuelLitres))
                        if (fuelPrice > 0f) {
                            Metric("TAHMİNİ TUTAR", String.format(Locale("tr", "TR"), "%.0f TL", estimatedFuelLitres * fuelPrice))
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                        RouteTag(if (selectedRoute.hasToll) "Ücretli yol" else "Ücretsiz", if (selectedRoute.hasToll) amber else green)
                        if (selectedRoute.hasHighway) RouteTag("Otoyol", blue)
                        if (selectedRoute.hasFerry) RouteTag("Feribot", amber)
                        if (selectedRoute.trafficAdjusted) RouteTag("Topluluk trafiği", green)
                        roadContext?.surface?.let { RouteTag(it, muted) }
                        Text(selectedRoute.provider, color = muted, fontSize = 8.sp)
                    }
                    selectedRoute.maneuvers.getOrNull(nextManeuverIndex)?.let {
                        Text(it.instruction, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 2)
                        if (it.laneHints.isNotEmpty()) Text("Şerit: " + it.laneHints.joinToString(" / "), color = Color(0xFF93C5FD), fontSize = 10.sp)
                    }
                    if (routes.size > 1) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            items(routes.indices.toList()) { index ->
                                FilterChip(
                                    selected = routeIndex == index,
                                    onClick = { routeIndex = index; nextManeuverIndex = 0 },
                                    label = { Text("Alternatif " + (index + 1) + " · " + durationText(routes[index].travelTimeSeconds)) }
                                )
                            }
                        }
                    }
                    Text(fuelConsumption.toString() + " L/100 km araç tüketimiyle yaklaşık hesap. Yakıt fiyatı: " + if (fuelPrice > 0f) String.format(Locale("tr", "TR"), "%.2f TL/L", fuelPrice) else "ayarlanmadı", color = muted, fontSize = 8.sp)
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Anonim trafik paylaşımı", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            if (!community.isConnected) "Topluluk sunucusu bağlanınca kullanılabilir."
                            else "Yalnızca açıkça izin verdiğinde yaklaşık hız hücresi gönderilir.",
                            color = muted, fontSize = 8.sp
                        )
                    }
                    Switch(
                        checked = shareTraffic,
                        enabled = community.isConnected,
                        onCheckedChange = {
                            shareTraffic = it
                            preferences.edit().putBoolean("share_traffic", it).apply()
                        }
                    )
                }
                if (trafficCells.isNotEmpty()) {
                    Text("Topluluk trafiği: " + trafficCells.size + " doğrulanmış yol hücresi", color = green, fontSize = 10.sp)
                } else {
                    Text("Canlı trafik: yeterli topluluk verisi yok", color = amber, fontSize = 10.sp)
                }

                offlineProgress?.let { progress ->
                    Text(progress.message, color = if (progress.failed) amber else green, fontSize = 9.sp, maxLines = 2)
                }
                Text(status, color = muted, fontSize = 9.sp, maxLines = 2)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            val start = here
                            val end = destination?.point
                            if (start == null || end == null) status = "Rota için konumunu aç ve hedef seç."
                            else scope.launch {
                                busy = true
                                status = "Valhalla rota motoru hesaplıyor..."
                                runCatching { navigation.routeVia(listOf(start) + viaStops.map { it.point } + listOf(end), routePreference, optimize = viaStops.size >= 2, trafficCells = trafficCells) }
                                    .onSuccess {
                                        routes = it
                                        routeIndex = 0
                                        nextManeuverIndex = 0
                                        status = it.size.toString() + " rota seçeneği hazır."
                                    }
                                    .onFailure { status = it.message ?: "Rota hesaplanamadı." }
                                busy = false
                            }
                        },
                        enabled = destination != null && here != null && !busy,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = blue)
                    ) {
                        if (busy) CircularProgressIndicator(Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
                        else Text("ROTA HESAPLA", fontWeight = FontWeight.Bold)
                    }
                    Button(
                        onClick = {
                            if (selectedRoute == null) status = "Önce rota hesapla."
                            else {
                                navigating = !navigating
                                if (navigating) {
                                    nextManeuverIndex = 0
                                    pendingSessionJson = selectedRoute?.let { buildBackgroundSessionJson(it, cameras, reports, roadContext?.speedLimitKmh) }
                                    if (Build.VERSION.SDK_INT >= 33 &&
                                        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                                    ) {
                                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    } else {
                                        startTrackingService(pendingSessionJson)
                                    }
                                    status = "Sesli yönlendirme, radar uyarıları ve arka plan konum takibi etkin."
                                } else {
                                    tts.stop()
                                    stopTrackingService()
                                    status = "Navigasyon durduruldu."
                                }
                            }
                        },
                        enabled = selectedRoute != null,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = if (navigating) red else green)
                    ) {
                        Text(if (navigating) "DURDUR" else "BAŞLAT", fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = { reportOpen = true },
                        shape = RoundedCornerShape(14.dp)
                    ) { Text("BİLDİR") }
                }
                Text("© OpenStreetMap contributors • MapLibre • Valhalla", color = muted, fontSize = 8.sp)
            }
        }

        if (lastTripDialogOpen) {
            AlertDialog(
                onDismissRequest = { lastTripDialogOpen = false },
                title = { Text("Son sürüş özeti") },
                text = { Text(lastTripSummary, color = Color.White) },
                confirmButton = {
                    TextButton(onClick = { lastTripDialogOpen = false }) { Text("Kapat") }
                }
            )
        }

        if (vehicleDialogOpen) {
            AlertDialog(
                onDismissRequest = { vehicleDialogOpen = false },
                title = { Text("Araç ve yakıt ayarları") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = fuelConsumptionDraft,
                            onValueChange = { fuelConsumptionDraft = it },
                            label = { Text("Ortalama tüketim (L/100 km)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                        )
                        OutlinedTextField(
                            value = fuelPriceDraft,
                            onValueChange = { fuelPriceDraft = it },
                            label = { Text("Yakıt fiyatı (TL/L)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                        )
                        Text("Rota maliyeti, girdiğin araç tüketimi ve yakıt fiyatıyla tahmin edilir. Gerçek tüketim trafik, yük ve sürüşe göre değişir.", color = muted, fontSize = 10.sp)
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        val consumption = fuelConsumptionDraft.replace(",", ".").toFloatOrNull()
                        val price = if (fuelPriceDraft.isBlank()) 0f else fuelPriceDraft.replace(",", ".").toFloatOrNull()
                        if (consumption != null && consumption in 1f..50f) {
                            fuelConsumption = consumption
                            preferences.edit().putFloat("fuel_consumption_l_100", consumption).apply()
                        }
                        if (price != null && price in 0f..500f) {
                            fuelPrice = price
                            preferences.edit().putFloat("fuel_price_per_litre", price).apply()
                        }
                        vehicleDialogOpen = false
                    }) { Text("Kaydet") }
                },
                dismissButton = { TextButton(onClick = { vehicleDialogOpen = false }) { Text("İptal") } }
            )
        }

        if (reportsDialog) {
            AlertDialog(
                onDismissRequest = { reportsDialog = false },
                title = { Text("Yakındaki yol bildirimleri") },
                text = {
                    if (reports.isEmpty()) {
                        Text("Bu bölgede henüz aktif topluluk bildirimi yok.")
                    } else {
                        LazyColumn(Modifier.heightIn(max = 340.dp)) {
                            items(reports, key = { it.id }) { report ->
                                Column(Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
                                    Text(report.type.label, color = Color.White, fontWeight = FontWeight.Bold)
                                    val remaining = ((report.expiresAtEpochSeconds - System.currentTimeMillis() / 1000L) / 60L).coerceAtLeast(0)
                                    Text(
                                        (if (report.isLocalOnly) "Yalnızca bu cihazda" else "Topluluk bildirimi") +
                                            " · " + remaining + " dk kaldı · " +
                                            report.confirmations + " doğrulama",
                                        color = muted, fontSize = 9.sp
                                    )
                                    if (!report.isLocalOnly && community.isConnected) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            TextButton(onClick = {
                                                scope.launch {
                                                    val accepted = community.voteReport(report.id, true)
                                                    val point = here
                                                    if (point != null) reports = community.nearbyReports(point)
                                                    status = if (accepted) "Bildirim doğrulandı." else "Bu bildirim için oy kullanılamadı."
                                                }
                                            }) { Text("DOĞRULA", color = green, fontSize = 9.sp) }
                                            TextButton(onClick = {
                                                scope.launch {
                                                    val accepted = community.voteReport(report.id, false)
                                                    val point = here
                                                    if (point != null) reports = community.nearbyReports(point)
                                                    status = if (accepted) "Bildirim yanlış olarak işaretlendi." else "Bu bildirim için oy kullanılamadı."
                                                }
                                            }) { Text("YANLIŞ", color = amber, fontSize = 9.sp) }
                                        }
                                    }
                                }
                                Divider(color = Color.White.copy(alpha = 0.08f))
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { reportsDialog = false }) { Text("Kapat") } }
            )
        }

        if (reportOpen) {
            AlertDialog(
                onDismissRequest = { reportOpen = false },
                title = { Text("Yol bildirimi") },
                text = {
                    Column {
                        ReportType.entries.forEach { type ->
                            TextButton(
                                onClick = {
                                    val point = here
                                    if (point == null) {
                                        status = "Bildirim için önce konumunu aç."
                                    } else {
                                        scope.launch {
                                            val report = community.createReport(type, point, heading.toDouble())
                                            reports = community.nearbyReports(point)
                                            status = if (report.isLocalOnly) {
                                                "Bildirim bu cihazda kaydedildi. Topluluk sunucusu bağlanınca paylaşılabilir."
                                            } else {
                                                type.label + " bildirimi topluluğa gönderildi."
                                            }
                                        }
                                    }
                                    reportOpen = false
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text(type.label, color = Color.White)
                                    Spacer(Modifier.weight(1f))
                                    Text(type.lifetimeMinutes.toString() + " dk", color = muted, fontSize = 9.sp)
                                }
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { reportOpen = false }) { Text("Kapat") } }
            )
        }
    }
}

@Composable
private fun Metric(label: String, value: String) {
    Column {
        Text(label, color = muted, fontSize = 8.sp, fontWeight = FontWeight.Bold)
        Text(value, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun RouteTag(text: String, color: Color) {
    Surface(color = color.copy(alpha = 0.14f), shape = CircleShape) {
        Text(text, color = color, fontSize = 8.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp))
    }
}

@Composable
private fun MapPanel(
    here: GeoPoint?,
    destination: GeoPoint?,
    viaStops: List<GeoPoint>,
    heading: Double,
    navigating: Boolean,
    route: List<GeoPoint>,
    cameras: List<SpeedCamera>,
    reports: List<CommunityReport>,
    trafficCells: List<TrafficCell>
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val view = remember(context) { MapView(context).apply { onCreate(null) } }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var currentMarker by remember { mutableStateOf<Marker?>(null) }
    var destinationMarker by remember { mutableStateOf<Marker?>(null) }
    val viaMarkers = remember { mutableStateListOf<Marker>() }
    var routeLine by remember { mutableStateOf<Polyline?>(null) }
    val cameraMarkers = remember { mutableStateListOf<Marker>() }
    val reportMarkers = remember { mutableStateListOf<Marker>() }
    val trafficMarkers = remember { mutableStateListOf<Marker>() }

    AndroidView(
        factory = {
            view.apply {
                getMapAsync { ready ->
                    ready.setStyle(Style.Builder().fromUri("https://tiles.openfreemap.org/styles/liberty")) {
                        map = ready
                        ready.uiSettings.isCompassEnabled = true
                        ready.uiSettings.isLogoEnabled = false
                        ready.uiSettings.isAttributionEnabled = true
                        ready.cameraPosition = org.maplibre.android.camera.CameraPosition.Builder()
                            .target(LatLng(39.0, 35.0)).zoom(5.0).build()
                    }
                }
            }
        },
        modifier = Modifier.fillMaxSize()
    )

    DisposableEffect(view, owner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> view.onStart()
                Lifecycle.Event.ON_RESUME -> view.onResume()
                Lifecycle.Event.ON_PAUSE -> view.onPause()
                Lifecycle.Event.ON_STOP -> view.onStop()
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            view.onDestroy()
        }
    }

    LaunchedEffect(here, map, heading, navigating) {
        val ready = map ?: return@LaunchedEffect
        val point = here ?: return@LaunchedEffect
        val ll = LatLng(point.latitude, point.longitude)
        currentMarker?.let { ready.removeMarker(it) }
        currentMarker = ready.addMarker(MarkerOptions().position(ll).title("Konumum"))
        val camera = org.maplibre.android.camera.CameraPosition.Builder()
            .target(ll)
            .zoom(if (navigating) 17.0 else 15.0)
            .bearing(if (navigating) heading else 0.0)
            .tilt(if (navigating) 48.0 else 0.0)
            .build()
        ready.animateCamera(CameraUpdateFactory.newCameraPosition(camera))
    }

    LaunchedEffect(destination, map) {
        val ready = map ?: return@LaunchedEffect
        destinationMarker?.let { ready.removeMarker(it) }
        destination?.let {
            destinationMarker = ready.addMarker(MarkerOptions()
                .position(LatLng(it.latitude, it.longitude)).title("Varış noktası"))
        }
    }

    LaunchedEffect(viaStops, map) {
        val ready = map ?: return@LaunchedEffect
        viaMarkers.forEach { ready.removeMarker(it) }
        viaMarkers.clear()
        viaStops.forEachIndexed { index, point ->
            viaMarkers += ready.addMarker(MarkerOptions().position(LatLng(point.latitude, point.longitude))
                .title("Ara durak " + (index + 1)))
        }
    }

    LaunchedEffect(route, map) {
        val ready = map ?: return@LaunchedEffect
        routeLine?.let { ready.removePolyline(it) }
        if (route.size >= 2) {
            routeLine = ready.addPolyline(
                PolylineOptions().addAll(route.map { LatLng(it.latitude, it.longitude) })
                    .color(android.graphics.Color.rgb(37, 99, 235)).width(7f)
            )
        }
    }

    LaunchedEffect(cameras, map) {
        val ready = map ?: return@LaunchedEffect
        cameraMarkers.forEach { ready.removeMarker(it) }
        cameraMarkers.clear()
        cameras.forEach { camera ->
            cameraMarkers += ready.addMarker(
                MarkerOptions().position(LatLng(camera.point.latitude, camera.point.longitude))
                    .title("Sabit hız kamerası").snippet(camera.description)
            )
        }
    }

    LaunchedEffect(reports, map) {
        val ready = map ?: return@LaunchedEffect
        reportMarkers.forEach { ready.removeMarker(it) }
        reportMarkers.clear()
        reports.forEach { report ->
            reportMarkers += ready.addMarker(
                MarkerOptions().position(LatLng(report.point.latitude, report.point.longitude))
                    .title(report.type.label)
                    .snippet(if (report.isLocalOnly) "Yalnızca bu cihazda" else "Topluluk bildirimi")
            )
        }
    }

    LaunchedEffect(trafficCells, map) {
        val ready = map ?: return@LaunchedEffect
        trafficMarkers.forEach { ready.removeMarker(it) }
        trafficMarkers.clear()
        trafficCells.forEach { cell ->
            trafficMarkers += ready.addMarker(
                MarkerOptions().position(LatLng(cell.point.latitude, cell.point.longitude))
                    .title("Topluluk trafik hızı: " + cell.medianSpeedKmh.roundToInt() + " km/sa")
                    .snippet(cell.deviceCount.toString() + " farklı cihazdan veri")
            )
        }
    }
}


private fun buildBackgroundSessionJson(
    route: RouteOption,
    cameras: List<SpeedCamera>,
    reports: List<CommunityReport>,
    speedLimitKmh: Int?
): String {
    val points = JSONArray()
    route.points.forEach { point ->
        points.put(JSONObject().put("lat", point.latitude).put("lon", point.longitude))
    }
    val maneuvers = JSONArray()
    route.maneuvers.forEach { maneuver ->
        val point = route.points.getOrNull(maneuver.beginShapeIndex) ?: return@forEach
        maneuvers.put(
            JSONObject()
                .put("instruction", maneuver.verbalInstruction.ifBlank { maneuver.instruction })
                .put("lat", point.latitude)
                .put("lon", point.longitude)
        )
    }
    val cameraArray = JSONArray()
    cameras.forEach { camera ->
        cameraArray.put(
            JSONObject()
                .put("id", camera.id)
                .put("type", "camera")
                .put("lat", camera.point.latitude)
                .put("lon", camera.point.longitude)
                .put("bearing", camera.bearing ?: JSONObject.NULL)
        )
    }
    val now = System.currentTimeMillis() / 1000L
    val reportArray = JSONArray()
    reports.filter { it.expiresAtEpochSeconds > now }.forEach { report ->
        reportArray.put(
            JSONObject()
                .put("id", report.id)
                .put("type", report.type.apiValue)
                .put("lat", report.point.latitude)
                .put("lon", report.point.longitude)
                .put("bearing", report.bearing ?: JSONObject.NULL)
        )
    }
    return JSONObject()
        .put("points", points)
        .put("maneuvers", maneuvers)
        .put("cameras", cameraArray)
        .put("reports", reportArray)
        .put("speed_limit", speedLimitKmh ?: JSONObject.NULL)
        .toString()
}

private fun speakTurkish(tts: TextToSpeech, text: String) {
    runCatching {
        tts.language = Locale("tr", "TR")
        tts.speak(text, TextToSpeech.QUEUE_ADD, null, "pilotnav-" + System.currentTimeMillis())
    }
}

private fun distanceMeters(a: GeoPoint, b: GeoPoint): Double {
    val result = FloatArray(1)
    android.location.Location.distanceBetween(a.latitude, a.longitude, b.latitude, b.longitude, result)
    return result[0].toDouble()
}

private fun distanceToRouteMeters(point: GeoPoint, route: List<GeoPoint>): Double {
    if (route.isEmpty()) return Double.MAX_VALUE
    var minimum = Double.MAX_VALUE
    route.forEach { candidate ->
        val distance = distanceMeters(point, candidate)
        if (distance < minimum) minimum = distance
    }
    return minimum
}

private fun angularDifference(a: Double, b: Double): Double {
    val difference = kotlin.math.abs((a - b) % 360.0)
    return minOf(difference, 360.0 - difference)
}

private fun distanceText(meters: Double): String =
    if (meters >= 1_000) String.format(Locale("tr", "TR"), "%.1f km", meters / 1_000.0)
    else meters.roundToInt().toString() + " m"

private fun durationText(seconds: Double): String {
    val minutes = (seconds / 60.0).roundToInt().coerceAtLeast(1)
    val hours = minutes / 60
    val remainder = minutes % 60
    return if (hours > 0) hours.toString() + " sa " + remainder + " dk" else minutes.toString() + " dk"
}
