package com.aviation.ml;

import com.aviation.model.FlightEnriched;
import com.aviation.model.FlightMetrics;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.math3.stat.descriptive.DescriptiveStatistics;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * Feature engineering for aviation ML models.
 *
 * Produces fixed-length feature vectors suitable for:
 *   - LSTM flight time prediction (time-series window)
 *   - Random Forest delay classification
 *   - K-Means route clustering
 *   - Isolation Forest anomaly detection
 *
 * All features are normalized to [0, 1] or z-score standardized.
 */
@Slf4j
@Component
public class FeatureEngineering {

    // Feature indices (document contract with ML models)
    public static final int F_SPEED_NORM         = 0;  // normalized speed
    public static final int F_ALTITUDE_NORM      = 1;  // normalized altitude
    public static final int F_DISTANCE_NORM      = 2;  // normalized route distance
    public static final int F_FUEL_BURN_NORM     = 3;  // normalized fuel burn rate
    public static final int F_VERTICAL_RATE_NORM = 4;  // normalized vertical rate
    public static final int F_PATH_EFF           = 5;  // path efficiency 0-1
    public static final int F_IS_WIDEBODY        = 6;  // binary: 1 if widebody aircraft
    public static final int F_HOUR_OF_DAY_SIN    = 7;  // cyclic hour encoding (sin)
    public static final int F_HOUR_OF_DAY_COS    = 8;  // cyclic hour encoding (cos)
    public static final int F_DAY_OF_WEEK_SIN    = 9;  // cyclic day encoding (sin)
    public static final int F_DAY_OF_WEEK_COS    = 10; // cyclic day encoding (cos)
    public static final int F_ON_GROUND          = 11; // binary: currently on ground
    public static final int F_DELAY_ROLLING_AVG  = 12; // rolling avg delay for this route
    public static final int F_FUEL_PER_KM        = 13; // fuel per km (efficiency signal)
    public static final int F_VERTICAL_EFF       = 14; // vertical efficiency 0-1

    public static final int FEATURE_DIM = 15;

    // Normalization constants (from domain knowledge)
    private static final double MAX_SPEED_KMH     = 1200.0;
    private static final double MAX_ALTITUDE_M    = 14000.0;
    private static final double MAX_DISTANCE_KM   = 18000.0;
    private static final double MAX_FUEL_KGPH     = 15000.0;
    private static final double MAX_VERTICAL_RATE = 30.0;
    private static final double MAX_FUEL_PER_KM   = 25.0;

    /**
     * Extract a feature vector from a matched enriched+metrics pair.
     * Returns double[FEATURE_DIM].
     */
    public double[] extractFeatures(FlightEnriched fe, FlightMetrics fm,
                                    Map<String, Double> routeDelayMap) {
        double[] f = new double[FEATURE_DIM];

        // Speed
        f[F_SPEED_NORM] = normalize(
                fm != null && fm.getAvgSpeedKmh() != null ? fm.getAvgSpeedKmh() : 850.0,
                0, MAX_SPEED_KMH);

        // Altitude
        f[F_ALTITUDE_NORM] = normalize(
                fm != null && fm.getAvgAltitudeM() != null ? fm.getAvgAltitudeM() : 10000.0,
                0, MAX_ALTITUDE_M);

        // Route distance
        f[F_DISTANCE_NORM] = normalize(
                fe.getRouteDistanceKm() != null ? fe.getRouteDistanceKm() : 0.0,
                0, MAX_DISTANCE_KM);

        // Fuel burn rate (look up from aircraft type)
        f[F_FUEL_BURN_NORM] = normalize(
                fm != null && fm.getEstimatedFuelKg() != null
                        && fm.getEstimatedDurationMin() != null
                        && fm.getEstimatedDurationMin() > 0
                        ? fm.getEstimatedFuelKg() / (fm.getEstimatedDurationMin() / 60.0)
                        : 2800.0,
                0, MAX_FUEL_KGPH);

        // Vertical rate (raw flight)
        double vertRate = 0.0;
        if (fe.getRawFlight() != null && fe.getRawFlight().getVerticalRate() != null) {
            vertRate = fe.getRawFlight().getVerticalRate();
        }
        f[F_VERTICAL_RATE_NORM] = normalize(vertRate + MAX_VERTICAL_RATE,
                0, 2 * MAX_VERTICAL_RATE);

        // Path efficiency
        f[F_PATH_EFF] = normalize(
                fm != null && fm.getPathEfficiencyScore() != null
                        ? fm.getPathEfficiencyScore() : 90.0,
                0, 100.0);

        // Widebody indicator
        f[F_IS_WIDEBODY] = isWidebody(fe.getAircraftType()) ? 1.0 : 0.0;

        // Temporal features (cyclic encoding)
        int hourOfDay = fe.getEnrichedAt() != null
                ? fe.getEnrichedAt().atZone(java.time.ZoneOffset.UTC).getHour() : 12;
        f[F_HOUR_OF_DAY_SIN] = Math.sin(2 * Math.PI * hourOfDay / 24.0);
        f[F_HOUR_OF_DAY_COS] = Math.cos(2 * Math.PI * hourOfDay / 24.0);

        int dayOfWeek = fe.getEnrichedAt() != null
                ? fe.getEnrichedAt().atZone(java.time.ZoneOffset.UTC).getDayOfWeek().getValue() : 1;
        f[F_DAY_OF_WEEK_SIN] = Math.sin(2 * Math.PI * dayOfWeek / 7.0);
        f[F_DAY_OF_WEEK_COS] = Math.cos(2 * Math.PI * dayOfWeek / 7.0);

        // On ground
        f[F_ON_GROUND] = fe.getRawFlight() != null
                && Boolean.TRUE.equals(fe.getRawFlight().getOnGround()) ? 1.0 : 0.0;

        // Route delay rolling average
        String routeKey = (fe.getOriginAirport() != null ? fe.getOriginAirport() : "??")
                + "-" + (fe.getDestAirport() != null ? fe.getDestAirport() : "??");
        double routeDelay = routeDelayMap.getOrDefault(routeKey, 0.0);
        f[F_DELAY_ROLLING_AVG] = normalize(routeDelay, 0, 180.0); // cap at 3h delay

        // Fuel per km
        f[F_FUEL_PER_KM] = normalize(
                fm != null && fm.getFuelPerKm() != null ? fm.getFuelPerKm() : 3.0,
                0, MAX_FUEL_PER_KM);

        // Vertical efficiency
        f[F_VERTICAL_EFF] = normalize(
                fm != null && fm.getVerticalEfficiency() != null
                        ? fm.getVerticalEfficiency() : 80.0,
                0, 100.0);

        return f;
    }

    /**
     * Build a time-series window of feature vectors for LSTM input.
     * Window shape: [timeSteps][features]
     */
    public double[][] buildLstmWindow(List<double[]> recentFeatures, int timeSteps) {
        double[][] window = new double[timeSteps][FEATURE_DIM];
        int start = Math.max(0, recentFeatures.size() - timeSteps);
        for (int t = 0; t < timeSteps; t++) {
            int srcIdx = start + t;
            if (srcIdx < recentFeatures.size()) {
                window[t] = recentFeatures.get(srcIdx);
            }
            // Pad with zeros if not enough history
        }
        return window;
    }

    /**
     * Z-score standardize a feature matrix in-place.
     */
    public double[][] zScoreNormalize(double[][] matrix) {
        if (matrix.length == 0) return matrix;
        int features = matrix[0].length;

        for (int j = 0; j < features; j++) {
            DescriptiveStatistics stats = new DescriptiveStatistics();
            for (double[] row : matrix) stats.addValue(row[j]);

            double mean = stats.getMean();
            double std  = stats.getStandardDeviation();
            if (std < 1e-9) std = 1.0;

            for (double[] row : matrix) {
                row[j] = (row[j] - mean) / std;
            }
        }
        return matrix;
    }

    /**
     * Compute rolling averages for a list of feature vectors (e.g., window=5).
     */
    public double[] rollingAverage(List<double[]> history, int window) {
        double[] avg = new double[FEATURE_DIM];
        int start = Math.max(0, history.size() - window);
        int count = history.size() - start;
        if (count == 0) return avg;

        for (int t = start; t < history.size(); t++) {
            for (int f = 0; f < FEATURE_DIM; f++) {
                avg[f] += history.get(t)[f];
            }
        }
        for (int f = 0; f < FEATURE_DIM; f++) avg[f] /= count;
        return avg;
    }

    // ─────────────────────────────────────────────────────
    // Utility
    // ─────────────────────────────────────────────────────

    private static double normalize(double val, double min, double max) {
        if (max <= min) return 0.0;
        return Math.max(0.0, Math.min(1.0, (val - min) / (max - min)));
    }

    private static boolean isWidebody(String aircraftType) {
        if (aircraftType == null) return false;
        return switch (aircraftType.toUpperCase()) {
            case "A330", "A340", "A350", "A380",
                 "B744", "B748", "B762", "B763", "B764",
                 "B772", "B773", "B77W", "B77X",
                 "B788", "B789", "B78X" -> true;
            default -> false;
        };
    }
}
