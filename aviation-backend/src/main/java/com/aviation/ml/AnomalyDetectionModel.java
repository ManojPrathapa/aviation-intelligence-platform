package com.aviation.ml;

import lombok.extern.slf4j.Slf4j;
import org.apache.commons.math3.stat.descriptive.DescriptiveStatistics;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Isolation Forest anomaly detector for flight data.
 *
 * Isolation Forest works by randomly partitioning feature space.
 * Anomalies are isolated in fewer steps → shorter average path length.
 * Score is normalized to [0, 1]; threshold ~0.6 for is_anomaly flag.
 *
 * Also provides z-score based statistical anomaly detection as fallback.
 */
@Slf4j
@Component
public class AnomalyDetectionModel {

    private static final int NUM_TREES    = 100;
    private static final int SAMPLE_SIZE  = 256;
    private static final double THRESHOLD = 0.60;  // anomaly if score > this

    private final List<IsolationTree> forest = new ArrayList<>();
    private boolean trained = false;

    // Rolling buffer of feature vectors for online training
    private final List<double[]> trainingBuffer = new CopyOnWriteArrayList<>();
    private static final int BUFFER_MAX = 5000;

    /**
     * Add a feature vector to the training buffer.
     * Triggers auto-retrain when buffer fills up.
     */
    public void addSample(double[] features) {
        trainingBuffer.add(features);
        if (trainingBuffer.size() >= BUFFER_MAX) {
            retrain();
        }
    }

    /**
     * Train the Isolation Forest on the current buffer.
     */
    public synchronized void retrain() {
        List<double[]> data = new ArrayList<>(trainingBuffer);
        if (data.size() < 50) {
            log.debug("[AnomalyDetection] Not enough data to train ({} samples)", data.size());
            return;
        }

        log.info("[AnomalyDetection] Training Isolation Forest on {} samples...", data.size());
        forest.clear();

        Random rng = new Random(42);
        for (int t = 0; t < NUM_TREES; t++) {
            // Random subsample
            List<double[]> sample = randomSample(data, SAMPLE_SIZE, rng);
            int maxDepth = (int) Math.ceil(Math.log(SAMPLE_SIZE) / Math.log(2));
            forest.add(new IsolationTree(sample, maxDepth, rng));
        }

        trained = true;
        trainingBuffer.clear();
        log.info("[AnomalyDetection] Isolation Forest trained ({} trees).", NUM_TREES);
    }

    /**
     * Compute anomaly score for a feature vector.
     * Returns value in [0, 1] – higher = more anomalous.
     */
    public double score(double[] features) {
        if (!trained || forest.isEmpty()) {
            return zScoreFallback(features);
        }

        double avgPathLength = 0.0;
        for (IsolationTree tree : forest) {
            avgPathLength += tree.pathLength(features, 0);
        }
        avgPathLength /= forest.size();

        // Normalize using expected path length for SAMPLE_SIZE
        double c = expectedPathLength(SAMPLE_SIZE);
        double anomalyScore = Math.pow(2.0, -avgPathLength / c);
        return Math.max(0.0, Math.min(1.0, anomalyScore));
    }

    public boolean isAnomaly(double[] features) {
        return score(features) > THRESHOLD;
    }

    // ─────────────────────────────────────────────────────
    // Z-score fallback (univariate, last 3 features)
    // ─────────────────────────────────────────────────────

    private final Map<Integer, DescriptiveStatistics> statsMap = new HashMap<>();

    private double zScoreFallback(double[] features) {
        double maxZ = 0.0;
        for (int i = 0; i < features.length; i++) {
            statsMap.computeIfAbsent(i, k -> new DescriptiveStatistics(500));
            DescriptiveStatistics s = statsMap.get(i);
            s.addValue(features[i]);
            if (s.getN() > 10) {
                double z = Math.abs((features[i] - s.getMean()) / (s.getStandardDeviation() + 1e-9));
                maxZ = Math.max(maxZ, z);
            }
        }
        // Map z-score to [0,1]: z=3 → score≈0.7, z=5 → score≈0.9
        return 1.0 - Math.exp(-maxZ / 4.0);
    }

    // ─────────────────────────────────────────────────────
    // Isolation Tree Implementation
    // ─────────────────────────────────────────────────────

    private static class IsolationTree {
        private final Node root;

        IsolationTree(List<double[]> data, int maxDepth, Random rng) {
            root = buildTree(data, 0, maxDepth, rng);
        }

        double pathLength(double[] x, int depth) {
            return pathLength(root, x, depth);
        }

        private double pathLength(Node node, double[] x, int depth) {
            if (node.isLeaf) {
                return depth + expectedPathLength(node.size);
            }
            if (x[node.splitFeature] < node.splitValue) {
                return pathLength(node.left, x, depth + 1);
            } else {
                return pathLength(node.right, x, depth + 1);
            }
        }

        private Node buildTree(List<double[]> data, int depth, int maxDepth, Random rng) {
            Node node = new Node();
            if (depth >= maxDepth || data.size() <= 1) {
                node.isLeaf = true;
                node.size   = data.size();
                return node;
            }

            int nFeatures = data.get(0).length;
            node.splitFeature = rng.nextInt(nFeatures);

            double minVal = Double.MAX_VALUE, maxVal = -Double.MAX_VALUE;
            for (double[] d : data) {
                minVal = Math.min(minVal, d[node.splitFeature]);
                maxVal = Math.max(maxVal, d[node.splitFeature]);
            }

            if (minVal >= maxVal) {
                node.isLeaf = true;
                node.size   = data.size();
                return node;
            }

            node.splitValue = minVal + rng.nextDouble() * (maxVal - minVal);

            List<double[]> left  = new ArrayList<>();
            List<double[]> right = new ArrayList<>();
            for (double[] d : data) {
                if (d[node.splitFeature] < node.splitValue) left.add(d);
                else right.add(d);
            }

            if (left.isEmpty() || right.isEmpty()) {
                node.isLeaf = true;
                node.size   = data.size();
                return node;
            }

            node.left  = buildTree(left,  depth + 1, maxDepth, rng);
            node.right = buildTree(right, depth + 1, maxDepth, rng);
            return node;
        }

        private static class Node {
            boolean isLeaf = false;
            int splitFeature, size;
            double splitValue;
            Node left, right;
        }
    }

    /**
     * Expected path length for a BST with n nodes (Isolation Forest paper formula).
     * c(n) = 2 * H(n-1) - (2*(n-1)/n) where H(i) = harmonic number
     */
    private static double expectedPathLength(int n) {
        if (n <= 1) return 0.0;
        if (n == 2) return 1.0;
        double h = Math.log(n - 1) + 0.5772156649; // Euler–Mascheroni constant
        return 2.0 * h - (2.0 * (n - 1) / n);
    }

    private static List<double[]> randomSample(List<double[]> data, int size, Random rng) {
        List<double[]> copy = new ArrayList<>(data);
        Collections.shuffle(copy, rng);
        return copy.subList(0, Math.min(size, copy.size()));
    }
}
