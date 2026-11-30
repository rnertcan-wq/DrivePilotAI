# PilotNav NextGen

PilotNav is a keyless, privacy-first navigation and road-intelligence app. The Android project and its self-hosted backend live under PilotNav/; the existing Pilot app modules are not modified.

## Implemented in v0.3

- No paid API key is required for core map, search or routing.
- MapLibre + OpenFreeMap map style.
- Valhalla routing with Turkish turn-by-turn instructions and lane hints when OSM provides them.
- Route profiles: balanced, fastest, shortest, toll-avoiding, highway-avoiding, motorcycle and truck.
- Multi-stop route planning; Valhalla optimizes stop order when there are at least two intermediate stops on the auto profile.
- Automatic route recalculation after a significant deviation.
- Configurable vehicle fuel consumption and manual fuel price with estimated trip litres and cost.
- Fixed speed-camera markers from OSM and proximity voice warnings.
- OSM speed-limit and road-surface context when the data exists; speed-limit alerts are never invented when the tag is missing.
- Mobile radar, police, accident, roadwork, hazard, pothole and road-closure reports. Without the community server, reports are saved locally on the device.
- Optional anonymous traffic contribution. Server aggregation is hidden until at least three different devices report the same approximate road cell.
- Android foreground location service with background Turkish turn-by-turn voice, speed-limit, fixed-camera and community-alert warnings.
- Automatic session refresh as new road reports and camera data arrive; route changes reset guidance progress safely.
- Last-trip summary (distance, duration, average and maximum speed) stored locally.
- Save the parked-car location and navigate back to it later.
- User-started offline map download around the current location.

## Important limitations

- Offline map tiles can be downloaded for a small area, but offline route calculation is not implemented yet. Search, routing, and fresh road data still require a network connection.
- The economic route profile is distance-biased; fuel use is still an estimate based on the driver's configured L/100 km and manually entered fuel price.
- The public Valhalla, Photon and Overpass instances are keyless community services, not guaranteed production infrastructure. Use the self-hosted server for reliable routing and community features.
- The community traffic layer is not a nationwide feed and is not pre-populated with Google Maps traffic. It only becomes visible where at least three different PilotNav devices contribute recent samples. Traffic uploads are opt-in and coordinates are quantized on-device to roughly 100 m cells.
- OSM speed cameras and speed limits may be missing or outdated. Never treat them as guaranteed enforcement data.
- Background voice guidance and proximity alerts run in the location foreground service using the last downloaded route/session. If the app is force-stopped, Android stops the service. Automatic background rerouting is not available after the UI process is gone; reopen PilotNav to calculate a new route.

## Build

Open PilotNav/ as a separate Android Studio project. Windows: gradlew.bat :app:assembleDebug. Linux/macOS: bash ./gradlew --no-daemon :app:assembleDebug. APK: app/build/outputs/apk/debug/app-debug.apk.

## Optional self-hosted server

See server/README.md. Add these properties to PilotNav/local.properties:

```properties
PILOTNAV_ROUTING_URL=https://YOUR_DOMAIN/v1
PILOTNAV_API_BASE_URL=https://YOUR_DOMAIN
```

Both values are service addresses, not API keys. For local debug testing, an HTTP LAN address is permitted by the debug manifest only. Release builds should use HTTPS.

If PILOTNAV_ROUTING_URL is not set, the app uses the public Valhalla community demo endpoint without a key. That endpoint has no uptime or capacity guarantee. For reliable use, run the self-hosted server.

## Offline map download policy

Offline map downloads are user-initiated and limited to a small area. PilotNav sets a 900-tile ceiling and cancels if downloaded resources exceed 50 MB. OpenFreeMap's public terms allow up to 3,000 tiles and 50 MB per download, with at most four parallel requests. Large regional downloads require self-hosted tiles or explicit provider approval.

## Data honesty

Traffic, radar and road context always carry source limitations. The app must show unknown rather than fabricate congestion, camera locations or speed limits. Always follow posted signs and traffic laws.