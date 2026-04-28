-- ══════════════════════════════════════════════════════════
-- V3: Performance indexes + analytics views
-- ══════════════════════════════════════════════════════════

-- ──────────────────────────────────────────────────────────
-- Composite indexes for common query patterns
-- ──────────────────────────────────────────────────────────

CREATE INDEX IF NOT EXISTS idx_enriched_phase_time
    ON flights_enriched (flight_phase, enriched_at DESC);

CREATE INDEX IF NOT EXISTS idx_metrics_rerouting
    ON flight_metrics (rerouting_detected, computed_at DESC)
    WHERE rerouting_detected = TRUE;

CREATE INDEX IF NOT EXISTS idx_pred_delay_risk
    ON predictions (delay_probability DESC, predicted_at DESC)
    WHERE delay_probability > 0.5;

CREATE INDEX IF NOT EXISTS idx_pred_cluster
    ON predictions (cluster_id, predicted_at DESC);

-- ──────────────────────────────────────────────────────────
-- Materialized view: hourly flight summary
-- ──────────────────────────────────────────────────────────
CREATE MATERIALIZED VIEW IF NOT EXISTS mv_hourly_summary AS
SELECT
    DATE_TRUNC('hour', fe.enriched_at)  AS hour,
    COUNT(*)                             AS total_flights,
    COUNT(DISTINCT fe.airline_iata)      AS unique_airlines,
    COUNT(DISTINCT fe.origin_airport)    AS origin_airports,
    AVG(fm.avg_speed_kmh)                AS avg_speed_kmh,
    AVG(fm.estimated_fuel_kg)            AS avg_fuel_kg,
    AVG(fm.path_efficiency_score)        AS avg_path_efficiency,
    SUM(fm.co2_kg)                       AS total_co2_kg,
    COUNT(*) FILTER (WHERE fm.rerouting_detected) AS rerouting_count
FROM flights_enriched fe
LEFT JOIN flight_metrics fm ON fm.enriched_id = fe.id
GROUP BY DATE_TRUNC('hour', fe.enriched_at)
ORDER BY hour DESC;

CREATE UNIQUE INDEX IF NOT EXISTS idx_mv_hourly_summary_hour
    ON mv_hourly_summary (hour);

-- ──────────────────────────────────────────────────────────
-- View: live anomalies with full context
-- ──────────────────────────────────────────────────────────
CREATE OR REPLACE VIEW v_live_anomalies AS
SELECT
    p.icao24,
    p.callsign,
    p.anomaly_score,
    p.delay_probability,
    p.cluster_id,
    p.confidence_score,
    p.predicted_at,
    fe.airline_name,
    fe.aircraft_model,
    fe.origin_airport,
    fe.dest_airport,
    fe.flight_phase,
    fm.path_efficiency_score,
    fm.rerouting_detected,
    fm.rerouting_reason
FROM predictions p
JOIN flights_enriched fe ON fe.id = p.enriched_id
LEFT JOIN flight_metrics fm ON fm.enriched_id = fe.id
WHERE p.is_anomaly = TRUE
  AND p.predicted_at > NOW() - INTERVAL '1 hour'
ORDER BY p.anomaly_score DESC;

-- ──────────────────────────────────────────────────────────
-- View: airline CO2 leaderboard
-- ──────────────────────────────────────────────────────────
CREATE OR REPLACE VIEW v_airline_co2_leaderboard AS
SELECT
    fe.airline_iata,
    fe.airline_name,
    COUNT(*)              AS total_flights,
    ROUND(SUM(fm.co2_kg)::NUMERIC, 2)  AS total_co2_kg,
    ROUND(AVG(fm.co2_kg)::NUMERIC, 2)  AS avg_co2_per_flight,
    ROUND(AVG(fm.fuel_per_km)::NUMERIC, 4) AS avg_fuel_per_km
FROM flights_enriched fe
JOIN flight_metrics fm ON fm.enriched_id = fe.id
WHERE fe.airline_iata IS NOT NULL
  AND fe.enriched_at > NOW() - INTERVAL '30 days'
GROUP BY fe.airline_iata, fe.airline_name
ORDER BY total_co2_kg DESC;

-- ──────────────────────────────────────────────────────────
-- Function: refresh materialized views
-- ──────────────────────────────────────────────────────────
CREATE OR REPLACE FUNCTION refresh_analytics_views()
RETURNS void AS $$
BEGIN
    REFRESH MATERIALIZED VIEW CONCURRENTLY mv_hourly_summary;
END;
$$ LANGUAGE plpgsql;
