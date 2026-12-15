#!/usr/bin/env bash
set -euo pipefail

# Uso: ./scripts/configure-node.sh --node-id 1 --self-ip 192.168.0.11 --peers "http://192.168.0.12:8080,http://192.168.0.13:8080" --secret "meu-segredo" [--port 8080] [--db-port 5432] [--pgdata ./data/pg] [--backup-dir ./backups]

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"

NODE_ID=""
SELF_IP=""
PORT="8080"
DB_PORT="5432"
DB_NAME="estoquefacil"
DB_USER="estoquefacil"
DB_PASS="estoquefacil"
PEERS=""
SECRET=""
PGDATA_DIR=""
BACKUP_DIR=""

while [ "$#" -gt 0 ]; do
  case "$1" in
    --node-id) NODE_ID="$2"; shift 2 ;;
    --self-ip) SELF_IP="$2"; shift 2 ;;
    --port) PORT="$2"; shift 2 ;;
    --db-port) DB_PORT="$2"; shift 2 ;;
    --db-pass) DB_PASS="$2"; shift 2 ;;
    --peers) PEERS="$2"; shift 2 ;;
    --secret) SECRET="$2"; shift 2 ;;
    --pgdata) PGDATA_DIR="$2"; shift 2 ;;
    --backup-dir) BACKUP_DIR="$2"; shift 2 ;;
    *) echo "Parâmetro desconhecido: $1" >&2; exit 1 ;;
  esac
done

if [ -z "$NODE_ID" ]; then
  read -r -p "Informe o ID deste nó (1, 2 ou 3): " NODE_ID
fi
if [ -z "$SELF_IP" ]; then
  DETECTED_IP=$(ip -4 -o addr show up scope global 2>/dev/null | awk '{print $4}' | cut -d/ -f1 | head -n1 || echo "127.0.0.1")
  read -r -p "IP LAN deste nó [$DETECTED_IP]: " INPUT_IP
  SELF_IP="${INPUT_IP:-$DETECTED_IP}"
fi
if [ -z "$PEERS" ]; then
  read -r -p "URLs dos outros 2 nós (separadas por vírgula): " PEERS
fi
if [ -z "$SECRET" ]; then
  read -r -p "Chave secreta compartilhada (CLUSTER_SYNC_SECRET): " SECRET
fi

PGDATA_DIR="${PGDATA_DIR:-${ROOT_DIR}/data/pgdata-node0${NODE_ID}}"
BACKUP_DIR="${BACKUP_DIR:-${ROOT_DIR}/backups}"
SEED_FLAG=$([ "$NODE_ID" = "1" ] && echo "true" || echo "false")
NODE_NAME="NODE-0${NODE_ID}"

cat > "${ROOT_DIR}/.env.properties" <<EOF
DB_HOST=127.0.0.1
DB_PORT=${DB_PORT}
DB_NAME=${DB_NAME}
DB_USER=${DB_USER}
DB_PASSWORD=${DB_PASS}
DB_SSL_MODE=disable

PORT=${PORT}
FRONTEND_PORT=3000
SPRING_DOCKER_COMPOSE_ENABLED=false

PGDATA=${PGDATA_DIR}
BACKUP_DIR=${BACKUP_DIR}
BACKUP_RETENTION_DAYS=14

CLUSTER_ENABLED=true
CLUSTER_NODE_ID=${NODE_ID}
CLUSTER_NODE_NAME=${NODE_NAME}
CLUSTER_SELF_URL=http://${SELF_IP}:${PORT}
CLUSTER_TOTAL_NODES=3
CLUSTER_PEERS=${PEERS}
CLUSTER_SYNC_SECRET=${SECRET}
JWT_SECRET=${SECRET}
CLUSTER_QUORUM_ENABLED=true
CLUSTER_SEED_ENABLED=${SEED_FLAG}
CLUSTER_HEARTBEAT_INTERVAL_MS=1000
CLUSTER_ELECTION_TIMEOUT_MIN_MS=2500
CLUSTER_ELECTION_TIMEOUT_MAX_MS=4500
CLUSTER_REPLICATION_TIMEOUT_MS=3000
CLUSTER_SYNC_INTERVAL_MS=3000
CORS_ALLOWED_ORIGINS=*
EOF

chmod 600 "${ROOT_DIR}/.env.properties" || true
echo "Arquivo ${ROOT_DIR}/.env.properties gerado para ${NODE_NAME} (http://${SELF_IP}:${PORT})."
