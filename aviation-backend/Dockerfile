# ══════════════════════════════════════════════════════════
# Aviation Intelligence Platform – Dockerfile
# Multi-stage build: Maven build → slim JRE runtime
# ══════════════════════════════════════════════════════════

# ─── Stage 1: Build ────────────────────────────────────────
FROM maven:3.9.6-eclipse-temurin-21 AS builder

WORKDIR /build

# Cache dependencies first
COPY pom.xml .
RUN mvn dependency:go-offline -B

# Build app
COPY src ./src
RUN mvn package -DskipTests -B

# ─── Stage 2: Runtime ──────────────────────────────────────
FROM eclipse-temurin:21-jre-alpine

LABEL maintainer="aviation-platform"
LABEL version="1.0.0"

WORKDIR /app

# Non-root user
RUN addgroup -S aviation && adduser -S aviation -G aviation

# Copy jar
COPY --from=builder /build/target/aviation-intelligence-platform-*.jar app.jar

# Model and fuzz output dirs
RUN mkdir -p /app/models /app/fuzz-results && \
    chown -R aviation:aviation /app

USER aviation

# JVM tuning for containers
ENV JAVA_OPTS="-Xms512m -Xmx2g \
    -XX:+UseG1GC \
    -XX:MaxGCPauseMillis=200 \
    -XX:+HeapDumpOnOutOfMemoryError \
    -XX:HeapDumpPath=/app/heapdump.hprof \
    -Djava.security.egd=file:/dev/./urandom"

EXPOSE 8081

HEALTHCHECK --interval=30s --timeout=10s --start-period=60s --retries=3 \
    CMD wget -q --spider http://localhost:8081/actuator/health || exit 1

ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar /app/app.jar"]
