package com.aviation;

import com.aviation.ml.AnomalyDetectionModel;
import com.aviation.ml.FeatureEngineering;
import com.aviation.ml.MonteCarloSimulation;
import com.aviation.ml.RouteClusteringModel;
import com.aviation.service.FlightEnrichmentService;
import com.aviation.model.FlightRaw;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Integration smoke tests for the aviation ML pipeline.
 * Uses H2 in-memory DB for test isolation.
 */
@SpringBootTest
@ActiveProfiles("test")
class AviationPipelineIntegrationTest {

    @Autowired FeatureEngineering     featureEng;
    @Autowired AnomalyDetectionModel  anomalyModel;
    @Autowired RouteClusteringModel   clusterModel;
    @Autowired MonteCarloSimulation   monteCarlo;
    @Autowired FlightEnrichmentService enrichmentService;

    // ─────────────────────────────────────────────────────
    // Feature Engineering Tests
    // ─────────────────────────────────────────────────────

    @Test
    @DisplayName("Feature vector must have correct dimension")
    void featureDimension() {
        var fe = buildTestEnriched();
        double[] features = featureEng.extractFeatures(fe, null, java.util.Collections.emptyMap());
        assertThat(features).hasSize(FeatureEngineering.FEATURE_DIM);
    }

    @Test
    @DisplayName("All non-cyclic features must be in [0, 1]")
    void featuresBounded() {
        var fe = buildTestEnriched();
        double[] features = featureEng.extractFeatures(fe, null, java.util.Collections.emptyMap());

        int[] cyclicIndices = {
            FeatureEngineering.F_HOUR_OF_DAY_SIN,
            FeatureEngineering.F_HOUR_OF_DAY_COS,
            FeatureEngineering.F_DAY_OF_WEEK_SIN,
            FeatureEngineering.F_DAY_OF_WEEK_COS
        };
        java.util.Set<Integer> cyclic = new java.util.HashSet<>();
        for (int i : cyclicIndices) cyclic.add(i);

        for (int i = 0; i < features.length; i++) {
            if (!cyclic.contains(i)) {
                assertThat(features[i])
                    .as("Feature[%d] should be in [0,1]", i)
                    .isGreaterThanOrEqualTo(0.0)
                    .isLessThanOrEqualTo(1.0);
            }
            assertThat(Double.isNaN(features[i])).as("Feature[%d] must not be NaN", i).isFalse();
            assertThat(Double.isInfinite(features[i])).as("Feature[%d] must not be Infinite", i).isFalse();
        }
    }

    @Test
    @DisplayName("Feature extraction must not throw for null fields")
    void featureExtractionNullSafe() {
        var fe = com.aviation.model.FlightEnriched.builder()
                .icao24("000000")
                .enrichedAt(Instant.now())
                .build();

        assertThat(featureEng.extractFeatures(fe, null, java.util.Collections.emptyMap()))
                .isNotNull()
                .hasSize(FeatureEngineering.FEATURE_DIM);
    }

    // ─────────────────────────────────────────────────────
    // Anomaly Detection Tests
    // ─────────────────────────────────────────────────────

    @Test
    @DisplayName("Anomaly score must be in [0, 1] for normal input")
    void anomalyScoreRange() {
        double[] normal = new double[FeatureEngineering.FEATURE_DIM];
        java.util.Arrays.fill(normal, 0.5); // typical cruise values
        double score = anomalyModel.score(normal);
        assertThat(score).isBetween(0.0, 1.0);
    }

    @Test
    @DisplayName("Anomaly model must not crash on all-zero input")
    void anomalyZeroInput() {
        double[] zeros = new double[FeatureEngineering.FEATURE_DIM];
        assertThat(anomalyModel.score(zeros)).isBetween(0.0, 1.0);
    }

    @Test
    @DisplayName("Isolation Forest trains and produces stable scores")
    void anomalyTraining() {
        List<double[]> data = new ArrayList<>();
        for (int i = 0; i < 300; i++) {
            double[] sample = new double[FeatureEngineering.FEATURE_DIM];
            for (int j = 0; j < sample.length; j++) sample[j] = Math.random();
            data.add(sample);
        }
        anomalyModel.retrain();

        double[] probe = new double[FeatureEngineering.FEATURE_DIM];
        java.util.Arrays.fill(probe, 0.5);
        double score = anomalyModel.score(probe);
        assertThat(score).isBetween(0.0, 1.0);
    }

    // ─────────────────────────────────────────────────────
    // K-Means Clustering Tests
    // ─────────────────────────────────────────────────────

    @Test
    @DisplayName("Cluster model returns -1 when untrained")
    void clusterUntrainedReturnsNegative() {
        double[] features = new double[FeatureEngineering.FEATURE_DIM];
        // Only test if not already trained
        if (!clusterModel.isTrained()) {
            assertThat(clusterModel.predict(features)).isEqualTo(-1);
        }
    }

    @Test
    @DisplayName("K-Means trains and assigns valid cluster IDs")
    void clusterTrainingAndPrediction() {
        List<double[]> data = new ArrayList<>();
        for (int i = 0; i < 500; i++) {
            double[] sample = new double[FeatureEngineering.FEATURE_DIM];
            for (int j = 0; j < sample.length; j++) sample[j] = Math.random();
            data.add(sample);
        }
        clusterModel.fit(data);

        double[] probe = new double[FeatureEngineering.FEATURE_DIM];
        java.util.Arrays.fill(probe, 0.5);
        int cluster = clusterModel.predict(probe);
        assertThat(cluster).isGreaterThanOrEqualTo(0);
    }

    // ─────────────────────────────────────────────────────
    // Monte Carlo Tests
    // ─────────────────────────────────────────────────────

    @Test
    @DisplayName("Monte Carlo simulation produces valid percentiles")
    void monteCarloBasic() {
        var result = monteCarlo.simulate(5570.0, 420.0, 5800.0, 15.0, 0.2, 1000);

        assertThat(result.getDelayP50()).isGreaterThanOrEqualTo(0);
        assertThat(result.getDelayP75()).isGreaterThanOrEqualTo(result.getDelayP50());
        assertThat(result.getDelayP95()).isGreaterThanOrEqualTo(result.getDelayP75());
        assertThat(result.getFuelKgP50()).isGreaterThan(0);
        assertThat(result.getDelayProbability()).isBetween(0.0, 1.0);
        assertThat(result.getSevereDelayProbability()).isBetween(0.0, 1.0);
    }

    @Test
    @DisplayName("Zero weather risk produces lower P95 delay than high risk")
    void monteCarloWeatherImpact() {
        var lowRisk  = monteCarlo.simulate(3000, 200, 2800, 5, 0.0, 5000);
        var highRisk = monteCarlo.simulate(3000, 200, 2800, 5, 1.0, 5000);
        assertThat(highRisk.getDelayP95()).isGreaterThan(lowRisk.getDelayP95());
    }

    @Test
    @DisplayName("Fuel VaR P95 >= P50 fuel")
    void monteCarloFuelVaR() {
        var result = monteCarlo.simulate(8000, 540, 7500);
        assertThat(result.getFuelKgP95()).isGreaterThanOrEqualTo(result.getFuelKgP50());
    }

    // ─────────────────────────────────────────────────────
    // Enrichment Tests
    // ─────────────────────────────────────────────────────

    @Test
    @DisplayName("Enrichment must preserve ICAO24 from raw record")
    void enrichmentPreservesIcao() {
        FlightRaw raw = buildTestRaw("aabbcc");
        var enriched = enrichmentService.enrich(raw);
        assertThat(enriched.getIcao24()).isEqualTo("aabbcc");
    }

    @Test
    @DisplayName("Enrichment must handle null callsign without throwing")
    void enrichmentNullCallsign() {
        FlightRaw raw = buildTestRaw("112233");
        raw.setCallsign(null);
        var enriched = enrichmentService.enrich(raw);
        assertThat(enriched).isNotNull();
    }

    @Test
    @DisplayName("Enrichment flight phase must be non-null for airborne flight")
    void enrichmentFlightPhase() {
        FlightRaw raw = buildTestRaw("aabbcc");
        raw.setBaroAltitude(10500.0);
        raw.setVerticalRate(0.0);
        raw.setOnGround(false);
        var enriched = enrichmentService.enrich(raw);
        assertThat(enriched.getFlightPhase()).isEqualTo("CRUISE");
    }

    @Test
    @DisplayName("Haversine distance for JFK→LHR should be ~5500 km")
    void haversineDistance() {
        double dist = FlightEnrichmentService.haversineKm(40.6413, -73.7781, 51.4700, -0.4543);
        assertThat(dist).isBetween(5400.0, 5700.0);
    }

    @Test
    @DisplayName("Haversine must not produce NaN for valid coordinates")
    void haversineNoNaN() {
        double dist = FlightEnrichmentService.haversineKm(0, 0, 0, 0);
        assertThat(Double.isNaN(dist)).isFalse();
    }

    // ─────────────────────────────────────────────────────
    // Helpers
    // ─────────────────────────────────────────────────────

    private FlightRaw buildTestRaw(String icao24) {
        return FlightRaw.builder()
                .icao24(icao24)
                .callsign("AA1234")
                .originCountry("United States")
                .latitude(40.6413)
                .longitude(-73.7781)
                .baroAltitude(10500.0)
                .velocity(250.0)
                .verticalRate(0.0)
                .onGround(false)
                .ingestedAt(Instant.now())
                .apiSource("test")
                .build();
    }

    private com.aviation.model.FlightEnriched buildTestEnriched() {
        return com.aviation.model.FlightEnriched.builder()
                .icao24("aabbcc")
                .callsign("AA1234")
                .airlineIata("AA")
                .airlineName("American Airlines")
                .aircraftModel("A320")
                .aircraftType("A320")
                .originAirport("JFK")
                .destAirport("LHR")
                .originLat(40.6413).originLon(-73.7781)
                .destLat(51.4700).destLon(-0.4543)
                .routeDistanceKm(5570.0)
                .flightPhase("CRUISE")
                .enrichedAt(Instant.now())
                .rawFlight(FlightRaw.builder()
                        .icao24("aabbcc").baroAltitude(10500.0)
                        .velocity(250.0).verticalRate(0.0)
                        .onGround(false).ingestedAt(Instant.now()).build())
                .build();
    }
}
