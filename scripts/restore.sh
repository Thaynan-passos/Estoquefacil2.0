#!/usr/bin/env bash
set -euo pipefail

# Restauração validada de backup PostgreSQL com checagem prévia de SHA-256.
# Uso: ./scripts/restore.sh <arquivo.dump> [banco_destino]

if [ "$#" -lt 1 ]; then
  echo "Uso: $0 <caminho_arquivo.dump> [banco_destino]" >&2
  exit 1
fi

DUMP_FILE="$1"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
ENV_FILE="${ROOT_DIR}/.env.properties"

[ -f "$DUMP_FILE" ] || { echo "ERRO: Arquivo não encontrado: $DUMP_FILE" >&2; exit 1; }
[ -f "$ENV_FILE" ] || { echo "ERRO: .env.properties ausente." >&2; exit 1; }

set -a
# shellcheck disable=SC1090
source "$ENV_FILE"
set +a

TARGET_DB="${2:-${DB_NAME:-estoquefacil}}"

if [ -f "${DUMP_FILE}.sha256" ]; then
  EXPECTED=$(awk '{print $1}' "${DUMP_FILE}.sha256")
  ACTUAL=$(sha256sum "$DUMP_FILE" | awk '{print $1}')
  if [ "$EXPECTED" != "$ACTUAL" ]; then
    echo "ERRO CRÍTICO: Falha na verificação SHA-256 do backup!" >&2
    exit 1
  fi
  echo "[OK] Assinatura SHA-256 validada: $ACTUAL"
fi

PG_BIN=""
if [ -x "${ROOT_DIR}/runtime/pgsql/bin/pg_restore" ]; then
  PG_BIN="${ROOT_DIR}/runtime/pgsql/bin"
elif command -v pg_restore >/dev/null 2>&1; then
  PG_BIN="$(dirname "$(command -v pg_restore)")"
else
  PG_BIN=$(find /usr/lib/postgresql -maxdepth 2 -type d -name bin 2>/dev/null | sort -V | tail -n1 || true)
fi

export PGPASSWORD="${DB_PASSWORD:-estoquefacil}"
"${PG_BIN}/pg_restore" --clean --if-exists --no-owner -h "${DB_HOST:-127.0.0.1}" -p "${DB_PORT:-5432}" \
  -U "${DB_USER:-estoquefacil}" -d "$TARGET_DB" "$DUMP_FILE"

echo "[RESTAURAÇÃO CONCLUÍDA] Banco ${TARGET_DB} restaurado a partir de $(basename "$DUMP_FILE")."
