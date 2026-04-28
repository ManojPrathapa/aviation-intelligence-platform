# ✈ Aviation Intelligence Platform

Real-time aviation analytics: live flight ingestion, ETL, ML predictions, and fuzz testing.

---

## Architecture

```
[OpenSky API / ADS-B Exchange]
         ↓
[Apache NiFi ETL Engine]   ← flow template in nifi-config/
         ↓
[PostgreSQL 15]            ← schema in scripts/init-db.sql
         ↓
[Spring Boot ML Backend]   ← aviation-backend/
     ├── LSTM predictor
     ├── Isolation Forest anomaly detector
     ├── K-Means route clustering
     ├── Monte Carlo simulation
     └── Fuzz testing engine
         ↓
[Dashboard]                ← dashboard/index.html
```

---

## Stack

| Layer        | Technology                          |
|-------------|--------------------------------------|
| ETL          | Apache NiFi 1.23.2                  |
| Storage      | PostgreSQL 15                        |
| Backend      | Java 17, Spring Boot 3.2            |
| ML           | DL4J (LSTM), Apache Commons Math    |
| Fuzz         | Custom engine (mutation + property) |
| Dashboard    | Vanilla JS + Chart.js               |
| Monitoring   | Grafana + Prometheus                 |
| Container    | Docker + Docker Compose              |

---

## Quick Start

```bash
# 1. Clone / extract project
cd aviation-intelligence-platform

# 2. Copy env file and optionally add API keys
cp .env.example .env

# 3. One-command startup (builds + starts everything)
chmod +x scripts/startup.sh
./scripts/startup.sh

# OR manually:
cd aviation-backend && mvn package -DskipTests && cd ..
docker compose up -d --build
```

### Service URLs after startup

| Service     | URL                                          | Credentials              |
|-------------|----------------------------------------------|--------------------------|
| **Dashboard**   | `open dashboard/index.html`              | None                     |
| **API**         | http://localhost:8081                    | None                     |
| **Swagger UI**  | http://localhost:8081/swagger-ui.html    | None                     |
| **NiFi**        | https://localhost:8443/nifi              | admin / adminadminadmin  |
| **pgAdmin**     | http://localhost:5051                    | admin@aviation.dev / admin |
| **Grafana**     | http://localhost:3001                    | admin / admin            |

---

## API Endpoints

### Flights
```
GET  /api/v1/flights/live              Live flights (last 60s)
GET  /api/v1/flights/{icao24}          Flight history by ICAO24
GET  /api/v1/flights/stats/summary     Ingestion statistics
GET  /api/v1/flights/stats/countries   Flights by country
POST /api/v1/flights/ingest/trigger    Manual ingestion trigger
```

### Analytics
```
GET  /api/v1/analytics/dashboard       Full dashboard summary
GET  /api/v1/analytics/routes          Top routes with metrics
GET  /api/v1/analytics/routes/seasonal Seasonal analysis (origin+dest params)
GET  /api/v1/analytics/routes/rerouting Rerouting hotspots
GET  /api/v1/analytics/airlines/efficiency  Airline fuel ranking
GET  /api/v1/analytics/aircraft/usage  Aircraft usage patterns
GET  /api/v1/analytics/metrics/rerouted Rerouted flight details
```

### Predictions
```
GET  /api/v1/prediction/arrival/{icao24}    Latest prediction
GET  /api/v1/prediction/anomalies           Anomalous flights
GET  /api/v1/prediction/high-delay-risk     High delay probability flights
GET  /api/v1/prediction/clusters            Cluster distribution
GET  /api/v1/prediction/model/status        ML model status
POST /api/v1/prediction/pipeline/trigger    Manual ML run
```

### Monte Carlo Simulation
```
GET  /api/v1/simulation/route          Simulate route outcomes
GET  /api/v1/simulation/fuel-var       Fuel Value-at-Risk
```

### Fuzz Testing
```
POST /api/v1/fuzz/run                  Run all suites
POST /api/v1/fuzz/run/{suite}          Run specific suite
GET  /api/v1/fuzz/results              Recent failures
GET  /api/v1/fuzz/summary              Suite statistics
```

---

## NiFi Flow Setup

1. Open https://localhost:8443/nifi (accept self-signed cert)
2. Login: `admin` / `adminadminadmin`
3. Drag **Template** from toolbar → upload `nifi-config/OpenSky_Ingestion_Flow.xml`
4. Drag template onto canvas
5. Create **DBCPConnectionPool** controller service:
   - JDBC URL: `jdbc:postgresql://postgres:5432/aviation_db`
   - Driver: `org.postgresql.Driver`
   - Username: `aviation` / Password: `aviation_secret`
6. Link the PutDatabaseRecord processor to your connection pool
7. Start all processors

> The Spring Boot backend runs its own parallel ingestion scheduler (every 30s) as a fallback even without NiFi.

---

## Fuzz Testing

The platform includes a 5-suite fuzz engine targeting the ETL pipeline:

| Suite | Target | Mutations |
|-------|--------|-----------|
| `INGEST_LAYER` | OpenSky parser | Null/NaN coords, invalid ICAO24, SQL injection strings |
| `ENRICHMENT_LAYER` | Enrichment service | Boundary callsigns, property verification |
| `FUEL_ESTIMATION` | Fuel calculator | Negative/infinite duration, unknown aircraft |
| `FEATURE_ENGINEERING` | ML feature extractor | All-null inputs, out-of-range coordinates |
| `COORDINATE_VALIDATION` | Haversine formula | ±Infinity, NaN, out-of-bounds lat/lon |

Run via API: `POST /api/v1/fuzz/run` or scheduled nightly at 02:00 UTC.

---

## ML Models

### LSTM Flight Time Predictor
- Input: 15-feature vector × 10 time steps
- Architecture: LSTM(128) → LSTM(64) → Dense(2)
- Output: [predicted_duration_min, delay_probability]
- Auto-retrains when 100+ labeled samples accumulate

### Isolation Forest Anomaly Detector
- 100 trees, sample size 256
- Threshold: score > 0.60 → flagged anomaly
- Online learning: buffer fills → auto-retrain

### K-Means Route Clustering
- k=8 clusters (configurable)
- k-means++ initialization
- Labels auto-generated from centroid characteristics

### Monte Carlo Simulation
- 10,000 simulations per route
- Models: wind noise, fuel variance, ATC delay, weather
- Outputs: P50/P75/P95 for delay, fuel, duration, CO2

---

## Development

```bash
# Run backend locally (requires local PostgreSQL)
chmod +x scripts/run-dev.sh
./scripts/run-dev.sh

# Run tests
cd aviation-backend
mvn test

# Reset database
chmod +x scripts/reset-db.sh
./scripts/reset-db.sh

# Stop everything
chmod +x scripts/stop.sh
./scripts/stop.sh
```

---

## Environment Variables

Copy `.env.example` to `.env` and configure:

```bash
AVIATIONSTACK_API_KEY=your_key   # aviationstack.com – free tier available
ADSB_EXCHANGE_API_KEY=your_key   # adsbexchange.com
OPENSKY_USERNAME=                # optional – higher rate limits
OPENSKY_PASSWORD=
```

> OpenSky works without credentials (rate-limited to 10 req/10min anonymous).

---

## Data Retention

Raw flight records are auto-deleted after **7 days** (daily cleanup at 03:00 UTC).
Enriched flights, metrics, and predictions are retained indefinitely.

---
