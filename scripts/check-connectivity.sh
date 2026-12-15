#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
ENV_FILE="${ROOT_DIR}/.env.properties"

if [ ! -f "$ENV_FILE" ]; then
  echo "ERRO: ${ENV_FILE} não encontrado. Execute configure-node.sh primeiro." >&2
  exit 1
fi

set -a
# shellcheck disable=SC1090
source "$ENV_FILE"
set +a

echo "=== Teste de Conectividade do Cluster (${CLUSTER_NODE_NAME:-NODE}) ==="
TARGETS=("${CLUSTER_SELF_URL:-http://127.0.0.1:${PORT:-8080}}")
IFS=',' read -ra PEERS <<< "${CLUSTER_PEERS:-}"
for p in "${PEERS[@]}"; do
  p_trim=$(echo "$p" | xargs)
  [ -n "$p_trim" ] && TARGETS+=("$p_trim")
done

for url in "${TARGETS[@]}"; do
  START_MS=$(date +%s%3N 2>/dev/null || echo 0)
  HEALTH=$(curl -sS --max-time 2 "${url}/api/cluster/health" 2>&1 || true)
  END_MS=$(date +%s%3N 2>/dev/null || echo 0)
  LATENCY=$((END_MS - START_MS))

  if echo "$HEALTH" | grep -q '"dbHealthy":true'; then
    PING_CODE=$(curl -s -o /dev/null -w "%{http_code}" --max-time 2 -H "X-Cluster-Token: ${CLUSTER_SYNC_SECRET:-}" "${url}/internal/sync/ping" || echo "000")
    echo "[OK]   ${url} | Latência=${LATENCY}ms | TokenAuth HTTP=${PING_CODE}"
  else
    echo "[FALHA] ${url} | Resposta=${HEALTH}"
  fi
done
