#!/usr/bin/env bash
set -euo pipefail

# Encerra com segurança o ambiente iniciado por scripts/run-live-mint.sh
# (tanto em modo native quanto em modo docker).

LIVE_STATE_DIR="/tmp/estoquefacil-live"
STATE_FILE="${LIVE_STATE_DIR}/state.env"
NGINX_SITE_NAME="estoquefacil-lb"
CLEAN_LOOP="false"

while [ "$#" -gt 0 ]; do
  case "$1" in
    --clean-loop)
      CLEAN_LOOP="true"
      shift
      ;;
    -h|--help)
      echo "Uso: sudo bash scripts/stop-live-mint.sh [--clean-loop]"
      exit 0
      ;;
    *)
      echo "ERRO: Parâmetro desconhecido: $1" >&2
      exit 1
      ;;
  esac
done

if [ "${EUID:-$(id -u)}" -ne 0 ]; then
  echo "ERRO: Execute como root: sudo bash scripts/stop-live-mint.sh" >&2
  exit 1
fi

if [ ! -f "$STATE_FILE" ]; then
  echo "[INFO] Nenhum estado ativo encontrado em ${STATE_FILE}."
  exit 0
fi

# shellcheck disable=SC1090
source "$STATE_FILE"

if [ "${LIVE_MODE:-}" = "docker" ]; then
  echo "[DOCKER] Derrubando containers em ${WORK_DIR:-.}..."
  if [ -n "${WORK_DIR:-}" ] && [ -d "${WORK_DIR}" ]; then
    cd "${WORK_DIR}"
    if docker compose version >/dev/null 2>&1; then
      docker compose down || true
    elif command -v docker-compose >/dev/null 2>&1; then
      docker-compose down || true
    fi
  fi
  if [ "$CLEAN_LOOP" = "true" ] && [ -n "${LOOP_IMG:-}" ]; then
    systemctl stop docker docker.socket containerd 2>/dev/null || service docker stop 2>/dev/null || true
    if mountpoint -q /var/lib/docker; then
      umount /var/lib/docker || true
    fi
    rm -f "$LOOP_IMG"
    echo "[DOCKER] Loopback ext4 removido."
  fi
else
  echo "[NATIVE] Encerrando backends, Nginx e PostgreSQL..."
  for name in backend-1 backend-2; do
    pid_file="${LIVE_STATE_DIR}/${name}.pid"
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

  if [ -L "/etc/nginx/sites-enabled/${NGINX_SITE_NAME}" ]; then
    rm -f "/etc/nginx/sites-enabled/${NGINX_SITE_NAME}"
    systemctl reload nginx 2>/dev/null || service nginx reload 2>/dev/null || true
  fi

  if [ -n "${PG_BIN:-}" ] && [ -n "${PGDATA_DIR:-}" ] && [ -n "${RUN_USER:-}" ] && [ -d "${PGDATA_DIR}" ]; then
    if su -s /bin/bash "$RUN_USER" -c "'${PG_BIN}/pg_ctl' -D '${PGDATA_DIR}' status >/dev/null 2>&1"; then
      su -s /bin/bash "$RUN_USER" -c "'${PG_BIN}/pg_ctl' -D '${PGDATA_DIR}' -m fast stop"
    fi
  fi
fi

echo "Ambiente Live Mint encerrado com segurança."
