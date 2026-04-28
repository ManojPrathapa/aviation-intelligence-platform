package com.aviation.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import io.micrometer.core.aop.TimedAspect;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.CacheManager;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.codec.json.Jackson2JsonDecoder;
import org.springframework.http.codec.json.Jackson2JsonEncoder;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.web.reactive.function.client.ExchangeStrategies;
import org.springframework.web.reactive.function.client.WebClient;
import com.github.benmanes.caffeine.cache.Caffeine;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.Executor;

@Configuration
public class AppConfig {

    @Value("${aviation.api.opensky.url}")
    private String openSkyUrl;

    @Value("${aviation.api.aviationstack.url}")
    private String aviationStackUrl;

    @Value("${aviation.api.aviationstack.key}")
    private String aviationStackKey;

    // ─────────────────────────────────────────────────────
    // Jackson
    // ─────────────────────────────────────────────────────
    @Bean
    public ObjectMapper objectMapper() {
        ObjectMapper mapper = new ObjectMapper();
        mapper.registerModule(new JavaTimeModule());
        mapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        return mapper;
    }

    // ─────────────────────────────────────────────────────
    // WebClient – OpenSky Network
    // ─────────────────────────────────────────────────────
    @Bean("openSkyWebClient")
    public WebClient openSkyWebClient(ObjectMapper objectMapper) {
        ExchangeStrategies strategies = ExchangeStrategies.builder()
                .codecs(config -> {
                    config.defaultCodecs().jackson2JsonDecoder(
                            new Jackson2JsonDecoder(objectMapper, MediaType.APPLICATION_JSON));
                    config.defaultCodecs().jackson2JsonEncoder(
                            new Jackson2JsonEncoder(objectMapper, MediaType.APPLICATION_JSON));
                    config.defaultCodecs().maxInMemorySize(10 * 1024 * 1024); // 10MB
                })
                .build();

        return WebClient.builder()
                .baseUrl(openSkyUrl)
                .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                .exchangeStrategies(strategies)
                .build();
    }

    // ─────────────────────────────────────────────────────
    // WebClient – AviationStack
    // ─────────────────────────────────────────────────────
    @Bean("aviationStackWebClient")
    public WebClient aviationStackWebClient(ObjectMapper objectMapper) {
        return WebClient.builder()
                .baseUrl(aviationStackUrl)
                .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                .build();
    }

    // ─────────────────────────────────────────────────────
    // Cache Manager (Caffeine)
    // ─────────────────────────────────────────────────────
    @Bean
    public CacheManager cacheManager() {
        CaffeineCacheManager manager = new CaffeineCacheManager();
        manager.setCacheNames(List.of(
                "liveFlights",
                "routeAnalytics",
                "airlineEfficiency",
                "predictions",
                "dashboardSummary",
                "aircraftTypes"
        ));
        manager.setCaffeine(Caffeine.newBuilder()
                .expireAfterWrite(Duration.ofSeconds(30))
                .maximumSize(5000)
                .recordStats());
        return manager;
    }

    // ─────────────────────────────────────────────────────
    // Thread Pool for async ingestion tasks
    // ─────────────────────────────────────────────────────
    @Bean("aviationTaskExecutor")
    public Executor aviationTaskExecutor() {
        ThreadPoolTaskExecutor exec = new ThreadPoolTaskExecutor();
        exec.setCorePoolSize(4);
        exec.setMaxPoolSize(16);
        exec.setQueueCapacity(500);
        exec.setThreadNamePrefix("aviation-");
        exec.initialize();
        return exec;
    }

    // ─────────────────────────────────────────────────────
    // Micrometer Timed Aspect
    // ─────────────────────────────────────────────────────
    @Bean
    public TimedAspect timedAspect(MeterRegistry registry) {
        return new TimedAspect(registry);
    }
}
