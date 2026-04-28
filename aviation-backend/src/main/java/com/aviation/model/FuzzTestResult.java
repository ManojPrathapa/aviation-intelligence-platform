package com.aviation.model;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.Instant;
import java.util.Map;

@Entity
@Table(name = "fuzz_test_results",
        indexes = {
            @Index(name = "idx_fuzz_suite",  columnList = "test_suite"),
            @Index(name = "idx_fuzz_result", columnList = "result"),
        })
@Data @NoArgsConstructor @AllArgsConstructor @Builder
public class FuzzTestResult {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name = "test_suite", nullable = false, length = 100) private String testSuite;
    @Column(name = "target_class", length = 200)    private String targetClass;
    @Column(name = "target_method", length = 200)   private String targetMethod;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "input_data", columnDefinition = "jsonb") private Map<String, Object> inputData;

    @Column(name = "result", nullable = false, length = 20) private String result;
    @Column(name = "exception_type", length = 200)  private String exceptionType;
    @Column(name = "exception_msg", columnDefinition = "text") private String exceptionMsg;
    @Column(name = "stack_trace", columnDefinition = "text")   private String stackTrace;
    @Column(name = "coverage_hits")                 private Integer coverageHits;
    @Column(name = "duration_ms")                   private Long durationMs;
    @Column(name = "iteration")                     private Integer iteration;
    @Column(name = "run_at", nullable = false)      private Instant runAt;

    @PrePersist void prePersist() { if (runAt == null) runAt = Instant.now(); }
}
