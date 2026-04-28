package com.aviation.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.servers.Server;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

@Configuration
public class OpenApiConfig {

    @Value("${server.port:8081}")
    private String port;

    @Bean
    public OpenAPI aviationOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("Aviation Intelligence Platform API")
                        .description("""
                            Real-time aviation analytics platform with:
                            - Live flight ingestion from OpenSky Network & ADS-B Exchange
                            - ETL pipeline powered by Apache NiFi
                            - ML predictions: LSTM flight time, anomaly detection, K-Means clustering
                            - Monte Carlo simulation for delay and fuel risk
                            - Comprehensive fuzz testing of the ETL pipeline
                            """)
                        .version("1.0.0")
                        .contact(new Contact()
                                .name("Aviation Intelligence Platform")
                                .email("dev@aviation-platform.local"))
                        .license(new License()
                                .name("MIT")
                                .url("https://opensource.org/licenses/MIT")))
                .servers(List.of(
                        new Server().url("http://localhost:" + port).description("Local"),
                        new Server().url("http://aviation-backend:8081").description("Docker")
                ));
    }
}
