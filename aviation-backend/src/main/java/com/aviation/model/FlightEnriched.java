package com.aviation.model;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

/**
 * Enriched flight record after NiFi ETL + AviationStack API join.
 * Contains airline, aircraft, route, and airport metadata.
 */
@Entity
@Table(name = "flights_enriched",
        indexes = {
            @Index(name = "idx_enriched_icao24",   columnList = "icao24"),
            @Index(name = "idx_enriched_airline",  columnList = "airline_iata"),
            @Index(name = "idx_enriched_aircraft", columnList = "aircraft_model"),
            @Index(name = "idx_enriched_route",    columnList = "origin_airport,dest_airport")
        })
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class FlightEnriched {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "raw_id")
    private FlightRaw rawFlight;

    @Column(name = "icao24", nullable = false, length = 10)
    private String icao24;

    @Column(name = "callsign", length = 20)
    private String callsign;

    @Column(name = "airline_name", length = 150)
    private String airlineName;

    @Column(name = "airline_iata", length = 5)
    private String airlineIata;

    @Column(name = "aircraft_model", length = 100)
    private String aircraftModel;

    @Column(name = "aircraft_type", length = 50)
    private String aircraftType;

    @Column(name = "registration", length = 20)
    private String registration;

    @Column(name = "origin_airport", length = 10)
    private String originAirport;

    @Column(name = "origin_airport_name", length = 200)
    private String originAirportName;

    @Column(name = "origin_lat")
    private Double originLat;

    @Column(name = "origin_lon")
    private Double originLon;

    @Column(name = "dest_airport", length = 10)
    private String destAirport;

    @Column(name = "dest_airport_name", length = 200)
    private String destAirportName;

    @Column(name = "dest_lat")
    private Double destLat;

    @Column(name = "dest_lon")
    private Double destLon;

    @Column(name = "route_distance_km")
    private Double routeDistanceKm;

    @Column(name = "scheduled_departure")
    private Instant scheduledDeparture;

    @Column(name = "scheduled_arrival")
    private Instant scheduledArrival;

    @Column(name = "actual_departure")
    private Instant actualDeparture;

    @Column(name = "flight_phase", length = 30)
    private String flightPhase;  // CLIMB, CRUISE, DESCENT, GROUND

    @Column(name = "enriched_at", nullable = false)
    private Instant enrichedAt;

    @PrePersist
    void prePersist() {
        if (enrichedAt == null) enrichedAt = Instant.now();
    }
}
