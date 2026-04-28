package com.aviation.repository;

import com.aviation.model.FlightEnriched;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public interface FlightEnrichedRepository extends JpaRepository<FlightEnriched, Long> {

    Optional<FlightEnriched> findTopByIcao24OrderByEnrichedAtDesc(String icao24);

    Page<FlightEnriched> findByAirlineIata(String airlineIata, Pageable pageable);

    Page<FlightEnriched> findByAircraftModel(String aircraftModel, Pageable pageable);

    @Query("""
        SELECT e FROM FlightEnriched e
        WHERE e.originAirport = :origin
        AND e.destAirport = :dest
        ORDER BY e.enrichedAt DESC
        """)
    List<FlightEnriched> findByRoute(@Param("origin") String origin,
                                     @Param("dest") String dest);

    @Query("""
        SELECT e.airlineIata, COUNT(e) as cnt
        FROM FlightEnriched e
        WHERE e.enrichedAt > :since
        GROUP BY e.airlineIata
        ORDER BY cnt DESC
        """)
    List<Object[]> airlineFlightCounts(@Param("since") Instant since);

    @Query("""
        SELECT DISTINCT e.aircraftModel
        FROM FlightEnriched e
        WHERE e.aircraftModel IS NOT NULL
        ORDER BY e.aircraftModel
        """)
    List<String> findDistinctAircraftModels();

    @Query(value = """
        SELECT origin_airport, dest_airport, COUNT(*) as freq
        FROM flights_enriched
        WHERE enriched_at > NOW() - INTERVAL '24 hours'
        GROUP BY origin_airport, dest_airport
        ORDER BY freq DESC
        LIMIT :limit
        """, nativeQuery = true)
    List<Object[]> topRoutesLast24h(@Param("limit") int limit);
}
