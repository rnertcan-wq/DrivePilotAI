# PilotNav self-hosted routing and community server

This server removes the need for paid routing/traffic API keys. It runs an open-source Valhalla routing engine on OpenStreetMap data and provides a community API for radar/road reports and opt-in traffic samples.

## Requirements

- Docker Engine and Docker Compose
- Recommended: 8 GB RAM or more and enough disk for Turkey OSM data and Valhalla graph tiles
- First startup downloads the Turkey OSM extract and builds the routing graph. This can take a while; inspect the Valhalla container logs.

## Start

From this directory:

```bash
docker compose up -d --build
docker compose logs -f valhalla
```

The API listens on port 8080. Health check: http://localhost:8080/health.

Configure the Android app with PILOTNAV_ROUTING_URL=https://YOUR_DOMAIN/v1 and PILOTNAV_API_BASE_URL=https://YOUR_DOMAIN in PilotNav/local.properties. These are service addresses, not API keys. For local debug testing only, the app also permits an HTTP LAN endpoint. For a public deployment, put the API behind HTTPS and a reverse proxy; do not expose an unauthenticated development instance directly to the internet.

## API

- POST /v1/route: proxies a Valhalla route request.
- POST /v1/optimized_route: optimizes intermediate stop order using Valhalla.
- GET /v1/road-context?lat=...&lon=...: nearby OSM road tags, including maxspeed and surface.
- GET /v1/search?q=...: Photon place search.
- GET /v1/cameras?lat=...&lon=...: OpenStreetMap fixed camera query.
- POST /v1/reports: submit mobile radar, police, accident, roadwork, hazard, pothole or road-closure report.
- GET /v1/reports/nearby?lat=...&lon=...: active nearby reports.
- POST /v1/reports/{id}/vote: confirm or dismiss a report.
- POST /v1/traffic/samples: submit an opt-in coarse traffic sample.
- GET /v1/traffic/nearby?lat=...&lon=...: aggregated traffic cells.

## Privacy and trust rules

- The Android app must not send traffic samples unless the user explicitly enables sharing.
- Traffic coordinates are rounded to 0.001 degrees (roughly 100 m) before storage.
- Traffic samples older than 20 minutes are deleted; only samples from the last 8 minutes are considered for display.
- A traffic cell is hidden until at least three distinct devices have contributed.
- Radar and road reports are rounded to 0.0001 degrees and expire according to report type.
- Reports can be confirmed or dismissed once per device.
- This SQLite implementation is a single-node starter backend, not a hardened public production service. Add TLS, reverse-proxy rate limits, monitoring, backups and abuse controls before opening it to the public.

## Important data limitations

The server does not invent traffic. Until three or more devices report the same approximate road cell, the traffic result is unknown. It does not import Google's or TomTom's proprietary live traffic. OpenStreetMap speed-camera records are community-maintained and may be incomplete.