package com.aviation.ml;

import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * K-Means clustering for route/flight pattern grouping.
 *
 * Cluster assignments help identify:
 *   - Short-haul domestic clusters
 *   - Long-haul international clusters
 *   - High-frequency hub routes
 *   - Anomalous / irregular routes
 *
 * Uses Lloyd's algorithm with k-means++ initialization.
 */
@Slf4j
@Component
public class RouteClusteringModel {

    @Value("${aviation.ml.cluster.k:8}")
    private int k;

    private double[][] centroids;
    private boolean trained = false;

    public boolean isTrained() { return trained; }

    @Getter
    private String[] clusterLabels;

    /**
     * Fit K-Means on a list of feature vectors.
     */
    public void fit(List<double[]> data) {
        if (data.size() < k) {
            log.warn("[Clustering] Not enough data ({}) for {} clusters", data.size(), k);
            return;
        }

        log.info("[Clustering] Fitting K-Means (k={}) on {} samples...", k, data.size());
        int dim = data.get(0).length;

        // k-means++ initialization
        centroids = initPlusPlus(data, k, dim);

        // Lloyd's algorithm
        int[] assignments = new int[data.size()];
        for (int iter = 0; iter < 200; iter++) {
            boolean changed = false;

            // Assignment step
            for (int i = 0; i < data.size(); i++) {
                int nearest = nearestCentroid(data.get(i));
                if (nearest != assignments[i]) {
                    assignments[i] = nearest;
                    changed = true;
                }
            }

            if (!changed) {
                log.info("[Clustering] Converged at iteration {}", iter);
                break;
            }

            // Update step
            double[][] sums   = new double[k][dim];
            int[]      counts = new int[k];
            for (int i = 0; i < data.size(); i++) {
                int c = assignments[i];
                counts[c]++;
                for (int j = 0; j < dim; j++) sums[c][j] += data.get(i)[j];
            }
            for (int c = 0; c < k; c++) {
                if (counts[c] > 0) {
                    for (int j = 0; j < dim; j++) centroids[c][j] = sums[c][j] / counts[c];
                }
            }
        }

        trained = true;
        clusterLabels = generateClusterLabels(data, assignments);
        log.info("[Clustering] K-Means complete. Labels: {}", Arrays.asList(clusterLabels));
    }

    /**
     * Assign a cluster id to a single feature vector.
     */
    public int predict(double[] features) {
        if (!trained) return -1;
        return nearestCentroid(features);
    }

    /**
     * Get cluster id and distance to centroid.
     */
    public ClusterResult predictWithDistance(double[] features) {
        int c = predict(features);
        if (c < 0) return new ClusterResult(-1, Double.MAX_VALUE, "Unknown");
        double dist = euclidean(features, centroids[c]);
        String label = (clusterLabels != null && c < clusterLabels.length) ? clusterLabels[c] : "C" + c;
        return new ClusterResult(c, dist, label);
    }

    // ─────────────────────────────────────────────────────
    // k-means++ initialization
    // ─────────────────────────────────────────────────────

    private double[][] initPlusPlus(List<double[]> data, int k, int dim) {
        Random rng = new Random(42);
        double[][] centers = new double[k][dim];

        // First center: random
        centers[0] = data.get(rng.nextInt(data.size())).clone();

        for (int c = 1; c < k; c++) {
            // Compute D² distribution
            double[] dists = new double[data.size()];
            double total = 0.0;
            for (int i = 0; i < data.size(); i++) {
                double minDist = Double.MAX_VALUE;
                for (int prev = 0; prev < c; prev++) {
                    minDist = Math.min(minDist, euclidean(data.get(i), centers[prev]));
                }
                dists[i] = minDist * minDist;
                total += dists[i];
            }

            // Sample proportional to D²
            double threshold = rng.nextDouble() * total;
            double cumsum = 0.0;
            for (int i = 0; i < data.size(); i++) {
                cumsum += dists[i];
                if (cumsum >= threshold) {
                    centers[c] = data.get(i).clone();
                    break;
                }
            }
        }
        return centers;
    }

    private int nearestCentroid(double[] x) {
        int best = 0;
        double bestDist = Double.MAX_VALUE;
        for (int c = 0; c < k; c++) {
            double d = euclidean(x, centroids[c]);
            if (d < bestDist) { bestDist = d; best = c; }
        }
        return best;
    }

    private static double euclidean(double[] a, double[] b) {
        double sum = 0.0;
        for (int i = 0; i < Math.min(a.length, b.length); i++) {
            double d = a[i] - b[i];
            sum += d * d;
        }
        return Math.sqrt(sum);
    }

    /**
     * Generate human-readable cluster labels based on centroid characteristics.
     */
    private String[] generateClusterLabels(List<double[]> data, int[] assignments) {
        String[] labels = new String[k];
        for (int c = 0; c < k; c++) {
            double distNorm  = centroids[c][FeatureEngineering.F_DISTANCE_NORM];
            double altNorm   = centroids[c][FeatureEngineering.F_ALTITUDE_NORM];
            double widebody  = centroids[c][FeatureEngineering.F_IS_WIDEBODY];
            double pathEff   = centroids[c][FeatureEngineering.F_PATH_EFF];
            double fuelEff   = centroids[c][FeatureEngineering.F_FUEL_PER_KM];

            // Distance interpretation
            String rangeLabel;
            if (distNorm < 0.15)      rangeLabel = "Ultra-Short";
            else if (distNorm < 0.30) rangeLabel = "Short-Haul";
            else if (distNorm < 0.55) rangeLabel = "Medium-Haul";
            else if (distNorm < 0.75) rangeLabel = "Long-Haul";
            else                      rangeLabel = "Ultra-Long-Haul";

            String bodyLabel = widebody > 0.5 ? "Widebody" : "Narrowbody";
            String effLabel  = pathEff > 0.85 ? "Efficient" : (pathEff < 0.65 ? "Deviated" : "Normal");

            labels[c] = String.format("C%d:%s-%s-%s", c, rangeLabel, bodyLabel, effLabel);
        }
        return labels;
    }

    public record ClusterResult(int clusterId, double distanceToCentroid, String label) {}
}
