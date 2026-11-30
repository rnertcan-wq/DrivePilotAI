package com.pilotnav.ui

import android.Manifest
import android.content.pm.PackageManager
import android.location.Location
import android.os.Looper
import android.speech.tts.TextToSpeech
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.android.gms.location.*
import com.pilotnav.BuildConfig
import com.pilotnav.data.NavigationRepository
import com.pilotnav.model.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.maplibre.android.annotations.*
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.sources.RasterSource
import org.maplibre.android.style.sources.TileSet
import java.util.Locale
import kotlin.math.roundToInt

private val bg = Color(0xFF101827)
private val panel = Color(0xFF172235)
private val blue = Color(0xFF3B82F6)
private val muted = Color(0xFF9AA8BC)
private val green = Color(0xFF22C55E)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NavigationScreen() {
    val context = LocalContext.current
    val repo = remember { NavigationRepository() }
    val scope = rememberCoroutineScope()
    var here by remember { mutableStateOf<GeoPoint?>(null) }
    var speed by remember { mutableIntStateOf(0) }
    var locationOn by remember { mutableStateOf(false) }
    var permitted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED)
    }
    var query by remember { mutableStateOf("") }
    var places by remember { mutableStateOf<List<PlaceResult>>(emptyList()) }
    var destination by remember { mutableStateOf<PlaceResult?>(null) }
    var routes by remember { mutableStateOf<List<RouteOption>>(emptyList()) }
    var routeIndex by remember { mutableIntStateOf(0) }
    var cameras by remember { mutableStateOf<List<SpeedCamera>>(emptyList()) }
    var flow by remember { mutableStateOf<TrafficFlow?>(null) }
    var trafficLayer by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var navigating by remember { mutableStateOf(false) }
    var reportOpen by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Konumunu aç ve varış noktanı ara.") }

    val fused = remember { LocationServices.getFusedLocationProviderClient(context) }
    val request = remember { LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 3_000L).setMinUpdateDistanceMeters(5f).build() }
    val callback = remember {
        object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                val l: Location = result.lastLocation ?: return
                here = GeoPoint(l.latitude, l.longitude)
                speed = (l.speed * 3.6f).roundToInt().coerceAtLeast(0)
            }
        }
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grant ->
        permitted = grant[Manifest.permission.ACCESS_FINE_LOCATION] == true || grant[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (permitted) locationOn = true else status = "Konum izni verilmedi."
    }
    LaunchedEffect(locationOn, permitted) {
        if (locationOn && permitted) {
            try {
                fused.lastLocation.addOnSuccessListener { l ->
                    if (l != null) { here = GeoPoint(l.latitude, l.longitude); speed = (l.speed * 3.6f).roundToInt().coerceAtLeast(0) }
                }
                fused.requestLocationUpdates(request, callback, Looper.getMainLooper())
            } catch (_: SecurityException) { status = "Konum izni gerekli." }
        }
    }
    DisposableEffect(locationOn) { onDispose { fused.removeLocationUpdates(callback) } }
    val tts = remember { TextToSpeech(context) {} }
    DisposableEffect(tts) { onDispose { tts.shutdown() } }

    LaunchedEffect(locationOn, repo.hasTomTomKey) {
        while (locationOn) {
            val p = here
            if (p != null && repo.hasTomTomKey) runCatching { repo.traffic(p) }
                .onSuccess { flow = it }
                .onFailure { status = "Trafik alınamadı: " + it.message }
            delay(45_000L)
        }
    }

    val selected = routes.getOrNull(routeIndex)
    Box(Modifier.fillMaxSize().background(bg)) {
        MapPanel(here, destination?.point, selected?.points.orEmpty(), cameras, trafficLayer && repo.hasTomTomKey)

        Column(Modifier.fillMaxWidth().align(Alignment.TopCenter).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Card(shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = panel.copy(alpha = 0.97f))) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("PILOTNAV", color = Color.White, fontWeight = FontWeight.Black, fontSize = 19.sp, letterSpacing = 2.sp)
                            Text("AKILLI NAVİGASYON", color = muted, fontSize = 9.sp, letterSpacing = 1.5.sp)
                        }
                        Text(if (repo.hasTomTomKey) "CANLI TRAFİK" else "API ANAHTARI YOK",
                            color = if (repo.hasTomTomKey) green else Color(0xFFFBBF24), fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    }
                    OutlinedTextField(
                        value = query, onValueChange = { query = it }, modifier = Modifier.fillMaxWidth(),
                        singleLine = true, shape = RoundedCornerShape(14.dp),
                        placeholder = { Text("Nereye gidiyoruz?") },
                        trailingIcon = {
                            TextButton(enabled = query.trim().length >= 3 && !busy, onClick = {
                                scope.launch {
                                    busy = true
                                    runCatching { repo.search(query) }
                                        .onSuccess { places = it; status = it.size.toString() + " sonuç bulundu." }
                                        .onFailure { status = it.message ?: "Arama başarısız." }
                                    busy = false
                                }
                            }) { if (busy) CircularProgressIndicator(Modifier.size(18.dp)) else Text("ARA") }
                        }
                    )
                    if (places.isNotEmpty()) LazyColumn(Modifier.height(140.dp)) {
                        items(places) { place ->
                            TextButton(onClick = {
                                destination = place
                                query = place.name
                                places = emptyList()
                                routes = emptyList()
                                status = place.address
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
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = trafficLayer, onClick = {
                    if (repo.hasTomTomKey) trafficLayer = !trafficLayer else status = "Canlı trafik için TomTom API anahtarı ekle."
                }, label = { Text("Trafik") })
                FilterChip(selected = cameras.isNotEmpty(), onClick = {
                    val p = here
                    if (p == null) status = "Önce konumunu aç."
                    else scope.launch {
                        busy = true
                        runCatching { repo.cameras(p) }
                            .onSuccess { cameras = it; status = it.size.toString() + " sabit kamera bulundu (OSM kaydı)." }
                            .onFailure { status = "Radar verisi alınamadı: " + it.message }
                        busy = false
                    }
                }, label = { Text("Sabit radar") })
                FilterChip(selected = locationOn, onClick = {
                    if (permitted) locationOn = !locationOn
                    else permissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                }, label = { Text(if (locationOn) "Konum açık" else "Konumum") })
            }
        }

        Card(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp),
            shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = panel.copy(alpha = 0.98f))) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(if (navigating) "NAVİGASYON AKTİF" else "YOLCULUK", color = blue, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        Text(destination?.name ?: "Bir hedef seç", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(speed.toString(), color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Black)
                        Text("km/sa", color = muted, fontSize = 10.sp)
                    }
                }
                if (selected != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Info("MESAFE", distanceText(selected.distanceMeters))
                        Info("SÜRE", durationText(selected.travelTimeSeconds))
                        Info("TRAFİK", if (selected.trafficAware) durationText(selected.trafficDelaySeconds) else "Yok")
                    }
                    Text(if (selected.trafficAware) "TomTom canlı trafik rotası" else "OSRM demo rotası • canlı trafik yok",
                        color = if (selected.trafficAware) green else Color(0xFFFBBF24), fontSize = 10.sp)
                    if (routes.size > 1) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        routes.forEachIndexed { i, r ->
                            FilterChip(selected = routeIndex == i, onClick = { routeIndex = i },
                                label = { Text("Rota " + (i + 1) + " · " + durationText(r.travelTimeSeconds)) })
                        }
                    }
                }
                flow?.let { Text("Yakın yol hızı: " + it.currentSpeedKmh.roundToInt() + " km/sa (serbest akış " + it.freeFlowSpeedKmh.roundToInt() + ")",
                    color = Color(0xFF93C5FD), fontSize = 10.sp) }
                Text(status, color = muted, fontSize = 10.sp, maxLines = 2)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        val start = here
                        val end = destination?.point
                        if (start == null || end == null) status = "Konumunu aç ve hedef seç."
                        else scope.launch {
                            busy = true
                            runCatching { repo.route(start, end) }
                                .onSuccess { routes = it; routeIndex = 0; status = it.size.toString() + " rota bulundu." }
                                .onFailure { status = it.message ?: "Rota hesaplanamadı." }
                            busy = false
                        }
                    }, enabled = here != null && destination != null && !busy,
                        modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = blue)) {
                        Text(if (busy) "HESAPLANIYOR" else "ROTA OLUŞTUR")
                    }
                    Button(onClick = {
                        val r = selected
                        if (r == null) status = "Önce rota oluştur."
                        else {
                            navigating = !navigating
                            if (navigating) {
                                tts.language = Locale("tr", "TR")
                                tts.speak("Navigasyon başladı.", TextToSpeech.QUEUE_FLUSH, null, "pilotnav-start")
                                status = "İlk sürüm: konum takibi uygulama açıkken çalışır."
                            } else { tts.stop(); status = "Navigasyon durduruldu." }
                        }
                    }, enabled = selected != null, colors = ButtonDefaults.buttonColors(containerColor = green)) {
                        Text(if (navigating) "DURDUR" else "BAŞLAT")
                    }
                }
                Text("© OpenStreetMap contributors • OpenFreeMap • Trafik: TomTom", color = muted, fontSize = 8.sp)
            }
        }

        TextButton(onClick = { reportOpen = true },
            modifier = Modifier.align(Alignment.CenterEnd).padding(bottom = 235.dp)) { Text("BİLDİR", color = Color.White) }
        if (reportOpen) AlertDialog(
            onDismissRequest = { reportOpen = false },
            title = { Text("Yol bildirimi") },
            text = { Column { listOf("Kaza", "Yol çalışması", "Tehlike", "Mobil radar").forEach { type ->
                TextButton(onClick = {
                    status = type + " seçildi. Paylaşımlı bildirim sunucusu henüz bağlı değil."
                    reportOpen = false
                }) { Text(type) }
            } } },
            confirmButton = { TextButton(onClick = { reportOpen = false }) { Text("Kapat") } }
        )
    }
}

@Composable
private fun Info(label: String, value: String) {
    Column { Text(label, color = muted, fontSize = 8.sp); Text(value, color = Color.White, fontWeight = FontWeight.Bold) }
}

@Composable
private fun MapPanel(here: GeoPoint?, destination: GeoPoint?, route: List<GeoPoint>, cameras: List<SpeedCamera>, traffic: Boolean) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val view = remember { MapView(context) }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    var currentMarker by remember { mutableStateOf<Marker?>(null) }
    var destinationMarker by remember { mutableStateOf<Marker?>(null) }
    var line by remember { mutableStateOf<Polyline?>(null) }
    val cameraMarkers = remember { mutableStateListOf<Marker>() }

    AndroidView(factory = {
        view.apply {
            onCreate(null)
            getMapAsync { m ->
                m.setStyle(Style.Builder().fromUri("https://tiles.openfreemap.org/styles/liberty")) { s ->
                    map = m
                    style = s
                    m.uiSettings.isCompassEnabled = true
                    m.uiSettings.isLogoEnabled = false
                    m.uiSettings.isAttributionEnabled = true
                    m.cameraPosition = org.maplibre.android.camera.CameraPosition.Builder().target(LatLng(39.0, 35.0)).zoom(5.0).build()
                }
            }
        }
    }, modifier = Modifier.fillMaxSize())
    DisposableEffect(view, owner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> view.onStart()
                Lifecycle.Event.ON_RESUME -> view.onResume()
                Lifecycle.Event.ON_PAUSE -> view.onPause()
                Lifecycle.Event.ON_STOP -> view.onStop()
                Lifecycle.Event.ON_DESTROY -> view.onDestroy()
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(here, map) {
        val m = map ?: return@LaunchedEffect
        val p = here ?: return@LaunchedEffect
        val ll = LatLng(p.latitude, p.longitude)
        currentMarker?.let { m.removeMarker(it) }
        currentMarker = m.addMarker(MarkerOptions().position(ll).title("Konumum"))
        m.animateCamera(CameraUpdateFactory.newLatLngZoom(ll, 15.0))
    }
    LaunchedEffect(destination, map) {
        val m = map ?: return@LaunchedEffect
        destinationMarker?.let { m.removeMarker(it) }
        destination?.let { destinationMarker = m.addMarker(MarkerOptions().position(LatLng(it.latitude, it.longitude)).title("Varış")) }
    }
    LaunchedEffect(route, map) {
        val m = map ?: return@LaunchedEffect
        line?.let { m.removePolyline(it) }
        if (route.size > 1) line = m.addPolyline(PolylineOptions().addAll(route.map { LatLng(it.latitude, it.longitude) })
            .color(android.graphics.Color.rgb(37, 99, 235)).width(7f))
    }
    LaunchedEffect(cameras, map) {
        val m = map ?: return@LaunchedEffect
        cameraMarkers.forEach { m.removeMarker(it) }
        cameraMarkers.clear()
        cameras.forEach { camera -> cameraMarkers += m.addMarker(MarkerOptions().position(LatLng(camera.point.latitude, camera.point.longitude)).title("Sabit hız kamerası")) }
    }
    LaunchedEffect(traffic, style) {
        val s = style ?: return@LaunchedEffect
        val sourceId = "pilotnav-traffic"
        val layerId = "pilotnav-traffic-layer"
        if (traffic && BuildConfig.TOMTOM_API_KEY.isNotBlank()) {
            if (s.getSource(sourceId) == null) {
                val ts = TileSet("2.0.0", "https://api.tomtom.com/traffic/map/4/tile/flow/relative/{z}/{x}/{y}.png?key=" + BuildConfig.TOMTOM_API_KEY)
                s.addSource(RasterSource(sourceId, ts, 256))
            }
            if (s.getLayer(layerId) == null) s.addLayer(RasterLayer(layerId, sourceId).withProperties(PropertyFactory.rasterOpacity(0.72f)))
        } else {
            if (s.getLayer(layerId) != null) s.removeLayer(layerId)
            if (s.getSource(sourceId) != null) s.removeSource(sourceId)
        }
    }
}

private fun distanceText(m: Double): String = if (m >= 1000) String.format(Locale("tr", "TR"), "%.1f km", m / 1000) else m.roundToInt().toString() + " m"
private fun durationText(s: Double): String = (s / 60).roundToInt().coerceAtLeast(1).toString() + " dk"
