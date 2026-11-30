# PilotNav NextGen — Product Direction

PilotNav is not a Google Maps skin. It is a privacy-first driving platform that combines navigation with road intelligence, driver tools and a community safety network.

## Non-negotiable product rules

1. No paid API key is required to install or use the core app.
2. Do not display fake live traffic, fake camera locations or invented speed limits.
3. Every dynamic data layer must show its source, freshness and confidence.
4. User location sharing is opt-in. Traffic samples are coarse-grained and short-lived.
5. Core route, camera and report features must degrade gracefully when offline.
6. Keep this project isolated in PilotNav/. Do not change the existing app/, core/, data/ or feature/ modules.

## Product advantages to build

### Navigation intelligence
- Turkish turn-by-turn voice guidance and lane guidance where OSM data supports it.
- Alternative route profiles: balanced, shortest, toll-avoiding, highway-avoiding, motorcycle and truck.
- Multi-stop route optimization.
- Route deviation detection and automatic recalculation.
- Route context: tolls, highways, ferries, rough/unpaved sections and road access restrictions.
- User-configurable fuel consumption, manual fuel price and estimated trip fuel use/cost.

### Road safety
- Fixed speed cameras from OpenStreetMap.
- Mobile radar, accident, roadwork, hazard, pothole and closure reports from the PilotNav community.
- Time-to-live per report type, confirmations, dismissals and confidence.
- Direction-aware proximity warnings with Turkish voice announcements.
- Speed-limit warnings only when the road data provides a credible maxspeed value.

### Community traffic
- Explicit opt-in for anonymous traffic contribution.
- Coarse location cells and short retention; do not store raw route histories.
- Show a congestion estimate only after at least three distinct devices report in the same cell and time window.
- Label sparse coverage as unknown. Never manufacture traffic colors or delays.
- Use aggregated samples as a community signal, not as a replacement for a contracted nationwide traffic feed.

### Driver tools
- Offline map regions and saved places.
- Driving session, trip history and vehicle profile.
- OBD-II telemetry and fault-code reader.
- Loop dashcam recording with event locking.
- Hands-free Turkish voice controls and integration with the separate Pilot assistant.
- Parking and multi-stop planning.

## Keyless data architecture

- Map rendering: MapLibre Native.
- Base map and road attributes: OpenStreetMap.
- Routing: Valhalla, self-hosted from Geofabrik OSM extracts.
- Search: Photon, preferably self-hosted or cached for production.
- Fixed cameras: OSM tags, cached by the PilotNav backend.
- Mobile reports and crowd traffic: PilotNav community API.
- Speech: Android on-device speech recognition where supported and Android TTS; no paid inference API is required for basic navigation.

## Honest limitations

A free map database does not contain a nationwide live traffic feed. Google/TomTom/Waze traffic cannot be copied without an authorized data source. PilotNav's traffic layer therefore grows from opt-in community observations. At launch, coverage will be sparse until enough devices contribute.

OSM camera and speed-limit tags are community-maintained and can be missing or stale. Every warning must be presented as assistance, not a guarantee. Drivers must follow posted signs and local laws.

## Delivery order

1. Remove all mandatory paid API keys; replace the demo route path with Valhalla and Turkish maneuvers.
2. Build fixed-camera proximity alerts and local/community incident reports.
3. Add the community API and privacy-preserving traffic aggregation.
4. Add real background navigation, route deviation and voice guidance.
5. Add offline map regions and offline routing data.
6. Add OBD-II, dashcam, vehicle profiles, Android Auto and advanced driver tools.
