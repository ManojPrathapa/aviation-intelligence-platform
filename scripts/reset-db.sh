#!/bin/bash
# ══════════════════════════════════════════════════════════
# Aviation Intelligence Platform – DB Reset Script
# WARNING: Destroys all data!
# ══════════════════════════════════════════════════════════

echo "⚠  WARNING: This will DELETE ALL aviation data!"
read -p "Type 'yes' to confirm: " confirm

if [ "$confirm" != "yes" ]; then
    echo "Aborted."
    exit 1
fi

echo "Resetting database..."

if docker compose version &> /dev/null 2>&1; then
    COMPOSE_CMD="docker compose"
else
    COMPOSE_CMD="docker-compose"
fi

# Drop and recreate
$COMPOSE_CMD exec postgres psql -U aviation -d postgres -c "DROP DATABASE IF EXISTS aviation_db;"
$COMPOSE_CMD exec postgres psql -U aviation -d postgres -c "CREATE DATABASE aviation_db;"
$COMPOSE_CMD exec postgres psql -U aviation -d aviation_db -f /docker-entrypoint-initdb.d/01-init.sql
$COMPOSE_CMD exec postgres psql -U aviation -d aviation_db -f /docker-entrypoint-initdb.d/02-seed.sql

echo "✓ Database reset complete."
