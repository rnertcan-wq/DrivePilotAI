from __future__ import annotations

import math
import os
import sqlite3
import statistics
import time
import uuid
from contextlib import contextmanager
from typing import Literal

import httpx
from fastapi import FastAPI, HTTPException, Query
from pydantic import BaseModel, Field

DATABASE_PATH = os.getenv("DATABASE_PATH", "/data/pilotnav.sqlite3")
VALHALLA_URL = os.getenv("VALHALLA_URL", "http://localhost:8002").rstrip("/")
PHOTON_URL = os.getenv("PHOTON_URL", "https://photon.komoot.io").rstrip("/")
OVERPASS_URL = os.getenv("OVERPASS_URL", "https://overpass-api.de/api/interpreter")

REPORT_TTLS = {
    "mobile_radar": 25 * 60,
    "police": 25 * 60,
    "accident": 2 * 60 * 60,
    "roadwork": 12 * 60 * 60,
    "hazard": 60 * 60,
    "pothole": 7 * 24 * 60 * 60,
    "road_closure": 6 * 60 * 60,
}
app = FastAPI(title="PilotNav Community API", version="1.0.0")


@contextmanager
def db():
    os.makedirs(os.path.dirname(DATABASE_PATH) or ".", exist_ok=True)
    conn = sqlite3.connect(DATABASE_PATH, timeout=15)
    conn.row_factory = sqlite3.Row
    try:
        yield conn
        conn.commit()
    finally:
        conn.close()


def init_db():
    with db() as conn:
        conn.executescript("""
        PRAGMA journal_mode=WAL;
        CREATE TABLE IF NOT EXISTS reports (
            id TEXT PRIMARY KEY,
            kind TEXT NOT NULL,
            lat REAL NOT NULL,
            lon REAL NOT NULL,
            bearing REAL,
            created_at INTEGER NOT NULL,
            expires_at INTEGER NOT NULL,
            reporter_id TEXT NOT NULL,
            confirmations INTEGER NOT NULL DEFAULT 1,
            dismissals INTEGER NOT NULL DEFAULT 0
        );
        CREATE INDEX IF NOT EXISTS idx_reports_expiry ON reports(expires_at);
        CREATE INDEX IF NOT EXISTS idx_reports_position ON reports(lat, lon);
        CREATE TABLE IF NOT EXISTS report_votes (
            report_id TEXT NOT NULL,
            client_id TEXT NOT NULL,
            vote TEXT NOT NULL,
            created_at INTEGER NOT NULL,
            PRIMARY KEY(report_id, client_id)
        );
        CREATE TABLE IF NOT EXISTS traffic_samples (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            cell_lat REAL NOT NULL,
            cell_lon REAL NOT NULL,
            bearing_bucket INTEGER NOT NULL,
            speed_kmh REAL NOT NULL,
            client_id TEXT NOT NULL,
            seen_at INTEGER NOT NULL
        );
        CREATE INDEX IF NOT EXISTS idx_traffic_time ON traffic_samples(seen_at);
        CREATE INDEX IF NOT EXISTS idx_traffic_cell ON traffic_samples(cell_lat, cell_lon, bearing_bucket);
        CREATE TABLE IF NOT EXISTS rate_events (
            client_id TEXT NOT NULL,
            event_type TEXT NOT NULL,
            created_at INTEGER NOT NULL
        );
        CREATE INDEX IF NOT EXISTS idx_rate_events ON rate_events(client_id, event_type, created_at);
        """)


@app.on_event("startup")
def startup():
    init_db()


class ReportCreate(BaseModel):
    kind: Literal["mobile_radar", "police", "accident", "roadwork", "hazard", "pothole", "road_closure"]
    lat: float = Field(ge=-90, le=90)
    lon: float = Field(ge=-180, le=180)
    bearing: float | None = Field(default=None, ge=0, le=360)
    client_id: str = Field(min_length=16, max_length=80)


class ReportVote(BaseModel):
    vote: Literal["confirm", "dismiss"]
    client_id: str = Field(min_length=16, max_length=80)


class TrafficSample(BaseModel):
    lat: float = Field(ge=-90, le=90)
    lon: float = Field(ge=-180, le=180)
    speed_kmh: float = Field(ge=0, le=220)
    bearing: float = Field(ge=0, le=360)
    client_id: str = Field(min_length=16, max_length=80)


def rate_limit(conn: sqlite3.Connection, client_id: str, event_type: str, window_seconds: int, limit: int):
    now = int(time.time())
    conn.execute("DELETE FROM rate_events WHERE created_at < ?", (now - 3600,))
    count = conn.execute(
        "SELECT COUNT(*) FROM rate_events WHERE client_id=? AND event_type=? AND created_at>?",
        (client_id, event_type, now - window_seconds),
    ).fetchone()[0]
    if count >= limit:
        raise HTTPException(status_code=429, detail="Too many requests. Try again later.")
    conn.execute(
        "INSERT INTO rate_events(client_id,event_type,created_at) VALUES(?,?,?)",
        (client_id, event_type, now),
    )


def haversine_km(lat1: float, lon1: float, lat2: float, lon2: float) -> float:
    r = 6371.0
    p1, p2 = math.radians(lat1), math.radians(lat2)
    dp = math.radians(lat2 - lat1)
    dl = math.radians(lon2 - lon1)
    a = math.sin(dp / 2) ** 2 + math.cos(p1) * math.cos(p2) * math.sin(dl / 2) ** 2
    return 2 * r * math.asin(math.sqrt(a))


@app.get("/health")
def health():
    return {"ok": True, "service": "pilotnav-community", "time": int(time.time())}


@app.post("/v1/route")
async def route(payload: dict):
    # The app sends a Valhalla-compatible request. No third-party routing token is needed.
    async with httpx.AsyncClient(timeout=45) as client:
        try:
            response = await client.post(f"{VALHALLA_URL}/route", json=payload)
            response.raise_for_status()
            return response.json()
        except httpx.HTTPStatusError as exc:
            raise HTTPException(status_code=exc.response.status_code, detail=exc.response.text[:500])
        except httpx.HTTPError as exc:
            raise HTTPException(status_code=503, detail=f"Routing engine unavailable: {exc}")


@app.post("/v1/optimized_route")
async def optimized_route(payload: dict):
    # Valhalla keeps the first and last locations fixed and optimizes intermediate stops.
    async with httpx.AsyncClient(timeout=60) as client:
        try:
            response = await client.post(f"{VALHALLA_URL}/optimized_route", json=payload)
            response.raise_for_status()
            return response.json()
        except httpx.HTTPStatusError as exc:
            raise HTTPException(status_code=exc.response.status_code, detail=exc.response.text[:500])
        except httpx.HTTPError as exc:
            raise HTTPException(status_code=503, detail=f"Route optimizer unavailable: {exc}")


@app.get("/v1/search")
async def search(q: str = Query(min_length=3, max_length=160), lat: float | None = None, lon: float | None = None):
    params: dict[str, str | float | int] = {"q": q, "limit": 8, "lang": "tr"}
    if lat is not None and lon is not None:
        params.update({"lat": lat, "lon": lon})
    async with httpx.AsyncClient(timeout=15, headers={"User-Agent": "PilotNav/1.0 community navigation"}) as client:
        try:
            response = await client.get(f"{PHOTON_URL}/api/", params=params)
            response.raise_for_status()
            return response.json()
        except httpx.HTTPError as exc:
            raise HTTPException(status_code=503, detail=f"Place search unavailable: {exc}")


@app.get("/v1/cameras")
async def cameras(
    lat: float = Query(ge=-90, le=90),
    lon: float = Query(ge=-180, le=180),
    radius_m: int = Query(default=5000, ge=250, le=20000),
):
    query = f'[out:json][timeout:20];node(around:{radius_m},{lat},{lon})["highway"="speed_camera"];out body;'
    async with httpx.AsyncClient(timeout=25, headers={"User-Agent": "PilotNav/1.0 community navigation"}) as client:
        try:
            response = await client.post(OVERPASS_URL, data={"data": query})
            response.raise_for_status()
            return response.json()
        except httpx.HTTPError as exc:
            raise HTTPException(status_code=503, detail=f"Camera data unavailable: {exc}")


@app.get("/v1/road-context")
async def road_context(
    lat: float = Query(ge=-90, le=90),
    lon: float = Query(ge=-180, le=180),
    radius_m: int = Query(default=70, ge=20, le=150),
):
    query = f'[out:json][timeout:15];way(around:{radius_m},{lat},{lon})["highway"];out geom tags;'
    async with httpx.AsyncClient(timeout=20, headers={"User-Agent": "PilotNav/1.0 community navigation"}) as client:
        try:
            response = await client.post(OVERPASS_URL, data={"data": query})
            response.raise_for_status()
            return response.json()
        except httpx.HTTPError as exc:
            raise HTTPException(status_code=503, detail=f"Road context unavailable: {exc}")


@app.post("/v1/reports")
def create_report(report: ReportCreate):
    now = int(time.time())
    report_id = str(uuid.uuid4())
    # Report coordinates are rounded to roughly 11 m; no exact GPS trace is stored.
    lat = round(report.lat, 4)
    lon = round(report.lon, 4)
    with db() as conn:
        rate_limit(conn, report.client_id, "report", 600, 8)
        conn.execute(
            """INSERT INTO reports(id,kind,lat,lon,bearing,created_at,expires_at,reporter_id)
               VALUES(?,?,?,?,?,?,?,?)""",
            (report_id, report.kind, lat, lon, report.bearing, now, now + REPORT_TTLS[report.kind], report.client_id),
        )
    return {
        "id": report_id, "kind": report.kind, "lat": lat, "lon": lon,
        "created_at": now, "expires_at": now + REPORT_TTLS[report.kind],
        "confirmations": 1, "dismissals": 0,
    }


@app.get("/v1/reports/nearby")
def nearby_reports(
    lat: float = Query(ge=-90, le=90),
    lon: float = Query(ge=-180, le=180),
    radius_km: float = Query(default=8, ge=0.2, le=30),
):
    now = int(time.time())
    lat_delta = radius_km / 110.574
    lon_delta = radius_km / max(1.0, 111.320 * math.cos(math.radians(lat)))
    with db() as conn:
        rows = conn.execute(
            """SELECT * FROM reports WHERE expires_at>? AND lat BETWEEN ? AND ? AND lon BETWEEN ? AND ?""",
            (now, lat - lat_delta, lat + lat_delta, lon - lon_delta, lon + lon_delta),
        ).fetchall()
    results = []
    for row in rows:
        distance = haversine_km(lat, lon, row["lat"], row["lon"])
        if distance > radius_km:
            continue
        confirmations = int(row["confirmations"])
        dismissals = int(row["dismissals"])
        results.append({
            "id": row["id"], "kind": row["kind"], "lat": row["lat"], "lon": row["lon"],
            "bearing": row["bearing"], "created_at": row["created_at"], "expires_at": row["expires_at"],
            "confirmations": confirmations, "dismissals": dismissals, "distance_km": round(distance, 3),
            "confidence": round(confirmations / max(1, confirmations + dismissals), 2),
        })
    return {"reports": results, "generated_at": now}


@app.post("/v1/reports/{report_id}/vote")
def vote_report(report_id: str, vote: ReportVote):
    now = int(time.time())
    with db() as conn:
        report = conn.execute("SELECT id FROM reports WHERE id=? AND expires_at>?", (report_id, now)).fetchone()
        if not report:
            raise HTTPException(status_code=404, detail="Report not found or expired.")
        try:
            conn.execute(
                "INSERT INTO report_votes(report_id,client_id,vote,created_at) VALUES(?,?,?,?)",
                (report_id, vote.client_id, vote.vote, now),
            )
        except sqlite3.IntegrityError:
            raise HTTPException(status_code=409, detail="This device already voted on this report.")
        column = "confirmations" if vote.vote == "confirm" else "dismissals"
        conn.execute(f"UPDATE reports SET {column}={column}+1 WHERE id=?", (report_id,))
        row = conn.execute("SELECT confirmations,dismissals FROM reports WHERE id=?", (report_id,)).fetchone()
    return {"id": report_id, "confirmations": row["confirmations"], "dismissals": row["dismissals"]}


@app.post("/v1/traffic/samples")
def add_traffic_sample(sample: TrafficSample):
    now = int(time.time())
    if sample.speed_kmh < 5:
        return {"accepted": False, "reason": "stationary"}
    # Coordinates are reduced to roughly 100 m cells before storage.
    cell_lat = round(sample.lat, 3)
    cell_lon = round(sample.lon, 3)
    bearing_bucket = int(round(sample.bearing / 45.0) * 45) % 360
    with db() as conn:
        rate_limit(conn, sample.client_id, "traffic", 20, 1)
        conn.execute(
            """INSERT INTO traffic_samples(cell_lat,cell_lon,bearing_bucket,speed_kmh,client_id,seen_at)
               VALUES(?,?,?,?,?,?)""",
            (cell_lat, cell_lon, bearing_bucket, sample.speed_kmh, sample.client_id, now),
        )
        conn.execute("DELETE FROM traffic_samples WHERE seen_at<?", (now - 20 * 60,))
    return {"accepted": True, "cell_lat": cell_lat, "cell_lon": cell_lon, "expires_in_seconds": 20 * 60}


@app.get("/v1/traffic/nearby")
def nearby_traffic(
    lat: float = Query(ge=-90, le=90),
    lon: float = Query(ge=-180, le=180),
    radius_km: float = Query(default=8, ge=0.2, le=30),
):
    now = int(time.time())
    lat_delta = radius_km / 110.574
    lon_delta = radius_km / max(1.0, 111.320 * math.cos(math.radians(lat)))
    with db() as conn:
        rows = conn.execute(
            """SELECT cell_lat,cell_lon,bearing_bucket,speed_kmh,client_id,seen_at
               FROM traffic_samples
               WHERE seen_at>? AND cell_lat BETWEEN ? AND ? AND cell_lon BETWEEN ? AND ?""",
            (now - 8 * 60, lat - lat_delta, lat + lat_delta, lon - lon_delta, lon + lon_delta),
        ).fetchall()
    buckets: dict[tuple[float, float, int], list[sqlite3.Row]] = {}
    for row in rows:
        key = (row["cell_lat"], row["cell_lon"], row["bearing_bucket"])
        buckets.setdefault(key, []).append(row)
    segments = []
    for (cell_lat, cell_lon, bearing), samples in buckets.items():
        devices = {row["client_id"] for row in samples}
        if len(devices) < 3:
            continue
        speeds = [float(row["speed_kmh"]) for row in samples]
        segments.append({
            "lat": cell_lat, "lon": cell_lon, "bearing": bearing,
            "median_speed_kmh": round(statistics.median(speeds), 1),
            "device_count": len(devices), "sample_count": len(samples),
            "freshest_sample_seconds": max(0, now - max(row["seen_at"] for row in samples)),
            "confidence": "community_observed",
        })
    return {"segments": segments, "minimum_devices": 3, "generated_at": now}


@app.get("/v1/stats")
def stats():
    now = int(time.time())
    with db() as conn:
        active_reports = conn.execute("SELECT COUNT(*) FROM reports WHERE expires_at>?", (now,)).fetchone()[0]
        active_samples = conn.execute("SELECT COUNT(*) FROM traffic_samples WHERE seen_at>?", (now - 8 * 60,)).fetchone()[0]
    return {
        "active_reports": active_reports,
        "recent_traffic_samples": active_samples,
        "traffic_visibility_threshold": 3,
        "time": now,
    }
