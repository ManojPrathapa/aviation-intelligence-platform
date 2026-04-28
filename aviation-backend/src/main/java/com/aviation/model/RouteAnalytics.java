package com.aviation.model;

import jakarta.persistence.*;
import lombok.*;
import java.time.Instant;

@Entity
@Table(name = "route_analytics",
       uniqueConstraints = @UniqueConstraint(columnNames = {"origin_airport","dest_airport"}))
@Data @NoArgsConstructor @AllArgsConstructor @Builder
public class RouteAnalytics {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name = "origin_airport", length = 3)    private String originAirport;
    @Column(name = "dest_airport", length = 3)      private String destAirport;
    @Column(name = "flight_count")                  private Integer flightCount;
    @Column(name = "avg_duration_min")              private Double avgDurationMin;
    @Column(name = "avg_delay_min")                 private Double avgDelayMin;
    @Column(name = "avg_fuel_kg")                   private Double avgFuelKg;
    @Column(name = "avg_path_efficiency")           private Double avgPathEfficiency;
    @Column(name = "most_common_aircraft", length = 100) private String mostCommonAircraft;
    @Column(name = "most_common_airline", length = 150)  private String mostCommonAirline;
    @Column(name = "last_updated")                  private Instant lastUpdated;
}
