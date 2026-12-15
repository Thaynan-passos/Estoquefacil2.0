#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
INTERVAL="${1:-3}"

while true; do
  clear 2>/dev/null || true
  echo "=== Monitor do Cluster EstoqueFácil ($(date '+%Y-%m-%d %H:%M:%S')) ==="
  bash "${SCRIPT_DIR}/verify-sync.sh"
  echo ""
  echo "Pressione Ctrl+C para sair. Atualizando em ${INTERVAL}s..."
  sleep "$INTERVAL"
done
