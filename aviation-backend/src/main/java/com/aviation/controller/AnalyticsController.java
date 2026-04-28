package com.aviation.controller;

import com.aviation.dto.Dto.*;
import com.aviation.repository.FlightMetricsRepository;
import com.aviation.repository.PredictionRepository;
import com.aviation.repository.FlightRawRepository;
import com.aviation.service.RouteOptimizationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Analytics API: routes, efficiency, seasonal trends, dashboard.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/analytics")
@RequiredArgsConstructor
@Tag(name = "Analytics", description = "Route and efficiency analytics")
public class AnalyticsController {

    private final RouteOptimizationService routeService;
    private final FlightMetricsRepository  metricsRepo;
    private final PredictionRepository     predRepo;
    private final FlightRawRepository      rawRepo;

    // ─────────────────────────────────────────────────────
    // Dashboard Summary
    // ─────────────────────────────────────────────────────

    @GetMapping("/dashboard")
    @Cacheable("dashboardSummary")
    @Operation(summary = "Full dashboard summary: live counts, top routes, rankings")
    public ResponseEntity<ApiResponse<DashboardSummaryDto>> getDashboard() {
        Instant now = Instant.now();
        Instant since24h = now.minusSeconds(86400);

        List<RouteAnalyticsDto> topRoutes    = routeService.getTopRoutes(10, 24);
        List<AirlineEfficiencyDto> rankings  = routeService.getAirlineEfficiencyRanking(7);

        Double avgPathEff = metricsRepo.avgPathEfficiencySince(since24h);
        Double avgAnomaly = predRepo.avgAnomalyScore(since24h);

        List<Object[]> countryRows = rawRepo.topCountriesLastHour();
        Map<String, Long> byCountry = new java.util.LinkedHashMap<>();
        for (Object[] row : countryRows) {
            byCountry.put(row[0] != null ? row[0].toString() : "Unknown",
                    ((Number) row[1]).longValue());
        }

        List<Object[]> clusterRows = predRepo.clusterDistribution(since24h);
        Map<String, Long> clusterDist = new java.util.LinkedHashMap<>();
        for (Object[] row : clusterRows) {
            clusterDist.put("Cluster " + row[0], ((Number) row[1]).longValue());
        }

        DashboardSummaryDto summary = DashboardSummaryDto.builder()
                .liveFlightCount(rawRepo.countIngestedBetween(now.minusSeconds(60), now))
                .totalFlightsIngested(rawRepo.count())
                .anomalyCount((long) predRepo.findByIsAnomalyTrueOrderByPredictedAtDesc().size())
                .avgPathEfficiency(avgPathEff)
                .avgDelayMinutes(null)  // computed from route analytics
                .topRoutes(topRoutes)
                .airlineRankings(rankings)
                .flightsByCountry(byCountry)
                .clusterDistribution(clusterDist)
                .generatedAt(now)
                .build();

        return ResponseEntity.ok(ApiResponse.ok(summary));
    }

    // ─────────────────────────────────────────────────────
    // Routes
    // ─────────────────────────────────────────────────────

    @GetMapping("/routes")
    @Operation(summary = "Most frequent routes with efficiency metrics")
    public ResponseEntity<ApiResponse<List<RouteAnalyticsDto>>> getTopRoutes(
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(defaultValue = "24") int lookbackHours) {

        List<RouteAnalyticsDto> routes = routeService.getTopRoutes(limit, lookbackHours);
        return ResponseEntity.ok(ApiResponse.ok(routes, routes.size()));
    }

    @GetMapping("/routes/seasonal")
    @Operation(summary = "Seasonal impact analysis for a specific route")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> getSeasonalImpact(
            @RequestParam String origin,
            @RequestParam String dest) {

        List<Map<String, Object>> data = routeService.getSeasonalImpact(
                origin.toUpperCase(), dest.toUpperCase());

        if (data.isEmpty()) {
            return ResponseEntity.ok(ApiResponse.<List<Map<String, Object>>>error(
                    "No seasonal data for route " + origin + "→" + dest));
        }
        return ResponseEntity.ok(ApiResponse.ok(data, data.size()));
    }

    @GetMapping("/routes/rerouting")
    @Operation(summary = "Rerouting hotspots: routes with highest deviation frequency")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> getReroutingHotspots() {
        List<Map<String, Object>> hotspots = routeService.getReroutingHotspots();
        return ResponseEntity.ok(ApiResponse.ok(hotspots, hotspots.size()));
    }

    // ─────────────────────────────────────────────────────
    // Airline Efficiency
    // ─────────────────────────────────────────────────────

    @GetMapping("/airlines/efficiency")
    @Cacheable("airlineEfficiency")
    @Operation(summary = "Airline efficiency ranking by fuel per km")
    public ResponseEntity<ApiResponse<List<AirlineEfficiencyDto>>> getAirlineEfficiency(
            @RequestParam(defaultValue = "7") int lookbackDays) {

        List<AirlineEfficiencyDto> rankings = routeService.getAirlineEfficiencyRanking(lookbackDays);
        return ResponseEntity.ok(ApiResponse.ok(rankings, rankings.size()));
    }

    // ─────────────────────────────────────────────────────
    // Aircraft Usage Patterns
    // ─────────────────────────────────────────────────────

    @GetMapping("/aircraft/usage")
    @Operation(summary = "Aircraft usage patterns: which types fly which routes")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> getAircraftUsage() {
        List<Map<String, Object>> patterns = routeService.getAircraftUsagePatterns();
        return ResponseEntity.ok(ApiResponse.ok(patterns, patterns.size()));
    }

    // ─────────────────────────────────────────────────────
    // Flight Metrics
    // ─────────────────────────────────────────────────────

    @GetMapping("/metrics/rerouted")
    @Operation(summary = "Flights where rerouting was detected")
    public ResponseEntity<ApiResponse<List<FlightMetricsDto>>> getReroutedFlights() {
        var list = metricsRepo.findReroutedFlights();
        var dtos = list.stream()
                .map(m -> FlightMetricsDto.builder()
                        .icao24(m.getIcao24())
                        .callsign(m.getCallsign())
                        .avgSpeedKmh(m.getAvgSpeedKmh())
                        .avgAltitudeM(m.getAvgAltitudeM())
                        .estimatedFuelKg(m.getEstimatedFuelKg())
                        .pathEfficiencyScore(m.getPathEfficiencyScore())
                        .reroutingDetected(m.getReroutingDetected())
                        .reroutingReason(m.getReroutingReason())
                        .computedAt(m.getComputedAt())
                        .build())
                .toList();
        return ResponseEntity.ok(ApiResponse.ok(dtos, dtos.size()));
    }
}
