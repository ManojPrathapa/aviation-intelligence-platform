package com.aviation.ml;

import lombok.extern.slf4j.Slf4j;
import org.deeplearning4j.nn.conf.MultiLayerConfiguration;
import org.deeplearning4j.nn.conf.NeuralNetConfiguration;
import org.deeplearning4j.nn.conf.layers.LSTM;
import org.deeplearning4j.nn.conf.layers.RnnOutputLayer;
import org.deeplearning4j.nn.multilayer.MultiLayerNetwork;
import org.deeplearning4j.nn.weights.WeightInit;
import org.deeplearning4j.optimize.listeners.ScoreIterationListener;
import org.nd4j.linalg.activations.Activation;
import org.nd4j.linalg.api.ndarray.INDArray;
import org.nd4j.linalg.dataset.DataSet;
import org.nd4j.linalg.factory.Nd4j;
import org.nd4j.linalg.learning.config.Adam;
import org.nd4j.linalg.lossfunctions.LossFunctions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;
import java.io.File;
import java.util.*;

/**
 * LSTM-based flight time prediction model.
 *
 * Architecture:
 *   Input  → LSTM(128) → LSTM(64) → RNN Output (regression)
 *
 * Input shape:  [batch, features=15, timeSteps=10]
 * Output shape: [batch, 1, timeSteps] → we use the LAST step's output
 *
 * Predicts:
 *   - Remaining flight duration (minutes)
 *   - Delay probability (0–1)
 */
@Slf4j
@Component
public class FlightTimePredictionModel {

    private static final int TIME_STEPS   = 10;
    private static final int HIDDEN_SIZE1 = 128;
    private static final int HIDDEN_SIZE2 = 64;
    private static final int OUTPUT_SIZE  = 2; // [duration_min, delay_prob]

    private MultiLayerNetwork model;
    private boolean trained = false;
    private String modelVersion = "v0.0-untrained";

    @Value("${aviation.ml.model-path:./models}")
    private String modelPath;

    @Value("${aviation.ml.lstm.learning-rate:0.001}")
    private double learningRate;

    @Value("${aviation.ml.lstm.epochs:50}")
    private int epochs;

    @PostConstruct
    public void init() {
        File savedModel = new File(modelPath + "/lstm_flight_pred.zip");
        if (savedModel.exists()) {
            try {
                model = MultiLayerNetwork.load(savedModel, true);
                trained = true;
                modelVersion = "v1.0-loaded";
                log.info("[LSTM] Loaded saved model from {}", savedModel.getAbsolutePath());
                return;
            } catch (Exception e) {
                log.warn("[LSTM] Failed to load saved model, will build fresh: {}", e.getMessage());
            }
        }
        buildModel();
    }

    private void buildModel() {
        log.info("[LSTM] Building LSTM model (features={}, timeSteps={})...",
                FeatureEngineering.FEATURE_DIM, TIME_STEPS);

        MultiLayerConfiguration conf = new NeuralNetConfiguration.Builder()
                .seed(42)
                .weightInit(WeightInit.XAVIER)
                .updater(new Adam(learningRate))
                .l2(1e-4)
                .list()
                .layer(new LSTM.Builder()
                        .nIn(FeatureEngineering.FEATURE_DIM)
                        .nOut(HIDDEN_SIZE1)
                        .activation(Activation.TANH)
                        .build())
                .layer(new LSTM.Builder()
                        .nIn(HIDDEN_SIZE1)
                        .nOut(HIDDEN_SIZE2)
                        .activation(Activation.TANH)
                        .build())
                .layer(new RnnOutputLayer.Builder(LossFunctions.LossFunction.MSE)
                        .activation(Activation.IDENTITY)
                        .nIn(HIDDEN_SIZE2)
                        .nOut(OUTPUT_SIZE)
                        .build())
                .build();

        model = new MultiLayerNetwork(conf);
        model.init();
        model.setListeners(new ScoreIterationListener(100));
        modelVersion = "v1.0-untrained";
        log.info("[LSTM] Model initialized with {} parameters", model.numParams());
    }

    /**
     * Train the model on a batch of feature windows and targets.
     *
     * @param featureWindows  list of [TIME_STEPS × FEATURE_DIM] arrays
     * @param targets         list of [duration_min, delay_prob] pairs
     */
    public void train(List<double[][]> featureWindows, List<double[]> targets) {
        if (featureWindows.isEmpty()) {
            log.warn("[LSTM] No training data, skipping.");
            return;
        }

        int n = featureWindows.size();
        log.info("[LSTM] Training on {} samples for {} epochs...", n, epochs);

        // Build ND4J tensors  [batch, features, timeSteps]
        INDArray X = Nd4j.zeros(n, FeatureEngineering.FEATURE_DIM, TIME_STEPS);
        INDArray Y = Nd4j.zeros(n, OUTPUT_SIZE, TIME_STEPS);

        for (int i = 0; i < n; i++) {
            double[][] window = featureWindows.get(i);
            double[] target   = targets.get(i);

            for (int t = 0; t < Math.min(window.length, TIME_STEPS); t++) {
                for (int f = 0; f < FeatureEngineering.FEATURE_DIM; f++) {
                    X.putScalar(new int[]{i, f, t}, window[t][f]);
                }
            }
            // Labels only at last time step
            Y.putScalar(new int[]{i, 0, TIME_STEPS - 1},
                    Math.max(0, target[0]) / 1200.0); // normalize duration to [0,1]
            Y.putScalar(new int[]{i, 1, TIME_STEPS - 1},
                    Math.max(0, Math.min(1, target[1]))); // delay prob already 0-1
        }

        DataSet ds = new DataSet(X, Y);
        for (int e = 0; e < epochs; e++) {
            model.fit(ds);
            if ((e + 1) % 10 == 0) {
                log.info("[LSTM] Epoch {}/{} score: {}", e + 1, epochs, model.score());
            }
        }

        trained = true;
        modelVersion = "v1." + System.currentTimeMillis() / 1000;
        saveModel();
        log.info("[LSTM] Training complete. Model version: {}", modelVersion);
    }

    /**
     * Predict flight duration and delay probability from a feature window.
     *
     * @param featureWindow double[TIME_STEPS][FEATURE_DIM]
     * @return double[2]: [predicted_duration_min, delay_probability]
     */
    public double[] predict(double[][] featureWindow) {
        if (!trained || model == null) {
            // Return heuristic estimate when model not trained
            return new double[]{estimateHeuristicDuration(featureWindow), 0.15};
        }

        INDArray input = Nd4j.zeros(1, FeatureEngineering.FEATURE_DIM, TIME_STEPS);
        for (int t = 0; t < Math.min(featureWindow.length, TIME_STEPS); t++) {
            for (int f = 0; f < FeatureEngineering.FEATURE_DIM; f++) {
                input.putScalar(new int[]{0, f, t}, featureWindow[t][f]);
            }
        }

        model.rnnClearPreviousState();
        INDArray output = model.output(input, false);

        // Extract last time step predictions
        double durationNorm = output.getDouble(0, 0, TIME_STEPS - 1);
        double delayProb    = output.getDouble(0, 1, TIME_STEPS - 1);

        double durationMin = Math.max(0, durationNorm * 1200.0); // denormalize
        double clampedProb = Math.max(0.0, Math.min(1.0, delayProb));

        return new double[]{durationMin, clampedProb};
    }

    public String getModelVersion() { return modelVersion; }
    public boolean isTrained()      { return trained; }

    private double estimateHeuristicDuration(double[][] window) {
        // Use distance feature from last step if available
        if (window == null || window.length == 0) return 120.0;
        double distNorm = window[window.length - 1][FeatureEngineering.F_DISTANCE_NORM];
        // distance in km ~ distNorm * 18000, duration at 850 km/h
        return (distNorm * 18000.0 / 850.0) * 60.0;
    }

    private void saveModel() {
        try {
            File dir = new File(modelPath);
            dir.mkdirs();
            File out = new File(dir, "lstm_flight_pred.zip");
            model.save(out, true);
            log.info("[LSTM] Model saved to {}", out.getAbsolutePath());
        } catch (Exception e) {
            log.warn("[LSTM] Failed to save model: {}", e.getMessage());
        }
    }
}
