package com.aviation.repository;

import com.aviation.model.Prediction;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public interface PredictionRepository extends JpaRepository<Prediction, Long> {

    Optional<Prediction> findTopByIcao24OrderByPredictedAtDesc(String icao24);

    List<Prediction> findByIsAnomalyTrueOrderByPredictedAtDesc();

    @Query("""
        SELECT p FROM Prediction p
        WHERE p.delayProbability > :threshold
        AND p.predictedAt > :since
        ORDER BY p.delayProbability DESC
        """)
    List<Prediction> findHighDelayRisk(@Param("threshold") Double threshold,
                                       @Param("since") Instant since);

    @Query("""
        SELECT p.clusterId, COUNT(p)
        FROM Prediction p
        WHERE p.predictedAt > :since
        AND p.clusterId IS NOT NULL
        GROUP BY p.clusterId
        ORDER BY p.clusterId
        """)
    List<Object[]> clusterDistribution(@Param("since") Instant since);

    @Query("""
        SELECT AVG(p.anomalyScore) FROM Prediction p
        WHERE p.predictedAt > :since
        """)
    Double avgAnomalyScore(@Param("since") Instant since);
}
