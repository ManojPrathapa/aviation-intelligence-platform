package com.aviation.ml;

import lombok.extern.slf4j.Slf4j;
import org.apache.commons.math3.distribution.NormalDistribution;
import org.apache.commons.math3.stat.descriptive.DescriptiveStatistics;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * Monte Carlo simulation for aviation uncertainty quantification.
 *
 * Runs N simulations by sampling from probability distributions for:
 *   - Wind speed / direction uncertainty
 *   - Fuel burn variance (engine degradation, load factor)
 *   - ATC delay distributions (historical route delay stats)
 *   - Weather impact coefficient
 *
 * Outputs:
 *   - P50 / P75 / P95 delay predictions
 *   - Fuel burn confidence intervals
 *   - Route risk score distribution
 */
@Slf4j
@Component
public class MonteCarloSimulation {

    private static final int DEFAULT_SIMULATIONS = 10_000;
    private final Random rng = new Random(42);

    // ─────────────────────────────────────────────────────
    // Core Simulation
    // ─────────────────────────────────────────────────────

    /**
     * Simulate flight outcomes for a given route scenario.
     *
     * @param distanceKm          Great-circle distance
     * @param nominalDurationMin  Expected flight time (LSTM prediction)
     * @param fuelBurnKgph        Aircraft fuel burn rate
     * @param historicalDelayMin  Average historical delay for this route (0 if unknown)
     * @param weatherRisk         0=clear, 1=severe (passed from weather API)
     * @param simulations         Number of Monte Carlo draws
     * @return SimulationResult with percentile outcomes
     */
    public SimulationResult simulate(
            double distanceKm,
            double nominalDurationMin,
            double fuelBurnKgph,
            double historicalDelayMin,
            double weatherRisk,
            int simulations) {

        if (simulations <= 0) simulations = DEFAULT_SIMULATIONS;

        DescriptiveStatistics delayStats  = new DescriptiveStatistics();
        DescriptiveStatistics fuelStats   = new DescriptiveStatistics();
        DescriptiveStatistics durationStats = new DescriptiveStatistics();

        // Distributions (parameterised from domain knowledge)
        NormalDistribution windNoise     = new NormalDistribution(0,  20.0);   // ±20 km/h wind
        NormalDistribution fuelVariance  = new NormalDistribution(1.0, 0.05);  // ±5% fuel burn
        NormalDistribution atcDelay      = new NormalDistribution(
                historicalDelayMin, Math.max(5.0, historicalDelayMin * 0.3));   // ATC distribution
        NormalDistribution weatherFactor = new NormalDistribution(
                1.0 + weatherRisk * 0.15, weatherRisk * 0.08 + 0.02);          // 1.0–1.15x

        for (int i = 0; i < simulations; i++) {
            // 1. Wind effect on cruise speed (±20 km/h, translate to time)
            double windEffectMin = -(windNoise.sample() / 850.0) * nominalDurationMin;

            // 2. Fuel burn variance
            double fuelMultiplier = Math.max(0.8, fuelVariance.sample());

            // 3. ATC / ground delay
            double atcDelayMin = Math.max(0, atcDelay.sample());

            // 4. Weather delay multiplier
            double wxMult = Math.max(0.9, weatherFactor.sample());

            // Compute simulated duration
            double simDuration = (nominalDurationMin * wxMult) + windEffectMin + atcDelayMin;
            simDuration = Math.max(nominalDurationMin * 0.85, simDuration);

            // Compute simulated fuel (based on actual duration)
            double simFuel = (fuelBurnKgph * (simDuration / 60.0)) * fuelMultiplier * 1.15;

            // Delay = simulated - nominal
            double simDelay = simDuration - nominalDurationMin;

            delayStats.addValue(simDelay);
            fuelStats.addValue(simFuel);
            durationStats.addValue(simDuration);
        }

        return SimulationResult.builder()
                .simulations(simulations)
                .distanceKm(distanceKm)
                .nominalDurationMin(nominalDurationMin)
                // Duration percentiles
                .durationP50(durationStats.getPercentile(50))
                .durationP75(durationStats.getPercentile(75))
                .durationP95(durationStats.getPercentile(95))
                // Delay percentiles
                .delayP50(Math.max(0, delayStats.getPercentile(50)))
                .delayP75(Math.max(0, delayStats.getPercentile(75)))
                .delayP95(Math.max(0, delayStats.getPercentile(95)))
                // Fuel percentiles
                .fuelKgP50(fuelStats.getPercentile(50))
                .fuelKgP75(fuelStats.getPercentile(75))
                .fuelKgP95(fuelStats.getPercentile(95))
                // Stats
                .avgDelayMin(delayStats.getMean())
                .delayStdDev(delayStats.getStandardDeviation())
                .avgFuelKg(fuelStats.getMean())
                .fuelStdDev(fuelStats.getStandardDeviation())
                .delayProbability(computeDelayProb(delayStats, 15.0))
                .severeDelayProbability(computeDelayProb(delayStats, 60.0))
                .co2KgP50(fuelStats.getPercentile(50) * 3.16)
                .co2KgP95(fuelStats.getPercentile(95) * 3.16)
                .build();
    }

    /**
     * Quick simulation with defaults (10k iterations).
     */
    public SimulationResult simulate(double distanceKm, double nominalDurationMin,
                                     double fuelBurnKgph) {
        return simulate(distanceKm, nominalDurationMin, fuelBurnKgph, 0, 0, DEFAULT_SIMULATIONS);
    }

    /**
     * Batch simulate for a list of route scenarios.
     * Returns a risk-ranked list.
     */
    public List<RouteRisk> batchSimulate(List<RouteScenario> scenarios) {
        List<RouteRisk> results = new ArrayList<>();
        for (RouteScenario s : scenarios) {
            SimulationResult sim = simulate(
                    s.distanceKm, s.nominalDurationMin, s.fuelBurnKgph,
                    s.historicalDelayMin, s.weatherRisk, 5000);
            results.add(new RouteRisk(s.routeKey, sim.delayProbability,
                    sim.severeDelayProbability, sim.fuelKgP95, sim));
        }
        results.sort(Comparator.comparingDouble(RouteRisk::delayProb).reversed());
        return results;
    }

    // ─────────────────────────────────────────────────────
    // Value at Risk – Fuel Budget Planning
    // ─────────────────────────────────────────────────────

    /**
     * Compute fuel Value-at-Risk at given confidence level.
     * e.g., VaR95 = "95% of simulations consume less than X kg"
     */
    public double fuelVaR(double distanceKm, double nominalDurationMin,
                          double fuelBurnKgph, double confidenceLevel) {
        SimulationResult r = simulate(distanceKm, nominalDurationMin, fuelBurnKgph);
        if (confidenceLevel >= 0.99) return r.fuelKgP95 * 1.05;
        if (confidenceLevel >= 0.95) return r.fuelKgP95;
        if (confidenceLevel >= 0.75) return r.fuelKgP75;
        return r.fuelKgP50;
    }

    // ─────────────────────────────────────────────────────
    // Internal Helpers
    // ─────────────────────────────────────────────────────

    private double computeDelayProb(DescriptiveStatistics stats, double thresholdMin) {
        if (stats.getN() == 0) return 0.0;
        long count = 0;
        for (double v : stats.getValues()) {
            if (v > thresholdMin) count++;
        }
        return (double) count / stats.getN();
    }

    // ─────────────────────────────────────────────────────
    // Result / Input Types
    // ─────────────────────────────────────────────────────

    @lombok.Data @lombok.Builder
    public static class SimulationResult {
        private int    simulations;
        private double distanceKm;
        private double nominalDurationMin;
        // Duration
        private double durationP50, durationP75, durationP95;
        // Delay
        private double delayP50, delayP75, delayP95;
        private double avgDelayMin, delayStdDev;
        // Fuel
        private double fuelKgP50, fuelKgP75, fuelKgP95;
        private double avgFuelKg, fuelStdDev;
        // CO2
        private double co2KgP50, co2KgP95;
        // Risk
        private double delayProbability;       // P(delay > 15 min)
        private double severeDelayProbability; // P(delay > 60 min)
    }

    public record RouteScenario(
        String routeKey,
        double distanceKm,
        double nominalDurationMin,
        double fuelBurnKgph,
        double historicalDelayMin,
        double weatherRisk
    ) {}

    public record RouteRisk(
        String routeKey,
        double delayProb,
        double severeDelayProb,
        double fuelKgP95,
        SimulationResult simulation
    ) {}
}
