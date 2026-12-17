#!/usr/bin/env bash
set -euo pipefail

# Inicia PostgreSQL local (sem root), Backend Java e Frontend independente em modo portátil.
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
ENV_FILE="${1:-${ROOT_DIR}/.env.properties}"

if [ ! -f "$ENV_FILE" ]; then
  echo "ERRO: Arquivo de configuração não encontrado: $ENV_FILE" >&2
  exit 1
fi

set -a
# shellcheck disable=SC1090
source "$ENV_FILE"
set +a

RUN_DIR="${ROOT_DIR}/run"
LOG_DIR="${ROOT_DIR}/logs"
mkdir -p "$RUN_DIR" "$LOG_DIR" "${BACKUP_DIR:-${ROOT_DIR}/backups}"

# Localizar Java (prioriza JRE embarcado portátil)
if [ -x "${ROOT_DIR}/runtime/jre21/bin/java" ]; then
  JAVA_BIN="${ROOT_DIR}/runtime/jre21/bin/java"
elif command -v java >/dev/null 2>&1; then
  JAVA_BIN="$(command -v java)"
else
  echo "ERRO: Java 21+ não encontrado (nem em runtime/jre21 nem no PATH)." >&2
  exit 1
fi

# Localizar binários PostgreSQL (prioriza portátil em runtime/pgsql)
PG_BIN=""
if [ -x "${ROOT_DIR}/runtime/pgsql/bin/pg_ctl" ]; then
  PG_BIN="${ROOT_DIR}/runtime/pgsql/bin"
elif command -v pg_ctl >/dev/null 2>&1; then
  PG_BIN="$(dirname "$(command -v pg_ctl)")"
else
  PG_SYS_DIR=$(find /usr/lib/postgresql -maxdepth 2 -type d -name bin 2>/dev/null | sort -V | tail -n1 || true)
  PG_BIN="$PG_SYS_DIR"
fi

if [ -z "$PG_BIN" ] || [ ! -x "${PG_BIN}/pg_ctl" ]; then
  echo "ERRO: Binários PostgreSQL (pg_ctl/initdb) não encontrados." >&2
  exit 1
fi

if [ -d "${ROOT_DIR}/runtime/pgsql/lib" ]; then
  export LD_LIBRARY_PATH="${ROOT_DIR}/runtime/pgsql/lib:${LD_LIBRARY_PATH:-}"
fi

PGDATA_DIR="${PGDATA:-${ROOT_DIR}/data/pgdata-node0${CLUSTER_NODE_ID:-1}}"
PG_SOCK_DIR="${PG_SOCK_DIR:-/tmp/estoquefacil-pgsock-node${CLUSTER_NODE_ID:-1}}"
mkdir -p "$PGDATA_DIR" "$PG_SOCK_DIR"
chmod 700 "$PG_SOCK_DIR"

if [ ! -f "${PGDATA_DIR}/PG_VERSION" ]; then
  echo "[PG] Inicializando diretório de dados em ${PGDATA_DIR}..."
  PWFILE="${RUN_DIR}/.pgpass_init"
  printf '%s\n' "${DB_PASSWORD:-estoquefacil}" > "$PWFILE"
  chmod 600 "$PWFILE"
  "${PG_BIN}/initdb" -D "$PGDATA_DIR" -U "${DB_USER:-estoquefacil}" --auth=scram-sha-256 --pwfile="$PWFILE" --encoding=UTF8 --locale=C.UTF-8 >/dev/null
  rm -f "$PWFILE"

  cat >> "${PGDATA_DIR}/postgresql.conf" <<EOF
listen_addresses = '127.0.0.1'
port = ${DB_PORT:-5432}
unix_socket_directories = '${PG_SOCK_DIR}'
shared_buffers = 64MB
work_mem = 4MB
max_connections = 40
synchronous_commit = on
EOF
fi

if ! "${PG_BIN}/pg_ctl" -D "$PGDATA_DIR" status >/dev/null 2>&1; then
  echo "[PG] Subindo PostgreSQL local na porta ${DB_PORT:-5432}..."
  "${PG_BIN}/pg_ctl" -D "$PGDATA_DIR" -l "${LOG_DIR}/postgres.log" -o "-k ${PG_SOCK_DIR} -p ${DB_PORT:-5432}" start
fi

export PGPASSWORD="${DB_PASSWORD:-estoquefacil}"
if ! "${PG_BIN}/psql" -h 127.0.0.1 -p "${DB_PORT:-5432}" -U "${DB_USER:-estoquefacil}" -d postgres -tAc "SELECT 1 FROM pg_database WHERE datname='${DB_NAME:-estoquefacil}'" | grep -q 1; then
  echo "[PG] Criando banco de dados ${DB_NAME:-estoquefacil}..."
  "${PG_BIN}/createdb" -h 127.0.0.1 -p "${DB_PORT:-5432}" -U "${DB_USER:-estoquefacil}" "${DB_NAME:-estoquefacil}"
fi

JAR_FILE=$(find "${ROOT_DIR}" "${ROOT_DIR}/target" -maxdepth 1 -name "EstoqueFacil-*.jar" ! -name "*.original" 2>/dev/null | head -n1 || true)
if [ -z "$JAR_FILE" ]; then
  echo "ERRO: JAR do EstoqueFacil não encontrado na raiz ou em target/." >&2
  exit 1
fi

JAVA_OPTS="${JAVA_OPTS:--Xms128m -Xmx384m -XX:+UseSerialGC}"
echo "[APP] Iniciando Backend (${CLUSTER_NODE_NAME:-NODE-01}) na porta ${PORT:-8080}..."
nohup "$JAVA_BIN" $JAVA_OPTS -jar "$JAR_FILE" --spring.config.additional-location="optional:file:${ENV_FILE}" > "${LOG_DIR}/backend.log" 2>&1 &
echo $! > "${RUN_DIR}/backend.pid"

if [ -x "${ROOT_DIR}/frontend/serve.sh" ] || [ -f "${ROOT_DIR}/frontend/serve.sh" ]; then
  echo "[WEB] Iniciando Frontend independente na porta ${FRONTEND_PORT:-3000}..."
  nohup bash "${ROOT_DIR}/frontend/serve.sh" > "${LOG_DIR}/frontend.log" 2>&1 &
  echo $! > "${RUN_DIR}/frontend.pid"
fi

echo "Serviços iniciados. Logs em ${LOG_DIR}."
