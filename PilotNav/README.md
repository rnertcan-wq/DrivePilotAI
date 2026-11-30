# PilotNav

A standalone Android navigation project inside DrivePilotAI. It has an independent Gradle root, package name, dependencies and build workflow. Existing Pilot files are not used or modified.

## Features in this initial build

- MapLibre map with OpenFreeMap style
- GPS location and speed while the app is open
- Destination search using Nominatim
- Traffic-aware routing and traffic raster overlay using TomTom when an API key is configured
- OSRM demo route fallback for development only
- Fixed speed-camera points from OpenStreetMap / Overpass
- Basic Turkish voice announcement

## Build

Open this directory as a separate Android Studio project. Windows: gradlew.bat :app:assembleDebug. Linux/macOS: bash ./gradlew :app:assembleDebug. APK: app/build/outputs/apk/debug/app-debug.apk.

## TomTom key

For local builds add TOMTOM_API_KEY=your_key_here to PilotNav/local.properties. For GitHub Actions add a repository secret named TOMTOM_API_KEY. Do not commit API keys.

Without a key, routing uses the OSRM public demo server. It is a development fallback only, with no uptime guarantee and usage limits. Do not use it for a commercial release.

## Data limitations

Nominatim is rate-limited. Speed cameras are community-mapped fixed-camera locations, not a verified live enforcement feed. Mobile radar and shared user reports need a deployed community backend; this first build does not send reports to other users. TomTom live traffic requires a valid key and service entitlement.

Always follow posted signs and traffic laws. Never interact with the app while driving.
