package com.aviation.service;

import com.aviation.ml.*;
import com.aviation.model.*;
import com.aviation.repository.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Orchestrates the full ML pipeline:
 *   1. Load enriched flights + metrics from DB
 *   2. Build feature vectors via FeatureEngineering
 *   3. Add samples to AnomalyDetection buffer
 *   4. Run LSTM prediction for each flight
 *   5. Assign K-Means cluster
 *   6. Persist Prediction records
 *   7. Trigger model retraining when enough data is available
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MLPipelineService {

    private final FlightEnrichedRepository enrichedRepo;
    private final FlightMetricsRepository metricsRepo;
    private final PredictionRepository predictionRepo;
    private final JdbcTemplate jdbc;

    private final FeatureEngineering featureEng;
    private final FlightTimePredictionModel lstmModel;
    private final AnomalyDetectionModel anomalyModel;
    private final RouteClusteringModel clusterModel;

    private static final int LOOKBACK_MINUTES = 10;
    private static final int MIN_CLUSTER_SAMPLES = 200;
    private static final int MIN_LSTM_SAMPLES    = 100;

    // ─────────────────────────────────────────────────────
    // Main pipeline entry point
    // ─────────────────────────────────────────────────────

    @Transactional
    public int runPredictionPipeline() {
        Instant since = Instant.now().minusSeconds(LOOKBACK_MINUTES * 60L);
        List<FlightEnriched> recentFlights = enrichedRepo.findAll().stream()
                .filter(fe -> fe.getEnrichedAt() != null && fe.getEnrichedAt().isAfter(since))
                .collect(Collectors.toList());

        if (recentFlights.isEmpty()) {
            log.debug("[ML] No recent flights to process.");
            return 0;
        }

        log.info("[ML] Running prediction pipeline on {} flights...", recentFlights.size());

        // Pre-load route delay averages for feature engineering
        Map<String, Double> routeDelayMap = loadRouteDelayMap();

        List<Prediction> predictions = new ArrayList<>();
        List<double[]>   allFeatures = new ArrayList<>();
        List<double[][]> lstmWindows = new ArrayList<>();
        List<double[]>   lstmTargets = new ArrayList<>();

        for (FlightEnriched fe : recentFlights) {
            try {
                // Find matching metrics
                FlightMetrics fm = findMetrics(fe);

                // Extract features
                double[] features = featureEng.extractFeatures(fe, fm, routeDelayMap);
                allFeatures.add(features);

                // Feed anomaly detector
                anomalyModel.addSample(features);

                // Build LSTM window (single-step for now)
                double[][] window = featureEng.buildLstmWindow(List.of(features), 10);

                // Run predictions
                double[] lstmOut    = lstmModel.predict(window);
                double   anomScore  = anomalyModel.score(features);
                RouteClusteringModel.ClusterResult clusterResult =
                        clusterModel.predictWithDistance(features);

                double predictedDuration  = lstmOut[0];
                double delayProb          = lstmOut[1];
                double delayMinutesPred   = delayProb > 0.5 ? predictedDuration * 0.15 : 0.0;
                double routeScore         = features[FeatureEngineering.F_PATH_EFF] * 100.0;
                double fuelEffPred        = fm != null && fm.getFuelPerKm() != null
                                            ? fm.getFuelPerKm() : 3.0;
                double confidence         = computeConfidence(features, anomScore, clusterResult);

                Instant predictedArrival = fe.getActualDeparture() != null
                        ? fe.getActualDeparture().plusSeconds((long)(predictedDuration * 60))
                        : null;

                Prediction pred = Prediction.builder()
                        .enrichedFlight(fe)
                        .icao24(fe.getIcao24())
                        .callsign(fe.getCallsign())
                        .modelVersion(lstmModel.getModelVersion())
                        .predictedArrival(predictedArrival)
                        .predictedDurationMin(predictedDuration)
                        .delayProbability(delayProb)
                        .delayMinutesPred(delayMinutesPred)
                        .optimalRouteScore(routeScore)
                        .fuelEfficiencyPred(fuelEffPred)
                        .anomalyScore(anomScore)
                        .isAnomaly(anomalyModel.isAnomaly(features))
                        .clusterId(clusterResult.clusterId())
                        .confidenceScore(confidence)
                        .predictedAt(Instant.now())
                        .build();

                predictions.add(pred);

                // Collect training data
                if (fm != null && fm.getEstimatedDurationMin() != null) {
                    lstmWindows.add(window);
                    lstmTargets.add(new double[]{
                            fm.getEstimatedDurationMin(),
                            fm.getDelayMinutes() != null && fm.getDelayMinutes() > 15 ? 1.0 : 0.0
                    });
                }

            } catch (Exception e) {
                log.debug("[ML] Pipeline failed for {}: {}", fe.getIcao24(), e.getMessage());
            }
        }

        // Persist predictions in batch
        List<Prediction> saved = predictionRepo.saveAll(predictions);
        log.info("[ML] Saved {} predictions. Anomalies: {}",
                saved.size(), saved.stream().filter(Prediction::getIsAnomaly).count());

        // Trigger retraining if enough data
        maybeRetrain(allFeatures, lstmWindows, lstmTargets);

        return saved.size();
    }

    // ─────────────────────────────────────────────────────
    // Retraining Logic
    // ─────────────────────────────────────────────────────

    private void maybeRetrain(List<double[]> allFeatures,
                               List<double[][]> lstmWindows,
                               List<double[]> lstmTargets) {

        // K-Means: retrain when enough data
        if (allFeatures.size() >= MIN_CLUSTER_SAMPLES && !clusterModel.isTrained()) {
            log.info("[ML] Triggering K-Means training...");
            clusterModel.fit(allFeatures);
        }

        // Anomaly: retrain triggered internally when buffer fills
        anomalyModel.addSample(new double[FeatureEngineering.FEATURE_DIM]); // nudge buffer

        // LSTM: retrain with accumulated data
        if (lstmWindows.size() >= MIN_LSTM_SAMPLES) {
            log.info("[ML] Triggering LSTM retraining on {} samples...", lstmWindows.size());
            lstmModel.train(lstmWindows, lstmTargets);
        }
    }

    // ─────────────────────────────────────────────────────
    // Confidence Scoring
    // ─────────────────────────────────────────────────────

    private double computeConfidence(double[] features, double anomalyScore,
                                     RouteClusteringModel.ClusterResult cluster) {
        // Higher confidence when:
        //  - Low anomaly score (flight is "normal")
        //  - Flight is in a well-known cluster (close to centroid)
        //  - Data completeness is high (non-zero features)

        double anomalyConfidence = 1.0 - anomalyScore;
        double clusterConfidence = cluster.clusterId() >= 0
                ? Math.max(0, 1.0 - cluster.distanceToCentroid() / 5.0) : 0.5;

        long nonZeroFeatures = 0;
        for (double f : features) if (f != 0.0) nonZeroFeatures++;
        double completeness = (double) nonZeroFeatures / features.length;

        return (anomalyConfidence * 0.4 + clusterConfidence * 0.4 + completeness * 0.2);
    }

    // ─────────────────────────────────────────────────────
    // Helpers
    // ─────────────────────────────────────────────────────

    private FlightMetrics findMetrics(FlightEnriched fe) {
        try {
            List<FlightMetrics> list = metricsRepo.findAll(); // In prod: use enriched_id index
            return list.stream()
                    .filter(m -> fe.getId() != null && fe.getId().equals(
                            m.getEnrichedFlight() != null ? m.getEnrichedFlight().getId() : null))
                    .findFirst()
                    .orElse(null);
        } catch (Exception e) {
            return null;
        }
    }

    private Map<String, Double> loadRouteDelayMap() {
        try {
            List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT origin_airport, dest_airport, avg_delay_min
                FROM route_analytics
                WHERE avg_delay_min IS NOT NULL
                """);
            Map<String, Double> map = new HashMap<>();
            for (Map<String, Object> row : rows) {
                String key = row.get("origin_airport") + "-" + row.get("dest_airport");
                map.put(key, ((Number) row.get("avg_delay_min")).doubleValue());
            }
            return map;
        } catch (Exception e) {
            return Collections.emptyMap();
        }
    }

    // ─────────────────────────────────────────────────────
    // Getters for isTrained()
    // ─────────────────────────────────────────────────────

    public boolean isClusterModelTrained() { return clusterModel.isTrained(); }
    public boolean isLstmModelTrained()    { return lstmModel.isTrained(); }
    public String  getLstmModelVersion()   { return lstmModel.getModelVersion(); }
}
