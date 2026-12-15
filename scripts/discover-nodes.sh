#!/usr/bin/env bash
set -euo pipefail

# Descobre nós EstoqueFácil na LAN via TCP unicast (não depende de multicast/broadcast).
# Uso: ./scripts/discover-nodes.sh [subrede_base_ex_192.168.0] [porta]

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
ENV_FILE="${ROOT_DIR}/.env.properties"

PORT="${2:-8080}"
SUBNET_BASE="${1:-}"

if [ -f "$ENV_FILE" ]; then
  PEERS_LINE=$(grep -E '^CLUSTER_PEERS=' "$ENV_FILE" | cut -d= -f2- || true)
  if [ -n "$PEERS_LINE" ]; then
    echo "=== Verificando peers configurados manualmente em .env.properties ==="
    IFS=',' read -ra PEERS <<< "$PEERS_LINE"
    for p in "${PEERS[@]}"; do
      p_trimmed=$(echo "$p" | xargs)
      [ -z "$p_trimmed" ] && continue
      if curl -sf --max-time 2 "${p_trimmed}/api/cluster/health" >/dev/null 2>&1; then
        echo "[ONLINE]  $p_trimmed"
      else
        echo "[OFFLINE] $p_trimmed"
      fi
    done
  fi
fi

if [ -n "$SUBNET_BASE" ]; then
  echo "=== Varrendo sub-rede ${SUBNET_BASE}.1..254 na porta ${PORT} ==="
  for host in $(seq 1 254); do
    ip="${SUBNET_BASE}.${host}"
    (
      if timeout 0.35 bash -c "exec 3<>/dev/tcp/${ip}/${PORT}" 2>/dev/null; then
        if curl -sf --max-time 1 "http://${ip}:${PORT}/api/cluster/health" >/dev/null 2>&1; then
          echo "[DESCOBERTO] http://${ip}:${PORT}"
        fi
      fi
    ) &
    if [ $((host % 32)) -eq 0 ]; then wait; fi
  done
  wait
fi
