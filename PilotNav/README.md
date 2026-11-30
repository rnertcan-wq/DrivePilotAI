# PilotNav NextGen

PilotNav is being rebuilt as a keyless, privacy-first navigation and road-intelligence app. The Android project remains isolated under PilotNav/; the existing Pilot app modules are not modified.

## What changes in v0.2

- No TomTom key or paid routing key is required.
- Valhalla provides OSM-based routes and Turkish turn-by-turn instructions.
- Photon provides keyless place search for development and low-volume use.
- OpenStreetMap camera tags provide fixed-camera data where mapped.
- A self-hosted PilotNav server provides route proxying, community road reports and privacy-preserving traffic aggregation.
- Traffic sharing is opt-in and the app must not claim live traffic where community coverage is insufficient.

## Build

Open PilotNav/ as a separate Android Studio project. Windows: gradlew.bat :app:assembleDebug. Linux/macOS: bash ./gradlew --no-daemon :app:assembleDebug. APK: app/build/outputs/apk/debug/app-debug.apk.

## Optional self-hosted server

See server/README.md. Add these optional properties to PilotNav/local.properties:

```properties
PILOTNAV_ROUTING_URL=http://YOUR_SERVER_IP:8080/v1
PILOTNAV_API_BASE_URL=http://YOUR_SERVER_IP:8080
```

If PILOTNAV_ROUTING_URL is not set, the app uses the public Valhalla community demo endpoint without a key. That endpoint is suitable for development/testing only and has no uptime or capacity guarantee. For reliable use, run the self-hosted server.

Photon's public demo and public Overpass instances are also community services with usage limits. A production deployment should use self-hosted/cached data services.

## Data honesty

OpenStreetMap fixed camera and speed-limit tags may be incomplete. Mobile radar reports require a community. Live traffic is shown only when at least three distinct devices have contributed recent samples to the same approximate road cell. The app must show unknown rather than fabricate congestion.

Always follow posted signs and traffic laws. Navigation and radar data are assistive, not guaranteed.