#!/usr/bin/env bash
set -euo pipefail

# EstoqueFácil 2.0 - Inicializador 100% Portátil (Linux)
# Zero Docker, Zero root/sudo, Zero apt, Zero Nginx/Python instalados.
# Executa integralmente em espaço de usuário a partir de runtime/jre21 e runtime/pgsql.

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
BASE_DIR="$SCRIPT_DIR"
if [ ! -f "${BASE_DIR}/frontend/index.html" ] && [ -f "${SCRIPT_DIR}/../frontend/index.html" ]; then
  BASE_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
fi

LB_PORT="${PORTABLE_LB_PORT:-8080}"
DB_PORT="${PORTABLE_DB_PORT:-5433}"
DB_NAME="estoquefacil"
DB_USER="estoquefacil"
DB_PASS="${PORTABLE_DB_PASSWORD:-}"
JWT_SECRET_OVERRIDE="${JWT_SECRET:-}"
JWT_SECRET="$JWT_SECRET_OVERRIDE"
PGDATA_ARG=""

while [ "$#" -gt 0 ]; do
  case "$1" in
    --port) LB_PORT="${2:-8080}"; shift 2 ;;
    --db-port) DB_PORT="${2:-5433}"; shift 2 ;;
    --pgdata) PGDATA_ARG="${2:-}"; shift 2 ;;
    -h|--help)
      echo "Uso: bash iniciar-portatil.sh [--port 8080] [--db-port 5433] [--pgdata /caminho/ext4]"
      exit 0
      ;;
    *)
      echo "ERRO: Parâmetro desconhecido: $1" >&2
      exit 1
      ;;
  esac
done

STATE_DIR="/tmp/estoquefacil-portable"
SRC_FS="$(df -PT "$BASE_DIR" 2>/dev/null | awk 'NR==2 {print $2}' || echo 'unknown')"
WORK_DIR="$BASE_DIR"

needs_stage="false"
case "$SRC_FS" in
  vfat|exfat|msdos|fuseblk|ntfs|ntfs3) needs_stage="true" ;;
esac
if [ ! -w "$BASE_DIR" ]; then
  needs_stage="true"
fi
if mount | grep -F " $(df -P "$BASE_DIR" 2>/dev/null | awk 'NR==2 {print $6}') " | grep -q 'noexec'; then
  needs_stage="true"
fi

if [ "$needs_stage" = "true" ]; then
  WORK_DIR="${STATE_DIR}/work"
  echo "[INFO] Origem em '${SRC_FS}' (ou somente leitura/noexec). Preparando runtime em ${WORK_DIR}..."
  rm -rf "$WORK_DIR"
  mkdir -p "$WORK_DIR"
  tar -C "$BASE_DIR" \
    --exclude='.git' \
    --exclude='.local-cluster' \
    --exclude='portable-dist*' \
    --exclude='data' \
    --exclude='logs' \
    --exclude='run' \
    -cf - . | tar -C "$WORK_DIR" -xf -
  chmod +x "${WORK_DIR}/runtime/jre21/bin/"* 2>/dev/null || true
  chmod +x "${WORK_DIR}/runtime/pgsql/bin/"* 2>/dev/null || true
fi

if [ -x "${WORK_DIR}/runtime/jre21/bin/java" ]; then
  JAVA_BIN="${WORK_DIR}/runtime/jre21/bin/java"
elif command -v java >/dev/null 2>&1; then
  JAVA_BIN="$(command -v java)"
else
  echo "ERRO: Java 21+ não encontrado em ${WORK_DIR}/runtime/jre21/bin/java nem no PATH." >&2
  exit 1
fi

PG_BIN=""
if [ -x "${WORK_DIR}/runtime/pgsql/bin/pg_ctl" ]; then
  PG_BIN="${WORK_DIR}/runtime/pgsql/bin"
elif command -v pg_ctl >/dev/null 2>&1; then
  PG_BIN="$(dirname "$(command -v pg_ctl)")"
else
  PG_BIN="$(find /usr/lib/postgresql -maxdepth 2 -type d -name bin 2>/dev/null | sort -V | tail -n1 || true)"
fi

if [ -z "$PG_BIN" ] || [ ! -x "${PG_BIN}/pg_ctl" ]; then
  echo "ERRO: Binários PostgreSQL não encontrados em ${WORK_DIR}/runtime/pgsql/bin." >&2
  exit 1
fi

if [ -d "${WORK_DIR}/runtime/pgsql/lib" ]; then
  export LD_LIBRARY_PATH="${WORK_DIR}/runtime/pgsql/lib:${LD_LIBRARY_PATH:-}"
fi

APP_MODE=""
APP_JAR="$(find "$WORK_DIR" "${WORK_DIR}/target" -maxdepth 1 -name "EstoqueFacil-*.jar" ! -name "*.original" 2>/dev/null | head -n1 || true)"
APP_CP=""
if [ -n "$APP_JAR" ]; then
  APP_MODE="jar"
  APP_ARGS=(-jar "$APP_JAR")
elif [ -d "${WORK_DIR}/app/classes" ] && [ -d "${WORK_DIR}/app/lib" ]; then
  APP_MODE="cp"
  APP_CP="${WORK_DIR}/app/classes:${WORK_DIR}/app/lib/*"
  APP_ARGS=(-cp "$APP_CP" com.EstoqueFacil.EstoqueFacil.EstoqueFacilApplication)
else
  echo "ERRO: Nenhum JAR nem app/classes + app/lib encontrado." >&2
  exit 1
fi

RUN_DIR="${STATE_DIR}/run"
LOG_DIR="${STATE_DIR}/logs"
PGDATA="${PGDATA_ARG:-${STATE_DIR}/pgdata}"
PG_SOCK_DIR="/tmp/estoquefacil-pgsock"
mkdir -p "$RUN_DIR" "$LOG_DIR" "$PGDATA" "$PG_SOCK_DIR" "${STATE_DIR}/backups"
chmod 700 "$PGDATA" "$PG_SOCK_DIR"

DB_PASSWORD_FILE="${PGDATA}/.estoquefacil-db-password"
if [ -s "$DB_PASSWORD_FILE" ]; then
  DB_PASS="$(tr -d '\r\n' < "$DB_PASSWORD_FILE")"
elif [ -n "$DB_PASS" ]; then
  :
elif [ ! -f "${PGDATA}/PG_VERSION" ]; then
  DB_PASS="$(od -An -N32 -tx1 /dev/urandom | tr -d ' \n')"
else
  echo "ERRO: Defina PORTABLE_DB_PASSWORD para o banco existente sem arquivo de credenciais." >&2
  exit 1
fi

JWT_SECRET_FILE="${PGDATA}/.estoquefacil-jwt-secret"
if [ -z "$JWT_SECRET" ]; then
  if [ -s "$JWT_SECRET_FILE" ]; then
    JWT_SECRET="$(tr -d '\r\n' < "$JWT_SECRET_FILE")"
  else
    JWT_SECRET="$(od -An -N32 -tx1 /dev/urandom | tr -d ' \n')"
  fi
fi

if [ ! -f "${PGDATA}/PG_VERSION" ]; then
  echo "[PG] Inicializando banco portátil em ${PGDATA}..."
  PWFILE="${RUN_DIR}/.pgpass_init"
  printf '%s\n' "$DB_PASS" > "$PWFILE"
  chmod 600 "$PWFILE"
  "${PG_BIN}/initdb" -D "$PGDATA" -U "$DB_USER" --auth=scram-sha-256 --pwfile="$PWFILE" --encoding=UTF8 --locale=C.UTF-8 > "${LOG_DIR}/pg_init.log" 2>&1
  rm -f "$PWFILE"

  cat >> "${PGDATA}/postgresql.conf" <<EOF
listen_addresses = '127.0.0.1'
port = ${DB_PORT}
unix_socket_directories = '${PG_SOCK_DIR}'
shared_buffers = 32MB
max_connections = 50
EOF
fi

if [ ! -s "$DB_PASSWORD_FILE" ]; then
  printf '%s\n' "$DB_PASS" > "$DB_PASSWORD_FILE"
  chmod 600 "$DB_PASSWORD_FILE"
fi

if [ ! -s "$JWT_SECRET_FILE" ] || [ -n "$JWT_SECRET_OVERRIDE" ]; then
  printf '%s\n' "$JWT_SECRET" > "$JWT_SECRET_FILE"
  chmod 600 "$JWT_SECRET_FILE"
fi

if ! "${PG_BIN}/pg_ctl" -D "$PGDATA" status >/dev/null 2>&1; then
  echo "[PG] Subindo PostgreSQL portátil na porta ${DB_PORT}..."
  "${PG_BIN}/pg_ctl" -D "$PGDATA" -l "${LOG_DIR}/postgres.log" -o "-k ${PG_SOCK_DIR} -p ${DB_PORT}" start
fi

export PGPASSWORD="$DB_PASS"
if ! "${PG_BIN}/psql" -h 127.0.0.1 -p "$DB_PORT" -U "$DB_USER" -d postgres -tAc "SELECT 1 FROM pg_database WHERE datname='${DB_NAME}'" | grep -q 1; then
  echo "[PG] Criando banco ${DB_NAME}..."
  "${PG_BIN}/createdb" -h 127.0.0.1 -p "$DB_PORT" -U "$DB_USER" "$DB_NAME"
fi
unset PGPASSWORD

cat > "${RUN_DIR}/portable.env" <<EOF
STATE_DIR=${STATE_DIR}
WORK_DIR=${WORK_DIR}
JAVA_BIN=${JAVA_BIN}
PG_BIN=${PG_BIN}
PGDATA=${PGDATA}
DB_PORT=${DB_PORT}
DB_NAME=${DB_NAME}
DB_USER=${DB_USER}
DB_PASS=${DB_PASS}
LB_PORT=${LB_PORT}
APP_MODE=${APP_MODE}
APP_JAR=${APP_JAR}
APP_CP=${APP_CP}
EOF
chmod 600 "${RUN_DIR}/portable.env"

COMMON_PROPS=(
  --spring.docker.compose.enabled=false
  --DB_HOST=127.0.0.1
  --DB_PORT="${DB_PORT}"
  --DB_NAME="${DB_NAME}"
  --DB_USER="${DB_USER}"
  --DB_PASSWORD="${DB_PASS}"
  --DB_SSL_MODE=disable
  --CLUSTER_ENABLED=false
  --CLUSTER_QUORUM_ENABLED=false
  --JWT_SECRET="${JWT_SECRET}"
  --CORS_ALLOWED_ORIGINS=*
  --BACKUP_DIR="${STATE_DIR}/backups"
)

echo "[APP] Iniciando Backend 1 (127.0.0.1:8081)..."
nohup "$JAVA_BIN" -Xms128m -Xmx384m -XX:+UseSerialGC "${APP_ARGS[@]}" \
  --server.port=8081 --CLUSTER_NODE_NAME=NODE-01 --CLUSTER_SELF_URL=http://127.0.0.1:8081 \
  "${COMMON_PROPS[@]}" > "${LOG_DIR}/backend-1.log" 2>&1 &
echo $! > "${RUN_DIR}/backend-1.pid"

"$JAVA_BIN" "${APP_ARGS[@]}" --portable-wait="http://127.0.0.1:8081/actuator/health" --timeout=90

echo "[APP] Iniciando Backend 2 (127.0.0.1:8082)..."
nohup "$JAVA_BIN" -Xms128m -Xmx384m -XX:+UseSerialGC "${APP_ARGS[@]}" \
  --server.port=8082 --CLUSTER_NODE_NAME=NODE-02 --CLUSTER_SELF_URL=http://127.0.0.1:8082 \
  "${COMMON_PROPS[@]}" > "${LOG_DIR}/backend-2.log" 2>&1 &
echo $! > "${RUN_DIR}/backend-2.pid"

"$JAVA_BIN" "${APP_ARGS[@]}" --portable-wait="http://127.0.0.1:8082/actuator/health" --timeout=90

echo "[LB] Iniciando Load Balancer + Frontend na porta ${LB_PORT}..."
nohup "$JAVA_BIN" -Xms32m -Xmx96m -XX:+UseSerialGC "${APP_ARGS[@]}" \
  --portable-lb --bind=0.0.0.0 --port="${LB_PORT}" \
  --frontend="${WORK_DIR}/frontend" \
  --backends="http://127.0.0.1:8081,http://127.0.0.1:8082" \
  > "${LOG_DIR}/portable-lb.log" 2>&1 &
echo $! > "${RUN_DIR}/portable-lb.pid"

"$JAVA_BIN" "${APP_ARGS[@]}" --portable-wait="http://127.0.0.1:${LB_PORT}/lb-health" --timeout=30

echo ""
echo "============================================================"
echo "  ESTOQUEFÁCIL 2.0 PORTÁTIL INICIADO (ZERO DEPENDÊNCIAS)"
echo "============================================================"
echo "  Acesse no navegador : http://127.0.0.1:${LB_PORT}"
echo "  Saúde LB            : http://127.0.0.1:${LB_PORT}/lb-health"
echo "  Backends internos   : 127.0.0.1:8081 e 127.0.0.1:8082"
echo "  PostgreSQL portátil : 127.0.0.1:${DB_PORT}"
echo "  Logs                : ${LOG_DIR}"
echo "  Criar Gerente       : bash \"${SCRIPT_DIR}/criar-gerente-portatil.sh\""
echo "  Parar Tudo          : bash \"${SCRIPT_DIR}/parar-portatil.sh\""
echo "============================================================"
