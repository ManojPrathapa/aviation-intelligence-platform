package com.aviation.model;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

/**
 * Computed flight metrics – speed, altitude, fuel, efficiency scores.
 */
@Entity
@Table(name = "flight_metrics",
        indexes = {
            @Index(name = "idx_metrics_icao24", columnList = "icao24"),
            @Index(name = "idx_metrics_date",   columnList = "computed_at")
        })
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class FlightMetrics {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "enriched_id")
    private FlightEnriched enrichedFlight;

    @Column(name = "icao24", nullable = false, length = 10)
    private String icao24;

    @Column(name = "callsign", length = 20)
    private String callsign;

    @Column(name = "avg_speed_kmh")
    private Double avgSpeedKmh;

    @Column(name = "max_speed_kmh")
    private Double maxSpeedKmh;

    @Column(name = "avg_altitude_m")
    private Double avgAltitudeM;

    @Column(name = "max_altitude_m")
    private Double maxAltitudeM;

    /** Ratio of climb efficiency: (cruise_alt / max_possible_alt) * 100 */
    @Column(name = "vertical_efficiency")
    private Double verticalEfficiency;

    @Column(name = "estimated_duration_min")
    private Double estimatedDurationMin;

    @Column(name = "estimated_fuel_kg")
    private Double estimatedFuelKg;

    @Column(name = "fuel_per_km")
    private Double fuelPerKm;

    /** CO2 = fuel_kg * 3.16 (ICAO formula) */
    @Column(name = "co2_kg")
    private Double co2Kg;

    /** 0–100: how closely actual path matches great-circle route */
    @Column(name = "path_efficiency_score")
    private Double pathEfficiencyScore;

    @Column(name = "delay_minutes")
    private Double delayMinutes;

    @Column(name = "rerouting_detected")
    @Builder.Default
    private Boolean reroutingDetected = false;

    @Column(name = "rerouting_reason", length = 200)
    private String reroutingReason;

    @Column(name = "computed_at", nullable = false)
    private Instant computedAt;

    @PrePersist
    void prePersist() {
        if (computedAt == null) computedAt = Instant.now();
    }
}
