package com.aviation;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Aviation Intelligence Platform – Main Application
 *
 * Real-time flight data ingestion, ETL via Apache NiFi,
 * domain-aware ML predictions, and fuzz testing pipeline.
 */
@SpringBootApplication
@EnableScheduling
@EnableCaching
public class AviationApplication {

    public static void main(String[] args) {
        SpringApplication.run(AviationApplication.class, args);
        System.out.println("""
            ╔══════════════════════════════════════════════════════╗
            ║    ✈  Aviation Intelligence Platform  ✈              ║
            ║    Version 1.0.0  |  http://localhost:8081           ║
            ║    Swagger UI:    http://localhost:8081/swagger-ui    ║
            ╚══════════════════════════════════════════════════════╝
            """);
    }
}
