-- ══════════════════════════════════════════════════════════
-- Aviation Intelligence Platform – Database Schema
-- ══════════════════════════════════════════════════════════

-- Extensions
CREATE EXTENSION IF NOT EXISTS "uuid-ossp";
CREATE EXTENSION IF NOT EXISTS "pg_trgm";

-- ──────────────────────────────────────────────────────────
-- Raw flight states from OpenSky / ADS-B
-- ──────────────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS flights_raw (
    id              BIGSERIAL PRIMARY KEY,
    icao24          VARCHAR(10)    NOT NULL,
    callsign        VARCHAR(20),
    origin_country  VARCHAR(100),
    longitude       DOUBLE PRECISION,
    latitude        DOUBLE PRECISION,
    baro_altitude   DOUBLE PRECISION,
    geo_altitude     DOUBLE PRECISION,
    velocity        DOUBLE PRECISION,
    true_track      DOUBLE PRECISION,
    vertical_rate   DOUBLE PRECISION,
    on_ground       BOOLEAN        DEFAULT FALSE,
    squawk          VARCHAR(10),
    position_source INTEGER,
    raw_json        JSONB,
    ingested_at     TIMESTAMPTZ    NOT NULL DEFAULT NOW(),
    api_source      VARCHAR(50)    NOT NULL DEFAULT 'opensky'
);

CREATE INDEX idx_flights_raw_icao24     ON flights_raw (icao24);
CREATE INDEX idx_flights_raw_ingested   ON flights_raw (ingested_at DESC);
CREATE INDEX idx_flights_raw_callsign   ON flights_raw (callsign);
CREATE INDEX idx_flights_raw_country    ON flights_raw (origin_country);

-- ──────────────────────────────────────────────────────────
-- Enriched flight records (after ETL + AviationStack join)
-- ──────────────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS flights_enriched (
    id                  BIGSERIAL PRIMARY KEY,
    raw_id              BIGINT REFERENCES flights_raw(id) ON DELETE CASCADE,
    icao24              VARCHAR(10)    NOT NULL,
    callsign            VARCHAR(20),
    airline_name        VARCHAR(150),
    airline_iata        VARCHAR(5),
    aircraft_model      VARCHAR(100),
    aircraft_type       VARCHAR(50),
    registration        VARCHAR(20),
    origin_airport      VARCHAR(10),
    origin_airport_name VARCHAR(200),
    origin_lat          DOUBLE PRECISION,
    origin_lon          DOUBLE PRECISION,
    dest_airport        VARCHAR(10),
    dest_airport_name   VARCHAR(200),
    dest_lat            DOUBLE PRECISION,
    dest_lon            DOUBLE PRECISION,
    route_distance_km   DOUBLE PRECISION,
    scheduled_departure TIMESTAMPTZ,
    scheduled_arrival   TIMESTAMPTZ,
    actual_departure    TIMESTAMPTZ,
    flight_phase        VARCHAR(30),  -- CLIMB, CRUISE, DESCENT, GROUND
    enriched_at         TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_enriched_icao24       ON flights_enriched (icao24);
CREATE INDEX idx_enriched_airline      ON flights_enriched (airline_iata);
CREATE INDEX idx_enriched_aircraft     ON flights_enriched (aircraft_model);
CREATE INDEX idx_enriched_route        ON flights_enriched (origin_airport, dest_airport);
CREATE INDEX idx_enriched_at           ON flights_enriched (enriched_at DESC);

-- ──────────────────────────────────────────────────────────
-- Aggregated flight metrics (computed per-flight)
-- ──────────────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS flight_metrics (
    id                      BIGSERIAL PRIMARY KEY,
    enriched_id             BIGINT REFERENCES flights_enriched(id) ON DELETE CASCADE,
    icao24                  VARCHAR(10)    NOT NULL,
    callsign                VARCHAR(20),
    avg_speed_kmh           DOUBLE PRECISION,
    max_speed_kmh           DOUBLE PRECISION,
    avg_altitude_m          DOUBLE PRECISION,
    max_altitude_m          DOUBLE PRECISION,
    vertical_efficiency     DOUBLE PRECISION,
    estimated_duration_min  DOUBLE PRECISION,
    estimated_fuel_kg       DOUBLE PRECISION,
    fuel_per_km             DOUBLE PRECISION,
    co2_kg                  DOUBLE PRECISION,
    path_efficiency_score   DOUBLE PRECISION,  -- 0–100; 100 = ideal straight path
    delay_minutes           DOUBLE PRECISION,
    rerouting_detected      BOOLEAN DEFAULT FALSE,
    rerouting_reason        VARCHAR(200),
    computed_at             TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_metrics_icao24  ON flight_metrics (icao24);
CREATE INDEX idx_metrics_date    ON flight_metrics (computed_at DESC);

-- ──────────────────────────────────────────────────────────
-- ML Predictions
-- ──────────────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS predictions (
    id                      BIGSERIAL PRIMARY KEY,
    enriched_id             BIGINT REFERENCES flights_enriched(id),
    icao24                  VARCHAR(10)  NOT NULL,
    callsign                VARCHAR(20),
    model_version           VARCHAR(50)  NOT NULL,
    predicted_arrival       TIMESTAMPTZ,
    predicted_duration_min  DOUBLE PRECISION,
    delay_probability       DOUBLE PRECISION,  -- 0–1
    delay_minutes_pred      DOUBLE PRECISION,
    optimal_route_score     DOUBLE PRECISION,  -- 0–100
    fuel_efficiency_pred    DOUBLE PRECISION,
    anomaly_score           DOUBLE PRECISION,  -- higher = more anomalous
    is_anomaly              BOOLEAN DEFAULT FALSE,
    cluster_id              INTEGER,
    confidence_score        DOUBLE PRECISION,
    predicted_at            TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_pred_icao24   ON predictions (icao24);
CREATE INDEX idx_pred_date     ON predictions (predicted_at DESC);
CREATE INDEX idx_pred_anomaly  ON predictions (is_anomaly) WHERE is_anomaly = TRUE;

-- ──────────────────────────────────────────────────────────
-- Airport reference data
-- ──────────────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS airports (
    iata_code       CHAR(3) PRIMARY KEY,
    icao_code       CHAR(4),
    name            VARCHAR(200),
    city            VARCHAR(100),
    country         VARCHAR(100),
    latitude        DOUBLE PRECISION,
    longitude       DOUBLE PRECISION,
    altitude_m      DOUBLE PRECISION,
    timezone        VARCHAR(50)
);

-- ──────────────────────────────────────────────────────────
-- Airline reference data
-- ──────────────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS airlines (
    iata_code   CHAR(2) PRIMARY KEY,
    icao_code   CHAR(3),
    name        VARCHAR(200),
    country     VARCHAR(100),
    active      BOOLEAN DEFAULT TRUE
);

-- ──────────────────────────────────────────────────────────
-- Aircraft type reference (fuel burn rates)
-- ──────────────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS aircraft_types (
    icao_type       VARCHAR(10) PRIMARY KEY,
    manufacturer    VARCHAR(100),
    model           VARCHAR(100),
    engine_type     VARCHAR(50),
    engine_count    INTEGER,
    fuel_burn_kgph  DOUBLE PRECISION,  -- kg per hour at cruise
    mtow_kg         DOUBLE PRECISION,  -- max takeoff weight
    range_km        DOUBLE PRECISION,
    cruise_speed_kmh DOUBLE PRECISION
);

-- ──────────────────────────────────────────────────────────
-- Route analytics (materialized aggregates)
-- ──────────────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS route_analytics (
    id                      BIGSERIAL PRIMARY KEY,
    origin_airport          CHAR(3),
    dest_airport            CHAR(3),
    flight_count            INTEGER DEFAULT 0,
    avg_duration_min        DOUBLE PRECISION,
    avg_delay_min           DOUBLE PRECISION,
    avg_fuel_kg             DOUBLE PRECISION,
    avg_path_efficiency     DOUBLE PRECISION,
    most_common_aircraft    VARCHAR(100),
    most_common_airline     VARCHAR(150),
    last_updated            TIMESTAMPTZ DEFAULT NOW(),
    UNIQUE(origin_airport, dest_airport)
);

-- ──────────────────────────────────────────────────────────
-- Fuzz test results
-- ──────────────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS fuzz_test_results (
    id              BIGSERIAL PRIMARY KEY,
    test_suite      VARCHAR(100) NOT NULL,
    target_class    VARCHAR(200),
    target_method   VARCHAR(200),
    input_data      JSONB,
    result          VARCHAR(20)  NOT NULL,  -- PASS, FAIL, EXCEPTION, TIMEOUT
    exception_type  VARCHAR(200),
    exception_msg   TEXT,
    stack_trace     TEXT,
    coverage_hits   INTEGER DEFAULT 0,
    duration_ms     BIGINT,
    iteration       INTEGER,
    run_at          TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_fuzz_suite    ON fuzz_test_results (test_suite);
CREATE INDEX idx_fuzz_result   ON fuzz_test_results (result);
CREATE INDEX idx_fuzz_date     ON fuzz_test_results (run_at DESC);

-- ──────────────────────────────────────────────────────────
-- Rejected / bad records
-- ──────────────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS rejected_records (
    id              BIGSERIAL PRIMARY KEY,
    source          VARCHAR(50),
    raw_data        JSONB,
    rejection_reason VARCHAR(500),
    rejected_at     TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- ──────────────────────────────────────────────────────────
-- System ingestion log
-- ──────────────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS ingestion_log (
    id              BIGSERIAL PRIMARY KEY,
    api_source      VARCHAR(50),
    records_fetched INTEGER,
    records_stored  INTEGER,
    records_rejected INTEGER,
    duration_ms     BIGINT,
    status          VARCHAR(20),
    error_message   TEXT,
    logged_at       TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
