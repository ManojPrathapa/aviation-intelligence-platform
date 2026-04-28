package com.aviation.model;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "aircraft_types")
@Data @NoArgsConstructor @AllArgsConstructor @Builder
public class AircraftType {
    @Id @Column(name = "icao_type", length = 10)    private String icaoType;
    @Column(name = "manufacturer", length = 100)    private String manufacturer;
    @Column(name = "model", length = 100)           private String model;
    @Column(name = "engine_type", length = 50)      private String engineType;
    @Column(name = "engine_count")                  private Integer engineCount;
    @Column(name = "fuel_burn_kgph")                private Double fuelBurnKgph;
    @Column(name = "mtow_kg")                       private Double mtowKg;
    @Column(name = "range_km")                      private Double rangeKm;
    @Column(name = "cruise_speed_kmh")              private Double cruiseSpeedKmh;
}
