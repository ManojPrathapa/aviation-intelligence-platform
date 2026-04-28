package com.aviation.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Data Transfer Objects for the Aviation Intelligence API.
 */
public final class Dto {

    private Dto() {}

    // ──────────────────────────────────────────────────────
    // Live Flight State (from OpenSky)
    // ──────────────────────────────────────────────────────
    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class LiveFlightDto {
        private String icao24;
        private String callsign;
        private String originCountry;
        private Double latitude;
        private Double longitude;
        private Double altitude;
        private Double velocity;
        private Double heading;
        private Double verticalRate;
        private Boolean onGround;
        private String flightPhase;
        private String airlineName;
        private String aircraftModel;
        private String originAirport;
        private String destAirport;
        private Instant capturedAt;
    }

    // ──────────────────────────────────────────────────────
    // Flight Metrics Response
    // ──────────────────────────────────────────────────────
    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class FlightMetricsDto {
        private String icao24;
        private String callsign;
        private String airlineName;
        private String aircraftModel;
        private Double avgSpeedKmh;
        private Double maxSpeedKmh;
        private Double avgAltitudeM;
        private Double estimatedDurationMin;
        private Double estimatedFuelKg;
        private Double fuelPerKm;
        private Double co2Kg;
        private Double pathEfficiencyScore;
        private Double delayMinutes;
        private Boolean reroutingDetected;
        private String reroutingReason;
        private Instant computedAt;
    }

    // ──────────────────────────────────────────────────────
    // Prediction Response
    // ──────────────────────────────────────────────────────
    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class PredictionDto {
        private String icao24;
        private String callsign;
        private String modelVersion;
        private Instant predictedArrival;
        private Double predictedDurationMin;
        private Double delayProbability;
        private Double delayMinutesPred;
        private Double optimalRouteScore;
        private Double fuelEfficiencyPred;
        private Double anomalyScore;
        private Boolean isAnomaly;
        private Integer clusterId;
        private Double confidenceScore;
        private Instant predictedAt;
    }

    // ──────────────────────────────────────────────────────
    // Route Analytics
    // ──────────────────────────────────────────────────────
    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class RouteAnalyticsDto {
        private String originAirport;
        private String destAirport;
        private Integer flightCount;
        private Double avgDurationMin;
        private Double avgDelayMin;
        private Double avgFuelKg;
        private Double avgPathEfficiency;
        private String mostCommonAircraft;
        private String mostCommonAirline;
    }

    // ──────────────────────────────────────────────────────
    // Airline Efficiency Ranking
    // ──────────────────────────────────────────────────────
    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class AirlineEfficiencyDto {
        private String airlineIata;
        private String airlineName;
        private Double avgFuelPerKm;
        private Long flightCount;
        private Double efficiencyRank;
    }

    // ──────────────────────────────────────────────────────
    // Dashboard Summary
    // ──────────────────────────────────────────────────────
    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class DashboardSummaryDto {
        private Long liveFlightCount;
        private Long totalFlightsIngested;
        private Long anomalyCount;
        private Double avgPathEfficiency;
        private Double avgFuelPerKm;
        private Double avgDelayMinutes;
        private List<RouteAnalyticsDto> topRoutes;
        private List<AirlineEfficiencyDto> airlineRankings;
        private Map<String, Long> flightsByCountry;
        private Map<String, Long> clusterDistribution;
        private Instant generatedAt;
    }

    // ──────────────────────────────────────────────────────
    // Fuzz Test Summary
    // ──────────────────────────────────────────────────────
    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class FuzzSummaryDto {
        private String testSuite;
        private Integer totalIterations;
        private Integer passed;
        private Integer failed;
        private Integer exceptions;
        private Double passRate;
        private Long avgDurationMs;
        private List<Map<String, Object>> recentFailures;
        private Instant lastRun;
    }

    // ──────────────────────────────────────────────────────
    // Generic API Response Wrapper
    // ──────────────────────────────────────────────────────
    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class ApiResponse<T> {
        private boolean success;
        private String message;
        private T data;
        private Integer total;
        private Instant timestamp;

        public static <T> ApiResponse<T> ok(T data) {
            return ApiResponse.<T>builder()
                    .success(true)
                    .data(data)
                    .timestamp(Instant.now())
                    .build();
        }

        public static <T> ApiResponse<T> ok(T data, int total) {
            return ApiResponse.<T>builder()
                    .success(true)
                    .data(data)
                    .total(total)
                    .timestamp(Instant.now())
                    .build();
        }

        public static <T> ApiResponse<T> error(String message) {
            return ApiResponse.<T>builder()
                    .success(false)
                    .message(message)
                    .timestamp(Instant.now())
                    .build();
        }
    }
}
