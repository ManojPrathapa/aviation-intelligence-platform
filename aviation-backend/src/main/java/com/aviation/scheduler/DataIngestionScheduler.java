package com.aviation.scheduler;

import com.aviation.fuzz.AviationFuzzEngine;
import com.aviation.repository.FlightEnrichedRepository;
import com.aviation.service.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Central scheduler that drives the aviation data pipeline.
 *
 * Schedule summary:
 *  ┌─────────────────────────────────────────────────────┐
 *  │  Every 30s  → OpenSky flight ingestion              │
 *  │  Every 60s  → Flight enrichment                     │
 *  │  Every 2m   → Compute flight metrics + fuel         │
 *  │  Every 5m   → Run ML prediction pipeline            │
 *  │  Every 1h   → Refresh route analytics table         │
 *  │  Every 6h   → Retrain ML models                     │
 *  │  Daily 2am  → Fuzz test run                         │
 *  │  Daily 3am  → Old data cleanup                      │
 *  └─────────────────────────────────────────────────────┘
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DataIngestionScheduler {

    private final OpenSkyIngestionService openSkyService;
    private final FlightEnrichmentService enrichmentService;
    private final FuelEstimationService   fuelService;
    private final MLPipelineService       mlPipelineService;
    private final RouteOptimizationService routeService;
    private final AviationFuzzEngine      fuzzEngine;
    private final FlightEnrichedRepository enrichedRepo;

    @Value("${aviation.fuzz.enabled:true}")
    private boolean fuzzEnabled;

    // Pipeline lock: prevent overlapping long-running tasks
    private final AtomicBoolean pipelineLock = new AtomicBoolean(false);

    // ─────────────────────────────────────────────────────
    // 1. OpenSky Ingestion – every 30 seconds
    // ─────────────────────────────────────────────────────

    @Scheduled(fixedDelayString = "${aviation.ingestion.opensky.interval-ms:30000}",
               initialDelay = 5000)
    public void ingestOpenSkyData() {
        try {
            int stored = openSkyService.ingestLiveFlights();
            if (stored > 0) {
                log.debug("[Scheduler] OpenSky: +{} flights", stored);
            }
        } catch (Exception e) {
            log.error("[Scheduler] OpenSky ingestion error: {}", e.getMessage());
        }
    }

    // ─────────────────────────────────────────────────────
    // 2. Flight Enrichment – every 60 seconds
    // ─────────────────────────────────────────────────────

    @Scheduled(fixedDelayString = "${aviation.ingestion.enrichment.interval-ms:60000}",
               initialDelay = 15000)
    public void enrichFlights() {
        try {
            int enriched = enrichmentService.enrichRecentFlights(2); // last 2 minutes
            if (enriched > 0) {
                log.debug("[Scheduler] Enriched {} flights", enriched);
            }
        } catch (Exception e) {
            log.error("[Scheduler] Enrichment error: {}", e.getMessage());
        }
    }

    // ─────────────────────────────────────────────────────
    // 3. Metrics Computation – every 2 minutes
    // ─────────────────────────────────────────────────────

    @Scheduled(fixedDelayString = "${aviation.ingestion.metrics.interval-ms:120000}",
               initialDelay = 30000)
    public void computeMetrics() {
        try {
            var recent = enrichedRepo.findAll().stream()
                    .filter(fe -> fe.getEnrichedAt() != null
                            && fe.getEnrichedAt().isAfter(Instant.now().minusSeconds(130)))
                    .toList();

            if (!recent.isEmpty()) {
                int computed = fuelService.computeMetrics(recent);
                log.debug("[Scheduler] Computed metrics for {} flights", computed);
            }
        } catch (Exception e) {
            log.error("[Scheduler] Metrics computation error: {}", e.getMessage());
        }
    }

    // ─────────────────────────────────────────────────────
    // 4. ML Prediction Pipeline – every 5 minutes
    // ─────────────────────────────────────────────────────

    @Scheduled(fixedDelayString = "${aviation.ingestion.prediction.interval-ms:300000}",
               initialDelay = 60000)
    public void runMLPipeline() {
        if (!pipelineLock.compareAndSet(false, true)) {
            log.debug("[Scheduler] ML pipeline already running, skipping.");
            return;
        }
        try {
            int predictions = mlPipelineService.runPredictionPipeline();
            log.debug("[Scheduler] ML pipeline: {} predictions generated", predictions);
        } catch (Exception e) {
            log.error("[Scheduler] ML pipeline error: {}", e.getMessage());
        } finally {
            pipelineLock.set(false);
        }
    }

    // ─────────────────────────────────────────────────────
    // 5. Route Analytics Refresh – every 1 hour
    // ─────────────────────────────────────────────────────

    @Scheduled(fixedDelayString = "${aviation.ingestion.route-analytics.interval-ms:3600000}",
               initialDelay = 120000)
    public void refreshRouteAnalytics() {
        try {
            routeService.refreshRouteAnalytics();
            log.info("[Scheduler] Route analytics refreshed.");
        } catch (Exception e) {
            log.error("[Scheduler] Route analytics refresh error: {}", e.getMessage());
        }
    }

    // ─────────────────────────────────────────────────────
    // 6. Fuzz Testing – daily at 02:00 UTC
    // ─────────────────────────────────────────────────────

    @Scheduled(cron = "${aviation.fuzz.schedule-cron:0 0 2 * * *}")
    public void runFuzzTests() {
        if (!fuzzEnabled) {
            log.info("[Scheduler] Fuzz testing disabled.");
            return;
        }
        log.info("[Scheduler] ══ Starting scheduled fuzz test run ══");
        try {
            AviationFuzzEngine.FuzzReport report = fuzzEngine.runAllSuites();
            log.info("[Scheduler] Fuzz complete. Coverage hits: {}, Suites: {}",
                    report.totalCoverageHits, report.suites.size());
        } catch (Exception e) {
            log.error("[Scheduler] Fuzz testing error: {}", e.getMessage());
        }
    }

    // ─────────────────────────────────────────────────────
    // 7. Data Cleanup – daily at 03:00 UTC (keep last 7 days)
    // ─────────────────────────────────────────────────────

    @Scheduled(cron = "0 0 3 * * *")
    public void cleanupOldData() {
        try {
            Instant cutoff = Instant.now().minusSeconds(7 * 24 * 3600L);
            int deleted = openSkyService.deleteOlderThan(cutoff); // delegate to service
            log.info("[Scheduler] Cleanup: deleted {} raw records older than 7 days", deleted);
        } catch (Exception e) {
            log.error("[Scheduler] Cleanup error: {}", e.getMessage());
        }
    }

    // ─────────────────────────────────────────────────────
    // 8. Health log – every 10 minutes
    // ─────────────────────────────────────────────────────

    @Scheduled(fixedDelay = 600000, initialDelay = 60000)
    public void logSystemHealth() {
        log.info("[Scheduler] Health check – LSTM trained: {} | Clusters: {} | Version: {}",
                mlPipelineService.isLstmModelTrained(),
                mlPipelineService.isClusterModelTrained(),
                mlPipelineService.getLstmModelVersion());
    }
}
