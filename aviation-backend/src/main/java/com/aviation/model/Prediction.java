package com.aviation.model;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

/**
 * ML model predictions for a given flight.
 */
@Entity
@Table(name = "predictions",
        indexes = {
            @Index(name = "idx_pred_icao24",  columnList = "icao24"),
            @Index(name = "idx_pred_date",    columnList = "predicted_at"),
            @Index(name = "idx_pred_anomaly", columnList = "is_anomaly")
        })
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Prediction {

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

    @Column(name = "model_version", nullable = false, length = 50)
    private String modelVersion;

    @Column(name = "predicted_arrival")
    private Instant predictedArrival;

    @Column(name = "predicted_duration_min")
    private Double predictedDurationMin;

    /** Probability 0–1 that this flight will be delayed */
    @Column(name = "delay_probability")
    private Double delayProbability;

    @Column(name = "delay_minutes_pred")
    private Double delayMinutesPred;

    /** 0–100 route optimality score */
    @Column(name = "optimal_route_score")
    private Double optimalRouteScore;

    /** Predicted kg fuel per km */
    @Column(name = "fuel_efficiency_pred")
    private Double fuelEfficiencyPred;

    /** Isolation Forest anomaly score */
    @Column(name = "anomaly_score")
    private Double anomalyScore;

    @Column(name = "is_anomaly")
    @Builder.Default
    private Boolean isAnomaly = false;

    /** K-Means cluster assignment */
    @Column(name = "cluster_id")
    private Integer clusterId;

    /** Model confidence 0–1 */
    @Column(name = "confidence_score")
    private Double confidenceScore;

    @Column(name = "predicted_at", nullable = false)
    private Instant predictedAt;

    @PrePersist
    void prePersist() {
        if (predictedAt == null) predictedAt = Instant.now();
    }
}
