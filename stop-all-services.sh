#!/bin/bash

# Script per fermare tutti i microservizi Lab05

PROJECT_ROOT="/home/emmanuelmessina00/Scrivania/lab05-g09"
cd "$PROJECT_ROOT"

echo "========================================="
echo "   STOP MICROSERVIZI LAB05"
echo "========================================="
echo ""

RED='\033[0;31m'
GREEN='\033[0;32m'
NC='\033[0m'

stop_service() {
    local name=$1
    local pid_file="logs/$2.pid"
    
    if [ -f "$pid_file" ]; then
        local pid=$(cat "$pid_file")
        if ps -p $pid > /dev/null 2>&1; then
            echo "🛑 Stopping $name (PID $pid)..."
            kill $pid 2>/dev/null
            sleep 2
            if ps -p $pid > /dev/null 2>&1; then
                echo "   Force kill..."
                kill -9 $pid 2>/dev/null
            fi
            echo -e "${GREEN}✓${NC} $name stopped"
        else
            echo "⚠️  $name non in esecuzione"
        fi
        rm -f "$pid_file"
    else
        echo "⚠️  PID file non trovato per $name"
    fi
}

stop_service "UserDetailService" "userdetail"
stop_service "FileService" "fileservice"
stop_service "AIService" "aiservice"
stop_service "ApiGateway" "apigateway"

echo ""
echo "Pulizia processi gradle rimasti..."
pkill -f "gradle.*bootRun" 2>/dev/null || true

echo ""
echo -e "${GREEN}✓ Tutti i servizi sono stati fermati${NC}"
echo ""
