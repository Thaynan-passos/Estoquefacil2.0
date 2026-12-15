#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PORT="${FRONTEND_PORT:-3000}"
BIND="${FRONTEND_BIND:-0.0.0.0}"

cd "$SCRIPT_DIR"

if command -v python3 >/dev/null 2>&1; then
  echo "[EstoqueFacil Frontend] Servindo em http://${BIND}:${PORT} via python3..."
  exec python3 -m http.server "$PORT" --bind "$BIND"
elif command -v busybox >/dev/null 2>&1; then
  echo "[EstoqueFacil Frontend] Servindo em http://${BIND}:${PORT} via busybox httpd..."
  exec busybox httpd -f -p "${BIND}:${PORT}" -h "$SCRIPT_DIR"
else
  echo "ERRO: python3 ou busybox não encontrado para servir arquivos estáticos." >&2
  exit 1
fi
