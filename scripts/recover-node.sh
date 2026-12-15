#!/usr/bin/env bash
set -euo pipefail

# Procedimento de recuperação de nó após falha abrupta e reintegração ao quórum.
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"

echo "=== Recuperação do Nó EstoqueFácil ==="
bash "${SCRIPT_DIR}/stop-node.sh" || true
sleep 1
bash "${SCRIPT_DIR}/start-node.sh"

echo "Aguardando inicialização do backend e sincronização automática..."
for i in $(seq 1 20); do
  if curl -sf --max-time 2 "http://127.0.0.1:${PORT:-8080}/api/cluster/health" >/dev/null 2>&1; then
    echo "[OK] Nó recuperado e respondendo em /api/cluster/health."
    bash "${SCRIPT_DIR}/verify-sync.sh"
    exit 0
  fi
  sleep 2
done

echo "AVISO: Backend ainda iniciando; verifique logs/backend.log." >&2
exit 1
