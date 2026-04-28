package com.aviation.model;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.Map;

/**
 * Raw flight state from OpenSky / ADS-B Exchange.
 * One record = one polling snapshot of an aircraft.
 */
@Entity
@Table(name = "flights_raw",
        indexes = {
            @Index(name = "idx_flights_raw_icao24",   columnList = "icao24"),
            @Index(name = "idx_flights_raw_ingested", columnList = "ingested_at"),
            @Index(name = "idx_flights_raw_callsign", columnList = "callsign")
        })
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class FlightRaw {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "icao24", nullable = false, length = 10)
    private String icao24;

    @Column(name = "callsign", length = 20)
    private String callsign;

    @Column(name = "origin_country", length = 100)
    private String originCountry;

    @Column(name = "longitude")
    private Double longitude;

    @Column(name = "latitude")
    private Double latitude;

    @Column(name = "baro_altitude")
    private Double baroAltitude;

    @Column(name = "geo_altitude")
    private Double geoAltitude;

    @Column(name = "velocity")
    private Double velocity;

    @Column(name = "true_track")
    private Double trueTrack;

    @Column(name = "vertical_rate")
    private Double verticalRate;

    @Column(name = "on_ground")
    private Boolean onGround;

    @Column(name = "squawk", length = 10)
    private String squawk;

    @Column(name = "position_source")
    private Integer positionSource;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "raw_json", columnDefinition = "jsonb")
    private Map<String, Object> rawJson;

    @Column(name = "ingested_at", nullable = false)
    private Instant ingestedAt;

    @Column(name = "api_source", length = 50)
    @Builder.Default
    private String apiSource = "opensky";

    @PrePersist
    void prePersist() {
        if (ingestedAt == null) ingestedAt = Instant.now();
        if (callsign != null) callsign = callsign.trim();
    }
}
