package com.aviation.controller;

import com.aviation.dto.Dto.ApiResponse;
import com.aviation.ml.MonteCarloSimulation;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * Monte Carlo simulation endpoints for route risk planning.
 */
@RestController
@RequestMapping("/api/v1/simulation")
@RequiredArgsConstructor
@Tag(name = "Simulation", description = "Monte Carlo flight outcome simulation")
public class MonteCarloController {

    private final MonteCarloSimulation monteCarlo;

    @GetMapping("/route")
    @Operation(summary = "Run Monte Carlo simulation for a route scenario")
    public ResponseEntity<ApiResponse<MonteCarloSimulation.SimulationResult>> simulateRoute(
            @RequestParam              double distanceKm,
            @RequestParam              double nominalDurationMin,
            @RequestParam(defaultValue = "2800") double fuelBurnKgph,
            @RequestParam(defaultValue = "0")    double historicalDelayMin,
            @RequestParam(defaultValue = "0")    double weatherRisk,
            @RequestParam(defaultValue = "10000") int   simulations) {

        MonteCarloSimulation.SimulationResult result = monteCarlo.simulate(
                distanceKm, nominalDurationMin, fuelBurnKgph,
                historicalDelayMin, weatherRisk, simulations);

        return ResponseEntity.ok(ApiResponse.ok(result));
    }

    @GetMapping("/fuel-var")
    @Operation(summary = "Compute fuel Value-at-Risk at a given confidence level")
    public ResponseEntity<ApiResponse<Map<String, Object>>> fuelVaR(
            @RequestParam              double distanceKm,
            @RequestParam              double nominalDurationMin,
            @RequestParam(defaultValue = "2800") double fuelBurnKgph,
            @RequestParam(defaultValue = "0.95") double confidence) {

        double var = monteCarlo.fuelVaR(distanceKm, nominalDurationMin, fuelBurnKgph, confidence);

        return ResponseEntity.ok(ApiResponse.ok(Map.of(
                "fuelVaR_kg",      var,
                "co2VaR_kg",       var * 3.16,
                "confidenceLevel", confidence,
                "distanceKm",      distanceKm
        )));
    }
}
