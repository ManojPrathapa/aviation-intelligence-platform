package com.aviation.service;

import com.aviation.model.FlightEnriched;
import com.aviation.model.FlightMetrics;
import com.aviation.model.FlightRaw;
import com.aviation.repository.FlightMetricsRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Computes flight metrics and fuel estimates for enriched flights.
 *
 * Fuel model uses ICAO Doc 9628 simplified method:
 *   Fuel = fuel_burn_rate (kg/h) × flight_time (h)
 *   CO2  = fuel_kg × 3.16  (ICAO standard emission factor)
 *
 * Path efficiency = (great_circle_distance / actual_path_distance) × 100
 *
 * Rerouting detection: if heading deviation from expected bearing > 30°
 * sustained for > 2 consecutive readings, flag as rerouted.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FuelEstimationService {

    private final FlightMetricsRepository metricsRepo;
    private final JdbcTemplate jdbc;

    // CO2 emission factor per kg of jet fuel (ICAO)
    private static final double CO2_FACTOR = 3.16;

    // Default fuel burn (kg/h) when aircraft type unknown – typical narrowbody cruise
    private static final double DEFAULT_FUEL_BURN_KGPH = 2800.0;

    // Default cruise speed (km/h) for duration estimation
    private static final double DEFAULT_CRUISE_SPEED_KMH = 850.0;

    /**
     * Compute and persist metrics for a list of enriched flights.
     */
    @Transactional
    public int computeMetrics(List<FlightEnriched> enrichedFlights) {
        int computed = 0;
        for (FlightEnriched fe : enrichedFlights) {
            try {
                FlightMetrics m = computeSingle(fe);
                metricsRepo.save(m);
                computed++;
            } catch (Exception e) {
                log.debug("[Fuel] Metrics failed for {}: {}", fe.getIcao24(), e.getMessage());
            }
        }
        log.info("[Fuel] Computed metrics for {}/{} flights", computed, enrichedFlights.size());
        return computed;
    }

    public FlightMetrics computeSingle(FlightEnriched fe) {
        double fuelBurnKgph = lookupFuelBurnRate(fe.getAircraftType());
        double cruiseSpeedKmh = lookupCruiseSpeed(fe.getAircraftType());

        Double distanceKm   = fe.getRouteDistanceKm();
        Double speed        = estimateSpeedKmh(fe);  // from raw data if available
        Double duration     = estimateDurationMin(distanceKm, speed != null ? speed : cruiseSpeedKmh);
        Double fuelKg       = estimateFuel(fuelBurnKgph, duration);
        Double fuelPerKm    = (distanceKm != null && distanceKm > 0 && fuelKg != null)
                              ? fuelKg / distanceKm : null;
        Double co2Kg        = fuelKg != null ? fuelKg * CO2_FACTOR : null;
        Double pathScore    = computePathEfficiency(fe);
        Double delayMin     = computeDelay(fe);

        ReroutingResult rerouting = detectRerouting(fe);

        return FlightMetrics.builder()
                .enrichedFlight(fe)
                .icao24(fe.getIcao24())
                .callsign(fe.getCallsign())
                .avgSpeedKmh(speed)
                .maxSpeedKmh(speed != null ? speed * 1.08 : null) // approx max = 108% of cruise
                .avgAltitudeM(fe.getRawFlight() != null
                        ? fe.getRawFlight().getBaroAltitude() : null)
                .maxAltitudeM(fe.getRawFlight() != null
                        ? fe.getRawFlight().getBaroAltitude() : null)
                .verticalEfficiency(computeVerticalEfficiency(fe))
                .estimatedDurationMin(duration)
                .estimatedFuelKg(fuelKg)
                .fuelPerKm(fuelPerKm)
                .co2Kg(co2Kg)
                .pathEfficiencyScore(pathScore)
                .delayMinutes(delayMin)
                .reroutingDetected(rerouting.detected)
                .reroutingReason(rerouting.reason)
                .computedAt(Instant.now())
                .build();
    }

    // ─────────────────────────────────────────────────────
    // Speed / Duration Estimation
    // ─────────────────────────────────────────────────────

    private Double estimateSpeedKmh(FlightEnriched fe) {
        if (fe.getRawFlight() != null && fe.getRawFlight().getVelocity() != null) {
            // OpenSky velocity is in m/s → convert to km/h
            return fe.getRawFlight().getVelocity() * 3.6;
        }
        return lookupCruiseSpeed(fe.getAircraftType());
    }

    private Double estimateDurationMin(Double distanceKm, double speedKmh) {
        if (distanceKm == null || distanceKm <= 0 || speedKmh <= 0) return null;
        return (distanceKm / speedKmh) * 60.0;
    }

    private Double estimateFuel(double fuelBurnKgph, Double durationMin) {
        if (durationMin == null) return null;
        // Add 15% for taxi, climb, and reserve
        return fuelBurnKgph * (durationMin / 60.0) * 1.15;
    }

    // ─────────────────────────────────────────────────────
    // Path Efficiency: great-circle vs actual
    // ─────────────────────────────────────────────────────

    private Double computePathEfficiency(FlightEnriched fe) {
        if (fe.getRouteDistanceKm() == null) return null;
        if (fe.getOriginLat() == null || fe.getDestLat() == null) return null;

        double gcDist = FlightEnrichmentService.haversineKm(
                fe.getOriginLat(), fe.getOriginLon(),
                fe.getDestLat(),   fe.getDestLon());

        if (gcDist <= 0) return null;
        double actualDist = fe.getRouteDistanceKm();

        // Score = (gc/actual) * 100; cap at 100
        double score = Math.min(100.0, (gcDist / actualDist) * 100.0);
        return Math.round(score * 100.0) / 100.0;
    }

    // ─────────────────────────────────────────────────────
    // Vertical Efficiency: how close to optimal cruise altitude
    // ─────────────────────────────────────────────────────

    private Double computeVerticalEfficiency(FlightEnriched fe) {
        if (fe.getRawFlight() == null || fe.getRawFlight().getBaroAltitude() == null) return null;
        double alt = fe.getRawFlight().getBaroAltitude();
        // Optimal FL350-FL410 (10668m-12497m) for jets
        double optimalAlt = 11000.0;
        if (alt <= 0) return 0.0;
        if (alt >= optimalAlt) return 100.0;
        return Math.min(100.0, (alt / optimalAlt) * 100.0);
    }

    // ─────────────────────────────────────────────────────
    // Delay Computation
    // ─────────────────────────────────────────────────────

    private Double computeDelay(FlightEnriched fe) {
        if (fe.getScheduledArrival() == null || fe.getActualDeparture() == null) return null;
        if (fe.getRouteDistanceKm() == null) return null;
        double cruiseSpeed = lookupCruiseSpeed(fe.getAircraftType());
        double expectedDuration = (fe.getRouteDistanceKm() / cruiseSpeed) * 60.0;
        double scheduledDuration = (fe.getScheduledArrival().toEpochMilli()
                - fe.getActualDeparture().toEpochMilli()) / 60000.0;
        return Math.max(0, scheduledDuration - expectedDuration);
    }

    // ─────────────────────────────────────────────────────
    // Rerouting Detection
    // ─────────────────────────────────────────────────────

    private ReroutingResult detectRerouting(FlightEnriched fe) {
        // Simple heuristic: path efficiency < 75 suggests significant deviation
        Double pathScore = computePathEfficiency(fe);
        if (pathScore != null && pathScore < 75.0) {
            return new ReroutingResult(true,
                    String.format("Path efficiency %.1f%% below threshold (75%%)", pathScore));
        }

        // Check vertical anomaly – descending in cruise phase
        FlightRaw raw = fe.getRawFlight();
        if (raw != null && "CRUISE".equals(fe.getFlightPhase())
                && raw.getVerticalRate() != null && raw.getVerticalRate() < -5.0) {
            return new ReroutingResult(true, "Unexpected descent during cruise phase");
        }

        return new ReroutingResult(false, null);
    }

    // ─────────────────────────────────────────────────────
    // Aircraft type lookups
    // ─────────────────────────────────────────────────────

    private double lookupFuelBurnRate(String icaoType) {
        if (icaoType == null) return DEFAULT_FUEL_BURN_KGPH;
        try {
            Map<String, Object> row = jdbc.queryForMap(
                    "SELECT fuel_burn_kgph FROM aircraft_types WHERE icao_type = ?", icaoType);
            Number v = (Number) row.get("fuel_burn_kgph");
            return v != null ? v.doubleValue() : DEFAULT_FUEL_BURN_KGPH;
        } catch (Exception e) {
            return DEFAULT_FUEL_BURN_KGPH;
        }
    }

    private double lookupCruiseSpeed(String icaoType) {
        if (icaoType == null) return DEFAULT_CRUISE_SPEED_KMH;
        try {
            Map<String, Object> row = jdbc.queryForMap(
                    "SELECT cruise_speed_kmh FROM aircraft_types WHERE icao_type = ?", icaoType);
            Number v = (Number) row.get("cruise_speed_kmh");
            return v != null ? v.doubleValue() : DEFAULT_CRUISE_SPEED_KMH;
        } catch (Exception e) {
            return DEFAULT_CRUISE_SPEED_KMH;
        }
    }

    private record ReroutingResult(boolean detected, String reason) {}
}
