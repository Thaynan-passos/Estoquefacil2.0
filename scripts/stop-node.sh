#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
RUN_DIR="${ROOT_DIR}/run"
ENV_FILE="${1:-${ROOT_DIR}/.env.properties}"

if [ -f "$ENV_FILE" ]; then
  set -a
  # shellcheck disable=SC1090
  source "$ENV_FILE"
  set +a
fi

for svc in frontend backend; do
  PID_FILE="${RUN_DIR}/${svc}.pid"
  if [ -f "$PID_FILE" ]; then
    PID=$(cat "$PID_FILE")
    if kill -0 "$PID" 2>/dev/null; then
      echo "Parando ${svc} (PID ${PID})..."
      kill "$PID" || true
      sleep 2
      kill -9 "$PID" 2>/dev/null || true
    fi
    rm -f "$PID_FILE"
  fi
done

PG_BIN=""
if [ -x "${ROOT_DIR}/runtime/pgsql/bin/pg_ctl" ]; then
  PG_BIN="${ROOT_DIR}/runtime/pgsql/bin"
elif command -v pg_ctl >/dev/null 2>&1; then
  PG_BIN="$(dirname "$(command -v pg_ctl)")"
else
  PG_BIN=$(find /usr/lib/postgresql -maxdepth 2 -type d -name bin 2>/dev/null | sort -V | tail -n1 || true)
fi

PGDATA_DIR="${PGDATA:-${ROOT_DIR}/data/pgdata-node0${CLUSTER_NODE_ID:-1}}"
if [ -n "$PG_BIN" ] && [ -x "${PG_BIN}/pg_ctl" ] && [ -d "$PGDATA_DIR" ]; then
  if "${PG_BIN}/pg_ctl" -D "$PGDATA_DIR" status >/dev/null 2>&1; then
    echo "Parando PostgreSQL local em ${PGDATA_DIR}..."
    "${PG_BIN}/pg_ctl" -D "$PGDATA_DIR" -m fast stop
  fi
fi

echo "Nó parado com segurança."
