package com.aviation.model;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "airlines")
@Data @NoArgsConstructor @AllArgsConstructor @Builder
public class Airline {
    @Id @Column(name = "iata_code", length = 2) private String iataCode;
    @Column(name = "icao_code", length = 3)     private String icaoCode;
    @Column(name = "name", length = 200)        private String name;
    @Column(name = "country", length = 100)     private String country;
    @Column(name = "active")                    private Boolean active;
}
