package com.aviation.repository;

import com.aviation.model.FlightRaw;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;

@Repository
public interface FlightRawRepository extends JpaRepository<FlightRaw, Long> {

    boolean existsByIcao24AndIngestedAtAfter(String icao24, Instant since);

    List<FlightRaw> findByIcao24OrderByIngestedAtDesc(String icao24);

    @Query("""
        SELECT f FROM FlightRaw f
        WHERE f.ingestedAt > :since
        AND f.onGround = false
        ORDER BY f.ingestedAt DESC
        """)
    List<FlightRaw> findActiveFlightsSince(@Param("since") Instant since);

    @Query("""
        SELECT COUNT(f) FROM FlightRaw f
        WHERE f.ingestedAt BETWEEN :start AND :end
        """)
    long countIngestedBetween(@Param("start") Instant start, @Param("end") Instant end);

    @Query(value = """
        SELECT origin_country, COUNT(*) as cnt
        FROM flights_raw
        WHERE ingested_at > NOW() - INTERVAL '1 hour'
        GROUP BY origin_country
        ORDER BY cnt DESC
        LIMIT 20
        """, nativeQuery = true)
    List<Object[]> topCountriesLastHour();

    @Modifying
    @Query("DELETE FROM FlightRaw f WHERE f.ingestedAt < :before")
    int deleteOlderThan(@Param("before") Instant before);
}
