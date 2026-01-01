#!/bin/bash

# Script per avviare tutti i microservizi Lab05
# Ogni servizio verrà avviato in background

PROJECT_ROOT="/home/emmanuelmessina00/Scrivania/lab05-g09"
cd "$PROJECT_ROOT"

echo "========================================="
echo "   AVVIO MICROSERVIZI LAB05"
echo "========================================="
echo ""

# Colori
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
RED='\033[0;31m'
NC='\033[0m'

# Fix permessi gradlew
echo "🔧 Fix permessi gradlew..."
chmod +x UserDetailService/gradlew
chmod +x demo/gradlew
chmod +x AIService/gradlew
chmod +x ApiGateway/gradlew
chmod +x gradlew

echo ""
echo "🚀 Avvio servizi in background..."
echo ""

# Crea directory per logs
mkdir -p logs

# 1. UserDetailService
echo "▶️  Avvio UserDetailService (porta 8081)..."
cd "$PROJECT_ROOT/UserDetailService"
nohup ./gradlew bootRun > "$PROJECT_ROOT/logs/userdetail.log" 2>&1 &
UDS_PID=$!
echo "   PID: $UDS_PID"
echo "$UDS_PID" > "$PROJECT_ROOT/logs/userdetail.pid"

# Attesa breve
sleep 3

# 2. FileService
echo "▶️  Avvio FileService (porta 8082)..."
cd "$PROJECT_ROOT/demo"
nohup ./gradlew bootRun > "$PROJECT_ROOT/logs/fileservice.log" 2>&1 &
FS_PID=$!
echo "   PID: $FS_PID"
echo "$FS_PID" > "$PROJECT_ROOT/logs/fileservice.pid"

# Attesa breve
sleep 3

# 3. AIService
echo "▶️  Avvio AIService (porta 8083)..."
cd "$PROJECT_ROOT/AIService"
nohup ./gradlew bootRun > "$PROJECT_ROOT/logs/aiservice.log" 2>&1 &
AI_PID=$!
echo "   PID: $AI_PID"
echo "$AI_PID" > "$PROJECT_ROOT/logs/aiservice.pid"

# Attesa breve
sleep 3

# 4. ApiGateway
echo "▶️  Avvio ApiGateway (porta 8080)..."
cd "$PROJECT_ROOT/ApiGateway"
nohup ./gradlew bootRun > "$PROJECT_ROOT/logs/apigateway.log" 2>&1 &
GW_PID=$!
echo "   PID: $GW_PID"
echo "$GW_PID" > "$PROJECT_ROOT/logs/apigateway.pid"

cd "$PROJECT_ROOT"

echo ""
echo "========================================="
echo "   SERVIZI AVVIATI IN BACKGROUND"
echo "========================================="
echo ""
echo "PIDs salvati in logs/*.pid"
echo "Logs salvati in logs/*.log"
echo ""
echo "Processi attivi:"
echo "  - UserDetailService: PID $UDS_PID"
echo "  - FileService:       PID $FS_PID"
echo "  - AIService:         PID $AI_PID"
echo "  - ApiGateway:        PID $GW_PID"
echo ""
echo "⏱️  Attendi 60-90 secondi per l'avvio completo..."
echo ""
echo "📋 Comandi utili:"
echo "  - Monitora logs: tail -f logs/aiservice.log"
echo "  - Verifica stato: ./check-services.sh"
echo "  - Ferma servizi: ./stop-all-services.sh"
echo "  - Esegui test: ./test-ai-pipeline.sh"
echo ""
