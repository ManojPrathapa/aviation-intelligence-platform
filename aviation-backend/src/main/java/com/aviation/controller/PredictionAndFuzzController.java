package com.aviation.controller;

import com.aviation.dto.Dto.*;
import com.aviation.fuzz.AviationFuzzEngine;
import com.aviation.model.Prediction;
import com.aviation.repository.PredictionRepository;
import com.aviation.service.MLPipelineService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

// ══════════════════════════════════════════════════════════
// Prediction Controller
// ══════════════════════════════════════════════════════════
@Slf4j
@RestController
@RequestMapping("/api/v1/prediction")
@RequiredArgsConstructor
@Tag(name = "Prediction", description = "ML model predictions for flights")
class PredictionController {

    private final PredictionRepository predRepo;
    private final MLPipelineService    mlService;

    @GetMapping("/arrival/{icao24}")
    @Operation(summary = "Latest arrival time prediction for an aircraft")
    public ResponseEntity<ApiResponse<PredictionDto>> getPrediction(
            @PathVariable String icao24) {

        return predRepo.findTopByIcao24OrderByPredictedAtDesc(icao24)
                .map(p -> ResponseEntity.ok(ApiResponse.ok(toDto(p))))
                .orElse(ResponseEntity.ok(ApiResponse.error("No prediction for " + icao24)));
    }

    @GetMapping("/anomalies")
    @Operation(summary = "Flights flagged as anomalous by the ML model")
    public ResponseEntity<ApiResponse<List<PredictionDto>>> getAnomalies(
            @RequestParam(defaultValue = "50") int limit) {

        List<PredictionDto> dtos = predRepo.findByIsAnomalyTrueOrderByPredictedAtDesc()
                .stream().limit(limit).map(this::toDto).collect(Collectors.toList());

        return ResponseEntity.ok(ApiResponse.ok(dtos, dtos.size()));
    }

    @GetMapping("/high-delay-risk")
    @Operation(summary = "Flights with delay probability above threshold")
    public ResponseEntity<ApiResponse<List<PredictionDto>>> getHighDelayRisk(
            @RequestParam(defaultValue = "0.7") double threshold) {

        List<PredictionDto> dtos = predRepo
                .findHighDelayRisk(threshold, Instant.now().minusSeconds(3600))
                .stream().map(this::toDto).collect(Collectors.toList());

        return ResponseEntity.ok(ApiResponse.ok(dtos, dtos.size()));
    }

    @PostMapping("/pipeline/trigger")
    @Operation(summary = "Manually trigger the ML prediction pipeline")
    public ResponseEntity<ApiResponse<Map<String, Object>>> triggerPipeline() {
        int count = mlService.runPredictionPipeline();
        return ResponseEntity.ok(ApiResponse.ok(Map.of(
                "predictionsGenerated", count,
                "lstmVersion", mlService.getLstmModelVersion(),
                "triggeredAt", Instant.now()
        )));
    }

    @GetMapping("/model/status")
    @Operation(summary = "ML model status: trained, version, cluster labels")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getModelStatus() {
        return ResponseEntity.ok(ApiResponse.ok(Map.of(
                "lstmTrained",    mlService.isLstmModelTrained(),
                "clustersTrained", mlService.isClusterModelTrained(),
                "modelVersion",   mlService.getLstmModelVersion()
        )));
    }

    @GetMapping("/clusters")
    @Operation(summary = "Cluster distribution for recent predictions")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> getClusterDistribution() {
        List<Object[]> rows = predRepo.clusterDistribution(Instant.now().minusSeconds(86400));
        List<Map<String, Object>> result = rows.stream()
                .map(r -> Map.<String, Object>of(
                        "clusterId", r[0],
                        "count",     r[1]))
                .collect(Collectors.toList());
        return ResponseEntity.ok(ApiResponse.ok(result, result.size()));
    }

    private PredictionDto toDto(Prediction p) {
        return PredictionDto.builder()
                .icao24(p.getIcao24())
                .callsign(p.getCallsign())
                .modelVersion(p.getModelVersion())
                .predictedArrival(p.getPredictedArrival())
                .predictedDurationMin(p.getPredictedDurationMin())
                .delayProbability(p.getDelayProbability())
                .delayMinutesPred(p.getDelayMinutesPred())
                .optimalRouteScore(p.getOptimalRouteScore())
                .fuelEfficiencyPred(p.getFuelEfficiencyPred())
                .anomalyScore(p.getAnomalyScore())
                .isAnomaly(p.getIsAnomaly())
                .clusterId(p.getClusterId())
                .confidenceScore(p.getConfidenceScore())
                .predictedAt(p.getPredictedAt())
                .build();
    }
}

// ══════════════════════════════════════════════════════════
// Fuzz Controller
// ══════════════════════════════════════════════════════════
@Slf4j
@RestController
@RequestMapping("/api/v1/fuzz")
@RequiredArgsConstructor
@Tag(name = "Fuzz Testing", description = "Aviation ETL fuzz testing pipeline")
class FuzzController {

    private final AviationFuzzEngine fuzzEngine;
    private final JdbcTemplate       jdbc;

    @PostMapping("/run")
    @Operation(summary = "Trigger a full fuzz test run across all ETL suites")
    public ResponseEntity<ApiResponse<Map<String, Object>>> runFuzz() {
        log.info("[API] Manual fuzz test run triggered");
        AviationFuzzEngine.FuzzReport report = fuzzEngine.runAllSuites();

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("totalCoverageHits", report.totalCoverageHits);
        summary.put("generatedAt", report.generatedAt);
        summary.put("suites", report.suites.stream().map(s -> Map.of(
                "name",     s.name,
                "total",    s.results.size(),
                "passed",   s.passed,
                "failed",   s.failures,
                "passRate", s.passRate()
        )).collect(Collectors.toList()));

        return ResponseEntity.ok(ApiResponse.ok(summary));
    }

    @PostMapping("/run/{suite}")
    @Operation(summary = "Run a specific fuzz suite: ingest|enrichment|fuel|features|coords")
    public ResponseEntity<ApiResponse<Map<String, Object>>> runSuite(
            @PathVariable String suite) {

        AviationFuzzEngine.SuiteResult result = switch (suite.toLowerCase()) {
            case "ingest"      -> fuzzEngine.fuzzIngestLayer();
            case "enrichment"  -> fuzzEngine.fuzzEnrichmentLayer();
            case "fuel"        -> fuzzEngine.fuzzFuelEstimation();
            case "features"    -> fuzzEngine.fuzzFeatureEngineering();
            case "coords"      -> fuzzEngine.fuzzCoordinateValidation();
            default -> throw new IllegalArgumentException("Unknown suite: " + suite);
        };

        return ResponseEntity.ok(ApiResponse.ok(Map.of(
                "suite",    result.name,
                "total",    result.results.size(),
                "passed",   result.passed,
                "failed",   result.failures,
                "passRate", result.passRate()
        )));
    }

    @GetMapping("/results")
    @Operation(summary = "Recent fuzz test results from the database")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> getResults(
            @RequestParam(defaultValue = "FAIL") String status,
            @RequestParam(defaultValue = "50")   int limit) {

        List<Map<String, Object>> rows = jdbc.queryForList("""
            SELECT test_suite, result, exception_type, exception_msg,
                   duration_ms, iteration, run_at
            FROM fuzz_test_results
            WHERE result = ?
            ORDER BY run_at DESC
            LIMIT ?
            """, status, limit);

        return ResponseEntity.ok(ApiResponse.ok(rows, rows.size()));
    }

    @GetMapping("/summary")
    @Operation(summary = "Fuzz test summary statistics by suite")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> getFuzzSummary() {
        List<Map<String, Object>> rows = jdbc.queryForList("""
            SELECT
                test_suite,
                COUNT(*)                                         AS total,
                COUNT(*) FILTER (WHERE result = 'PASS')         AS passed,
                COUNT(*) FILTER (WHERE result IN ('FAIL','PROPERTY_VIOLATION')) AS failed,
                ROUND(
                    100.0 * COUNT(*) FILTER (WHERE result = 'PASS') / COUNT(*),
                    1
                )                                               AS pass_rate,
                AVG(duration_ms)                                AS avg_ms,
                MAX(run_at)                                     AS last_run
            FROM fuzz_test_results
            GROUP BY test_suite
            ORDER BY test_suite
            """);

        return ResponseEntity.ok(ApiResponse.ok(rows, rows.size()));
    }
}
