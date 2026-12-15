#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
ENV_FILE="${ROOT_DIR}/.env.properties"

[ -f "$ENV_FILE" ] || { echo "ERRO: .env.properties ausente." >&2; exit 1; }
set -a
# shellcheck disable=SC1090
source "$ENV_FILE"
set +a

TARGETS=("${CLUSTER_SELF_URL:-http://127.0.0.1:${PORT:-8080}}")
IFS=',' read -ra PEERS <<< "${CLUSTER_PEERS:-}"
for p in "${PEERS[@]}"; do
  p_trim=$(echo "$p" | xargs)
  [ -n "$p_trim" ] && TARGETS+=("$p_trim")
done

echo "=== Verificação de Sincronização e Quórum ==="
for url in "${TARGETS[@]}"; do
  echo "--- $url ---"
  curl -sf --max-time 2 "${url}/api/cluster/health" || echo '{"status":"UNREACHABLE"}'
  echo ""
done
