#!/usr/bin/env bash
set -euo pipefail

STATE_DIR="/tmp/estoquefacil-portable"
RUN_DIR="${STATE_DIR}/run"
ENV_FILE="${RUN_DIR}/portable.env"

if [ -f "$ENV_FILE" ]; then
  # shellcheck disable=SC1090
  source "$ENV_FILE"
fi

echo "[PORTÁTIL] Encerrando Load Balancer e Backends..."
for svc in portable-lb backend-1 backend-2; do
  pid_file="${RUN_DIR}/${svc}.pid"
  if [ -f "$pid_file" ]; then
    pid="$(cat "$pid_file")"
    if kill -0 "$pid" 2>/dev/null; then
      kill "$pid" || true
      sleep 2
      kill -9 "$pid" 2>/dev/null || true
    fi
    rm -f "$pid_file"
  fi
done

if [ -n "${PG_BIN:-}" ] && [ -n "${PGDATA:-}" ] && [ -x "${PG_BIN}/pg_ctl" ] && [ -f "${PGDATA}/PG_VERSION" ]; then
  if [ -d "${WORK_DIR:-}/runtime/pgsql/lib" ]; then
    export LD_LIBRARY_PATH="${WORK_DIR}/runtime/pgsql/lib:${LD_LIBRARY_PATH:-}"
  fi
  if "${PG_BIN}/pg_ctl" -D "$PGDATA" status >/dev/null 2>&1; then
    echo "[PORTÁTIL] Parando PostgreSQL portátil em ${PGDATA}..."
    "${PG_BIN}/pg_ctl" -D "$PGDATA" -m fast stop
  fi
fi

echo "Ambiente portátil encerrado com segurança."
