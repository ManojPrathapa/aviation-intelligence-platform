package com.aviation.model;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "airports")
@Data @NoArgsConstructor @AllArgsConstructor @Builder
public class Airport {
    @Id @Column(name = "iata_code", length = 3) private String iataCode;
    @Column(name = "icao_code", length = 4)     private String icaoCode;
    @Column(name = "name", length = 200)        private String name;
    @Column(name = "city", length = 100)        private String city;
    @Column(name = "country", length = 100)     private String country;
    @Column(name = "latitude")                  private Double latitude;
    @Column(name = "longitude")                 private Double longitude;
    @Column(name = "altitude_m")                private Double altitudeM;
    @Column(name = "timezone", length = 50)     private String timezone;
}
