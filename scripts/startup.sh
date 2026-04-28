#!/bin/bash
# ══════════════════════════════════════════════════════════
# Aviation Intelligence Platform – Startup Script
# ══════════════════════════════════════════════════════════
set -e

BOLD='\033[1m'
CYAN='\033[0;36m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
RED='\033[0;31m'
NC='\033[0m' # No Color

echo -e "${CYAN}"
echo "╔══════════════════════════════════════════════════════╗"
echo "║    ✈  Aviation Intelligence Platform v1.0  ✈         ║"
echo "║       Real-time flight analytics + ML + Fuzz         ║"
echo "╚══════════════════════════════════════════════════════╝"
echo -e "${NC}"

# ─── Check prerequisites ─────────────────────────────────
echo -e "${BOLD}[1/5] Checking prerequisites...${NC}"

check_cmd() {
    if ! command -v "$1" &> /dev/null; then
        echo -e "${RED}✗ $1 not found. Please install $1.${NC}"
        exit 1
    fi
    echo -e "${GREEN}✓ $1${NC}"
}

check_cmd docker
check_cmd docker-compose || check_cmd "docker compose"
check_cmd java
check_cmd mvn

# ─── Setup .env ──────────────────────────────────────────
echo -e "\n${BOLD}[2/5] Setting up environment...${NC}"
if [ ! -f .env ]; then
    cp .env.example .env
    echo -e "${YELLOW}⚠ Created .env from .env.example${NC}"
    echo -e "${YELLOW}  Edit .env to add your API keys before production use.${NC}"
else
    echo -e "${GREEN}✓ .env exists${NC}"
fi

# ─── Create directories ──────────────────────────────────
echo -e "\n${BOLD}[3/5] Creating runtime directories...${NC}"
mkdir -p scripts/sqlite models fuzz-results
echo -e "${GREEN}✓ Directories created${NC}"

# ─── Build Spring Boot backend ───────────────────────────
echo -e "\n${BOLD}[4/5] Building Spring Boot backend...${NC}"
cd aviation-backend
mvn package -DskipTests -q
echo -e "${GREEN}✓ Build complete${NC}"
cd ..

# ─── Start Docker services ───────────────────────────────
echo -e "\n${BOLD}[5/5] Starting Docker services...${NC}"

# Try docker compose v2 first, fall back to v1
if docker compose version &> /dev/null 2>&1; then
    COMPOSE_CMD="docker compose"
else
    COMPOSE_CMD="docker-compose"
fi

$COMPOSE_CMD up -d --build

echo -e "\n${GREEN}${BOLD}✈ All services starting up!${NC}"
echo ""
echo -e "  ${CYAN}Service URLs:${NC}"
echo -e "  Dashboard:   ${BOLD}open dashboard/index.html${NC} in browser"
echo -e "  API:         ${BOLD}http://localhost:8081${NC}"
echo -e "  Swagger UI:  ${BOLD}http://localhost:8081/swagger-ui.html${NC}"
echo -e "  NiFi:        ${BOLD}https://localhost:8443/nifi${NC}  (admin/adminadminadmin)"
echo -e "  pgAdmin:     ${BOLD}http://localhost:5051${NC}  (admin@aviation.dev / admin)"
echo -e "  Grafana:     ${BOLD}http://localhost:3001${NC}  (admin/admin)"
echo ""
echo -e "  ${YELLOW}Note: Spring Boot takes ~60s to start. NiFi takes ~90s.${NC}"
echo -e "  ${CYAN}Monitor logs:${NC} $COMPOSE_CMD logs -f aviation-backend"
echo ""
