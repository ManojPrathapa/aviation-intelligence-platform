#!/bin/bash
# ══════════════════════════════════════════════════════════
# Aviation Intelligence Platform – Local Dev Runner
# Runs Spring Boot directly (no Docker for backend)
# Requires: PostgreSQL running on localhost:5433
# ══════════════════════════════════════════════════════════

set -e
cd aviation-backend

echo "✈ Starting Aviation Backend in DEV mode..."
echo "  DB:  jdbc:postgresql://localhost:5433/aviation_db"
echo "  API: http://localhost:8081"
echo "  Swagger: http://localhost:8081/swagger-ui.html"
echo ""

mvn spring-boot:run \
  -Dspring-boot.run.profiles=default \
  -Dspring-boot.run.jvmArguments="-Xms256m -Xmx1g" \
  -Dspring-boot.run.arguments="
    --spring.datasource.url=jdbc:postgresql://localhost:5433/aviation_db
    --spring.datasource.username=aviation
    --spring.datasource.password=aviation_secret
    --aviation.fuzz.enabled=true
    --aviation.fuzz.iterations=100
    --logging.level.com.aviation=DEBUG
  "
