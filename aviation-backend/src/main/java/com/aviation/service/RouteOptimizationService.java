package com.aviation.service;

import com.aviation.dto.Dto.RouteAnalyticsDto;
import com.aviation.dto.Dto.AirlineEfficiencyDto;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Route optimization analytics:
 *  - Most frequent & efficient routes
 *  - Airline efficiency ranking (fuel per km)
 *  - Seasonal impact detection (monthly duration variance)
 *  - Optimal vs actual path comparison
 *  - Conflict-based rerouting patterns
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RouteOptimizationService {

    private final JdbcTemplate jdbc;

    // ─────────────────────────────────────────────────────
    // Route Analytics
    // ─────────────────────────────────────────────────────

    @Cacheable("routeAnalytics")
    public List<RouteAnalyticsDto> getTopRoutes(int limit, int lookbackHours) {
        String sql = """
            SELECT
                fe.origin_airport,
                fe.dest_airport,
                COUNT(*)                           AS flight_count,
                AVG(fm.estimated_duration_min)     AS avg_duration,
                AVG(fm.delay_minutes)              AS avg_delay,
                AVG(fm.estimated_fuel_kg)          AS avg_fuel,
                AVG(fm.path_efficiency_score)      AS avg_efficiency,
                MODE() WITHIN GROUP (ORDER BY fe.aircraft_model) AS top_aircraft,
                MODE() WITHIN GROUP (ORDER BY fe.airline_name)   AS top_airline
            FROM flights_enriched fe
            LEFT JOIN flight_metrics fm ON fm.enriched_id = fe.id
            WHERE fe.enriched_at > NOW() - INTERVAL '? hours'
              AND fe.origin_airport IS NOT NULL
              AND fe.dest_airport   IS NOT NULL
            GROUP BY fe.origin_airport, fe.dest_airport
            ORDER BY flight_count DESC
            LIMIT ?
            """;

        try {
            return jdbc.query(
                sql.replace("? hours", lookbackHours + " hours"),
                ps -> ps.setInt(1, limit),
                (rs, i) -> RouteAnalyticsDto.builder()
                        .originAirport(rs.getString("origin_airport"))
                        .destAirport(rs.getString("dest_airport"))
                        .flightCount(rs.getInt("flight_count"))
                        .avgDurationMin(nullableDbl(rs.getObject("avg_duration")))
                        .avgDelayMin(nullableDbl(rs.getObject("avg_delay")))
                        .avgFuelKg(nullableDbl(rs.getObject("avg_fuel")))
                        .avgPathEfficiency(nullableDbl(rs.getObject("avg_efficiency")))
                        .mostCommonAircraft(rs.getString("top_aircraft"))
                        .mostCommonAirline(rs.getString("top_airline"))
                        .build()
            );
        } catch (Exception e) {
            log.warn("[Routes] Query failed: {}", e.getMessage());
            return Collections.emptyList();
        }
    }

    // ─────────────────────────────────────────────────────
    // Airline Efficiency Ranking
    // ─────────────────────────────────────────────────────

    @Cacheable("airlineEfficiency")
    public List<AirlineEfficiencyDto> getAirlineEfficiencyRanking(int lookbackDays) {
        String sql = """
            SELECT
                fe.airline_iata,
                MAX(al.name)              AS airline_name,
                AVG(fm.fuel_per_km)       AS avg_fuel_per_km,
                COUNT(*)                  AS flight_count
            FROM flights_enriched fe
            JOIN flight_metrics  fm ON fm.enriched_id = fe.id
            LEFT JOIN airlines   al ON al.iata_code = fe.airline_iata
            WHERE fe.enriched_at > NOW() - (? || ' days')::INTERVAL
              AND fm.fuel_per_km IS NOT NULL
              AND fe.airline_iata IS NOT NULL
            GROUP BY fe.airline_iata
            HAVING COUNT(*) >= 5
            ORDER BY avg_fuel_per_km ASC
            """;

        try {
            List<AirlineEfficiencyDto> results = jdbc.query(sql,
                ps -> ps.setInt(1, lookbackDays),
                (rs, i) -> AirlineEfficiencyDto.builder()
                        .airlineIata(rs.getString("airline_iata"))
                        .airlineName(rs.getString("airline_name"))
                        .avgFuelPerKm(rs.getDouble("avg_fuel_per_km"))
                        .flightCount(rs.getLong("flight_count"))
                        .efficiencyRank((double) (i + 1))
                        .build()
            );
            return results;
        } catch (Exception e) {
            log.warn("[Airlines] Ranking query failed: {}", e.getMessage());
            return Collections.emptyList();
        }
    }

    // ─────────────────────────────────────────────────────
    // Seasonal Impact Analysis
    // ─────────────────────────────────────────────────────

    public List<Map<String, Object>> getSeasonalImpact(String originAirport, String destAirport) {
        String sql = """
            SELECT
                EXTRACT(MONTH FROM fe.enriched_at)   AS month,
                TO_CHAR(fe.enriched_at, 'Month')     AS month_name,
                COUNT(*)                              AS flight_count,
                AVG(fm.estimated_duration_min)        AS avg_duration_min,
                AVG(fm.delay_minutes)                 AS avg_delay_min,
                AVG(fm.estimated_fuel_kg)             AS avg_fuel_kg,
                STDDEV(fm.estimated_duration_min)     AS duration_stddev
            FROM flights_enriched fe
            JOIN flight_metrics fm ON fm.enriched_id = fe.id
            WHERE fe.origin_airport = ?
              AND fe.dest_airport   = ?
              AND fe.enriched_at > NOW() - INTERVAL '1 year'
            GROUP BY EXTRACT(MONTH FROM fe.enriched_at), TO_CHAR(fe.enriched_at, 'Month')
            ORDER BY month
            """;

        return jdbc.query(sql, ps -> {
            ps.setString(1, originAirport);
            ps.setString(2, destAirport);
        }, (rs, i) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("month",        rs.getInt("month"));
            row.put("monthName",    rs.getString("month_name").trim());
            row.put("flightCount",  rs.getInt("flight_count"));
            row.put("avgDurationMin",  rs.getDouble("avg_duration_min"));
            row.put("avgDelayMin",     rs.getDouble("avg_delay_min"));
            row.put("avgFuelKg",       rs.getDouble("avg_fuel_kg"));
            row.put("durationStddev",  rs.getDouble("duration_stddev"));
            return row;
        });
    }

    // ─────────────────────────────────────────────────────
    // Conflict / Rerouting Patterns
    // ─────────────────────────────────────────────────────

    public List<Map<String, Object>> getReroutingHotspots() {
        String sql = """
            SELECT
                fe.origin_airport,
                fe.dest_airport,
                COUNT(*) FILTER (WHERE fm.rerouting_detected = true)  AS rerouting_count,
                COUNT(*)                                                AS total_flights,
                ROUND(
                    100.0 * COUNT(*) FILTER (WHERE fm.rerouting_detected = true) / COUNT(*),
                    2
                ) AS rerouting_pct,
                STRING_AGG(DISTINCT fm.rerouting_reason, '; ')         AS reasons
            FROM flights_enriched fe
            JOIN flight_metrics fm ON fm.enriched_id = fe.id
            WHERE fe.enriched_at > NOW() - INTERVAL '7 days'
              AND fe.origin_airport IS NOT NULL
            GROUP BY fe.origin_airport, fe.dest_airport
            HAVING COUNT(*) FILTER (WHERE fm.rerouting_detected = true) > 0
            ORDER BY rerouting_count DESC
            LIMIT 20
            """;

        return jdbc.query(sql, (rs, i) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("originAirport",   rs.getString("origin_airport"));
            row.put("destAirport",     rs.getString("dest_airport"));
            row.put("reroutingCount",  rs.getInt("rerouting_count"));
            row.put("totalFlights",    rs.getInt("total_flights"));
            row.put("reroutingPct",    rs.getDouble("rerouting_pct"));
            row.put("reasons",         rs.getString("reasons"));
            return row;
        });
    }

    // ─────────────────────────────────────────────────────
    // Aircraft Usage Patterns
    // ─────────────────────────────────────────────────────

    public List<Map<String, Object>> getAircraftUsagePatterns() {
        String sql = """
            SELECT
                fe.aircraft_model,
                fe.aircraft_type,
                COUNT(DISTINCT fe.origin_airport || '-' || fe.dest_airport) AS unique_routes,
                COUNT(*)                                                       AS total_flights,
                AVG(fm.estimated_fuel_kg)                                      AS avg_fuel_kg,
                AVG(fe.route_distance_km)                                      AS avg_distance_km,
                AVG(fm.avg_speed_kmh)                                          AS avg_speed_kmh
            FROM flights_enriched fe
            LEFT JOIN flight_metrics fm ON fm.enriched_id = fe.id
            WHERE fe.aircraft_model IS NOT NULL
              AND fe.enriched_at > NOW() - INTERVAL '30 days'
            GROUP BY fe.aircraft_model, fe.aircraft_type
            ORDER BY total_flights DESC
            LIMIT 30
            """;

        return jdbc.query(sql, (rs, i) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("aircraftModel",  rs.getString("aircraft_model"));
            row.put("aircraftType",   rs.getString("aircraft_type"));
            row.put("uniqueRoutes",   rs.getInt("unique_routes"));
            row.put("totalFlights",   rs.getInt("total_flights"));
            row.put("avgFuelKg",      rs.getDouble("avg_fuel_kg"));
            row.put("avgDistanceKm",  rs.getDouble("avg_distance_km"));
            row.put("avgSpeedKmh",    rs.getDouble("avg_speed_kmh"));
            return row;
        });
    }

    // ─────────────────────────────────────────────────────
    // Refresh materialized route_analytics table
    // ─────────────────────────────────────────────────────

    public void refreshRouteAnalytics() {
        log.info("[Routes] Refreshing route_analytics table...");
        try {
            jdbc.execute("""
                INSERT INTO route_analytics
                  (origin_airport, dest_airport, flight_count, avg_duration_min,
                   avg_delay_min, avg_fuel_kg, avg_path_efficiency,
                   most_common_aircraft, most_common_airline, last_updated)
                SELECT
                    fe.origin_airport,
                    fe.dest_airport,
                    COUNT(*)                           AS flight_count,
                    AVG(fm.estimated_duration_min)     AS avg_duration_min,
                    AVG(fm.delay_minutes)              AS avg_delay_min,
                    AVG(fm.estimated_fuel_kg)          AS avg_fuel_kg,
                    AVG(fm.path_efficiency_score)      AS avg_path_efficiency,
                    MODE() WITHIN GROUP (ORDER BY fe.aircraft_model) AS most_common_aircraft,
                    MODE() WITHIN GROUP (ORDER BY fe.airline_name)   AS most_common_airline,
                    NOW()
                FROM flights_enriched fe
                LEFT JOIN flight_metrics fm ON fm.enriched_id = fe.id
                WHERE fe.origin_airport IS NOT NULL AND fe.dest_airport IS NOT NULL
                GROUP BY fe.origin_airport, fe.dest_airport
                ON CONFLICT (origin_airport, dest_airport)
                DO UPDATE SET
                    flight_count        = EXCLUDED.flight_count,
                    avg_duration_min    = EXCLUDED.avg_duration_min,
                    avg_delay_min       = EXCLUDED.avg_delay_min,
                    avg_fuel_kg         = EXCLUDED.avg_fuel_kg,
                    avg_path_efficiency = EXCLUDED.avg_path_efficiency,
                    most_common_aircraft = EXCLUDED.most_common_aircraft,
                    most_common_airline  = EXCLUDED.most_common_airline,
                    last_updated         = NOW()
                """);
            log.info("[Routes] Route analytics refreshed.");
        } catch (Exception e) {
            log.error("[Routes] Refresh failed: {}", e.getMessage());
        }
    }

    private Double nullableDbl(Object o) {
        return o instanceof Number n ? n.doubleValue() : null;
    }
}
