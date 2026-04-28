package com.aviation.repository;

import com.aviation.model.FlightMetrics;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;

@Repository
public interface FlightMetricsRepository extends JpaRepository<FlightMetrics, Long> {

    @Query("""
        SELECT AVG(m.estimatedFuelKg) FROM FlightMetrics m
        WHERE m.enrichedFlight.aircraftModel = :model
        AND m.computedAt > :since
        """)
    Double avgFuelByAircraftModel(@Param("model") String model, @Param("since") Instant since);

    @Query("""
        SELECT m FROM FlightMetrics m
        WHERE m.reroutingDetected = true
        ORDER BY m.computedAt DESC
        """)
    List<FlightMetrics> findReroutedFlights();

    @Query("""
        SELECT AVG(m.pathEfficiencyScore) FROM FlightMetrics m
        WHERE m.computedAt > :since
        """)
    Double avgPathEfficiencySince(@Param("since") Instant since);

    @Query("""
        SELECT m.enrichedFlight.airlineIata,
               AVG(m.fuelPerKm) as avgFuelPerKm,
               COUNT(m) as flightCount
        FROM FlightMetrics m
        WHERE m.computedAt > :since
        AND m.fuelPerKm IS NOT NULL
        GROUP BY m.enrichedFlight.airlineIata
        ORDER BY avgFuelPerKm ASC
        """)
    List<Object[]> airlineFuelEfficiencyRanking(@Param("since") Instant since);
}
