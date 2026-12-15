#!/usr/bin/env bash
set -euo pipefail

# Backup automatizado com verificação de integridade (SHA-256 + pg_restore --list) e retenção.
# Uso: ./scripts/backup.sh [FULL|INCREMENTAL]

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
ENV_FILE="${ROOT_DIR}/.env.properties"

[ -f "$ENV_FILE" ] || { echo "ERRO: .env.properties ausente." >&2; exit 1; }
set -a
# shellcheck disable=SC1090
source "$ENV_FILE"
set +a

BACKUP_TYPE="${1:-FULL}"
DEST_DIR="${BACKUP_DIR:-${ROOT_DIR}/backups}"
RETENTION_DAYS="${BACKUP_RETENTION_DAYS:-14}"
mkdir -p "$DEST_DIR"

PG_BIN=""
if [ -x "${ROOT_DIR}/runtime/pgsql/bin/pg_dump" ]; then
  PG_BIN="${ROOT_DIR}/runtime/pgsql/bin"
elif command -v pg_dump >/dev/null 2>&1; then
  PG_BIN="$(dirname "$(command -v pg_dump)")"
else
  PG_BIN=$(find /usr/lib/postgresql -maxdepth 2 -type d -name bin 2>/dev/null | sort -V | tail -n1 || true)
fi

[ -n "$PG_BIN" ] || { echo "ERRO: pg_dump não encontrado." >&2; exit 1; }

STAMP=$(date +%Y%m%d_%H%M%S)
NODE_TAG="${CLUSTER_NODE_NAME:-NODE-0${CLUSTER_NODE_ID:-1}}"
DUMP_FILE="${DEST_DIR}/estoquefacil_${NODE_TAG}_${BACKUP_TYPE}_${STAMP}.dump"

export PGPASSWORD="${DB_PASSWORD:-estoquefacil}"
"${PG_BIN}/pg_dump" -h "${DB_HOST:-127.0.0.1}" -p "${DB_PORT:-5432}" -U "${DB_USER:-estoquefacil}" \
  -Fc -f "$DUMP_FILE" "${DB_NAME:-estoquefacil}"

# Validação de integridade do arquivo custom dump
"${PG_BIN}/pg_restore" --list "$DUMP_FILE" >/dev/null
SHA=$(sha256sum "$DUMP_FILE" | awk '{print $1}')
echo "$SHA  $(basename "$DUMP_FILE")" > "${DUMP_FILE}.sha256"
SIZE=$(wc -c < "$DUMP_FILE" | xargs)

echo "[BACKUP OK] Arquivo: ${DUMP_FILE} | Tamanho: ${SIZE} bytes | SHA-256: ${SHA}"

# Política de retenção
find "$DEST_DIR" -type f -name "estoquefacil_*.dump*" -mtime "+${RETENTION_DAYS}" -delete || true

# Registrar auditoria na API local se disponível
LOCAL_URL="http://127.0.0.1:${PORT:-8080}/api/cluster/backup/record"
curl -sf --max-time 3 -X POST "$LOCAL_URL" \
  -H "Content-Type: application/json" \
  -H "X-Cluster-Token: ${CLUSTER_SYNC_SECRET:-}" \
  -d "{\"backupFile\":\"$(basename "$DUMP_FILE")\",\"backupType\":\"${BACKUP_TYPE}\",\"sizeBytes\":${SIZE},\"sha256\":\"${SHA}\",\"status\":\"SUCCESS\",\"details\":\"Verificado com pg_restore --list\"}" \
  >/dev/null 2>&1 || true
