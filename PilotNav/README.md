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
- Android foreground location service and persistent driving notification.
- User-started offline map download around the current location.

## Important limitations

- Offline map tiles are downloaded, but offline route calculation is not implemented yet. Route search and turn-by-turn routing still require a network connection.
- The economic route profile is distance-biased; fuel use is still an estimate based on the driver's configured L/100 km and manually entered fuel price.
- The public Valhalla, Photon and Overpass instances are keyless community services, not guaranteed production infrastructure. Use the self-hosted server for reliable routing and community features.
- The community traffic layer is not a nationwide feed. It only becomes visible where enough PilotNav users contribute recent samples. It must show unknown where coverage is insufficient.
- OSM speed cameras and speed limits may be missing or outdated. Never treat them as guaranteed enforcement data.
- Background location tracking runs through a foreground service. If the app process is force-stopped, Android may stop the service; continuous voice guidance after the UI is killed still needs a dedicated navigation-service phase.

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