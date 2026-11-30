# PilotNav NextGen Roadmap

## v0.3 — Keyless navigation foundation

- [x] Remove mandatory paid API keys from the app.
- [x] MapLibre / OpenStreetMap map rendering.
- [x] Valhalla route engine with Turkish maneuver instructions.
- [x] Balanced, fastest, shortest, distance-biased economic, toll-avoiding, highway-avoiding, motorcycle and truck profiles.
- [x] Multi-stop route planning and optimized stop ordering.
- [x] Route deviation detection and recalculation.
- [x] OSM fixed-camera lookup and proximity warnings.
- [x] OSM maxspeed / surface context where mapped.
- [x] Community incident reports with expiration and confirmation model.
- [x] Opt-in coarse traffic samples with a three-device aggregation threshold.
- [x] Community congestion factors passed to Valhalla when supported by the routing server.
- [x] Foreground location service with background Turkish voice guidance, speed and road alerts.
- [x] User-started, bounded offline map downloads.
- [x] Last-trip distance, duration and speed summary.
- [x] Save a parked-car location and navigate back to it.
- [x] Quantize opt-in traffic location on-device before upload.

## v0.4 — Vehicle intelligence

- [ ] Full vehicle profiles with fuel type, tank capacity and maintenance settings.
- [ ] ELM327 Bluetooth OBD-II connection, live RPM/speed/coolant/fuel data and diagnostic trouble codes.
- [ ] Driving score using safe, transparent metrics: harsh acceleration/braking, speed-limit awareness and trip smoothness.
- [ ] Vehicle-specific route constraints such as truck height, width, weight and axle count.
- [ ] Parking availability and saved parking location.

## v0.5 — Offline-first and continuous guidance

- [ ] Downloadable regional Valhalla graph data and on-device offline route calculation.
- [ ] Automatic background rerouting after the app UI process is no longer active.
- [ ] Better map matching, route progress, ETA updates and missed-turn recovery.
- [ ] Route-aware road closures and community incident avoidance.

## v0.6 — Driver cockpit

- [ ] CameraX loop dashcam with local-only recording and event locking.
- [ ] Android Auto navigation surface, subject to Android for Cars requirements.
- [ ] Hands-free Pilot voice assistant integration.
- [ ] 3D building / terrain layers and configurable map themes.
- [ ] Shared trips, live location sharing and arrival notifications.

## Release gates

- Every data layer must display its source and freshness.
- Never label sparse community observations as nationwide live traffic.
- No paid API key may become mandatory for core navigation.
- User location sharing and dashcam recording remain opt-in.
- Do not claim offline navigation until both map resources and route graph are available offline.
- Do not publish a release until physical-device tests cover GPS, background service, voice, camera alerts, offline tiles, battery and thermal behavior.