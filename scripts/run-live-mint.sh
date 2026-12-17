#!/usr/bin/env bash
set -euo pipefail

# Bootstrap completo do EstoqueFácil 2.0 para Linux Mint Live USB
# (modo pré-teste e instalação, sem pacotes pré-instalados e raiz em overlayfs).
#
# Suporta:
#   --mode auto    Detecta RAM/overlayfs e escolhe o melhor modo (padrão)
#   --mode native  Sem Docker: instala Java 21, PostgreSQL e Nginx LB (recomendado em Live USB)
#   --mode docker  Com Docker: corrige erro de overlayfs via loopback ext4 ou driver vfs

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"

MODE="auto"
STORAGE="auto"
LB_PORT="8080"
PGDATA_ARG=""

LIVE_STATE_DIR="/tmp/estoquefacil-live"
LIVE_SRC_DIR="/tmp/estoquefacil-live-src"
LOOP_IMG="/tmp/estoquefacil-docker-ext4.img"
NGINX_SITE_NAME="estoquefacil-lb"
FE_WWW_DIR="/var/www/estoquefacil-frontend"
DB_NAME="estoquefacil"
DB_USER="estoquefacil"
DB_PASS="${DB_PASSWORD:-}"
JWT_SECRET="${JWT_SECRET:-}"

usage() {
  cat <<'EOF'
Uso: sudo bash scripts/run-live-mint.sh [opções]

Opções:
  --mode auto|docker|native   Modo de execução (padrão: auto)
  --storage auto|ext4-loop|vfs
                              Estratégia para Docker sobre overlayfs (padrão: auto)
  --port <porta>              Porta HTTP do Load Balancer Nginx (padrão: 8080)
  --pgdata <diretorio>        Diretório de dados PostgreSQL no modo native
                              (útil para apontar para SSD/partição ext4 persistente)
  -h, --help                  Exibe esta ajuda

Exemplos:
  sudo bash scripts/run-live-mint.sh --mode native
  sudo bash scripts/run-live-mint.sh --mode docker --storage ext4-loop
  sudo bash scripts/run-live-mint.sh --mode native --pgdata /media/mint/SSD/pgdata
EOF
}

while [ "$#" -gt 0 ]; do
  case "$1" in
    --mode)
      MODE="${2:-}"
      shift 2
      ;;
    --storage)
      STORAGE="${2:-}"
      shift 2
      ;;
    --port)
      LB_PORT="${2:-8080}"
      shift 2
      ;;
    --pgdata)
      PGDATA_ARG="${2:-}"
      shift 2
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    *)
      echo "ERRO: Parâmetro desconhecido: $1" >&2
      usage >&2
      exit 1
      ;;
  esac
done

case "$MODE" in
  auto|docker|native) ;;
  *)
    echo "ERRO: --mode inválido '$MODE'. Use auto, docker ou native." >&2
    exit 1
    ;;
esac

case "$STORAGE" in
  auto|ext4-loop|vfs) ;;
  *)
    echo "ERRO: --storage inválido '$STORAGE'. Use auto, ext4-loop ou vfs." >&2
    exit 1
    ;;
esac

if [ "${EUID:-$(id -u)}" -ne 0 ]; then
  echo "ERRO: Este script precisa de permissões root para instalar pacotes e configurar serviços." >&2
  echo "Execute com:" >&2
  echo "  sudo bash \"$SCRIPT_DIR/run-live-mint.sh\" --mode $MODE --port $LB_PORT" >&2
  exit 1
fi

resolve_run_user() {
  if [ -n "${SUDO_USER:-}" ] && [ "${SUDO_USER}" != "root" ] && id "${SUDO_USER}" >/dev/null 2>&1; then
    printf '%s' "${SUDO_USER}"
    return 0
  fi
  for candidate in mint ubuntu postgres nobody; do
    if id "$candidate" >/dev/null 2>&1; then
      printf '%s' "$candidate"
      return 0
    fi
  done
  echo "ERRO: Não foi possível localizar um usuário não-root válido para PostgreSQL/Java." >&2
  exit 1
}

RUN_USER="$(resolve_run_user)"
RUN_GROUP="$(id -gn "$RUN_USER")"
echo "[INFO] Usuário de execução para serviços de aplicação/banco: ${RUN_USER}"

get_fs_type() {
  df -PT "$1" 2>/dev/null | awk 'NR==2 {print $2}' || echo "unknown"
}

get_avail_mb() {
  df -Pm "$1" 2>/dev/null | awk 'NR==2 {print $4}' || echo "0"
}

get_total_ram_mb() {
  awk '/MemTotal:/ {printf "%d", $2/1024}' /proc/meminfo 2>/dev/null || echo "0"
}

check_internet_for_apt() {
  if command -v curl >/dev/null 2>&1; then
    if curl -fsSL --max-time 6 http://archive.ubuntu.com/ubuntu/ >/dev/null 2>&1 \
      || curl -fsSL --max-time 6 https://packages.linuxmint.com/ >/dev/null 2>&1; then
      return 0
    fi
  elif getent hosts archive.ubuntu.com >/dev/null 2>&1 || getent hosts packages.linuxmint.com >/dev/null 2>&1; then
    return 0
  fi
  echo "ERRO: Sem acesso à internet para instalar pacotes via apt no Live USB." >&2
  echo "Conecte o computador à rede (Wi-Fi ou cabo) ou consulte docs/LINUX-MINT-USB-DEPLOY.md para pacote portátil offline." >&2
  exit 1
}

APT_UPDATED="false"
apt_install_if_missing() {
  local missing=()
  for pkg in "$@"; do
    if ! dpkg -s "$pkg" >/dev/null 2>&1; then
      missing+=("$pkg")
    fi
  done
  if [ "${#missing[@]}" -eq 0 ]; then
    return 0
  fi
  check_internet_for_apt
  if [ "$APT_UPDATED" != "true" ]; then
    echo "[APT] Atualizando índice de pacotes..."
    DEBIAN_FRONTEND=noninteractive apt-get update -qq
    APT_UPDATED="true"
  fi
  echo "[APT] Instalando pacotes: ${missing[*]}..."
  DEBIAN_FRONTEND=noninteractive apt-get install -y -qq "${missing[@]}"
}

prepare_workdir() {
  local src_fs
  src_fs="$(get_fs_type "$ROOT_DIR")"
  echo "[INFO] Sistema de arquivos da pasta do projeto (${ROOT_DIR}): ${src_fs}"
  case "$src_fs" in
    vfat|exfat|msdos|fuseblk|ntfs|ntfs3)
      echo "[WARN] Projeto está em partição ${src_fs} (pendrive/Windows), incompatível com permissões POSIX/Docker."
      echo "[INFO] Copiando projeto limpo para ${LIVE_SRC_DIR} (em RAM/ext)..."
      rm -rf "$LIVE_SRC_DIR"
      mkdir -p "$LIVE_SRC_DIR"
      tar -C "$ROOT_DIR" \
        --exclude='.git' \
        --exclude='.local-cluster' \
        --exclude='target' \
        --exclude='backups' \
        --exclude='portable-dist' \
        -cf - . | tar -C "$LIVE_SRC_DIR" -xf -
      chown -R "${RUN_USER}:${RUN_GROUP}" "$LIVE_SRC_DIR"
      WORK_DIR="$LIVE_SRC_DIR"
      ;;
    *)
      WORK_DIR="$ROOT_DIR"
      ;;
  esac
  chmod +x "${WORK_DIR}/mvnw" "${WORK_DIR}/criar-gerente.sh" 2>/dev/null || true
  chmod +x "${WORK_DIR}/scripts/"*.sh "${WORK_DIR}/frontend/40-frontend-config.sh" "${WORK_DIR}/nginx/30-lb-upstreams.sh" 2>/dev/null || true
}

ROOT_FS="$(get_fs_type /)"
TOTAL_RAM_MB="$(get_total_ram_mb)"
TMP_AVAIL_MB="$(get_avail_mb /tmp)"

if [ "$MODE" = "auto" ]; then
  if [ "$ROOT_FS" = "overlay" ] || [ "$ROOT_FS" = "overlayfs" ] || [ "$ROOT_FS" = "aufs" ] || [ "$ROOT_FS" = "tmpfs" ]; then
    if [ "$TOTAL_RAM_MB" -lt 6000 ] || [ "$TMP_AVAIL_MB" -lt 4500 ]; then
      MODE="native"
      echo "[AUTO] Live USB em '${ROOT_FS}' com ${TOTAL_RAM_MB} MB RAM / ${TMP_AVAIL_MB} MB livres -> selecionando modo NATIVE (sem Docker)."
    else
      MODE="docker"
      echo "[AUTO] Live USB com recursos suficientes (${TOTAL_RAM_MB} MB RAM) -> selecionando modo DOCKER."
    fi
  else
    MODE="docker"
    echo "[AUTO] Sistema em '${ROOT_FS}' -> selecionando modo DOCKER."
  fi
fi

prepare_workdir
mkdir -p "$LIVE_STATE_DIR"

run_docker_mode() {
  echo "=== Iniciando EstoqueFácil 2.0 (Docker + Nginx LB) no Linux Mint Live ==="

  if ! command -v docker >/dev/null 2>&1; then
    apt_install_if_missing docker.io curl
  fi
  if ! docker compose version >/dev/null 2>&1; then
    apt_install_if_missing docker-compose-v2 || apt_install_if_missing docker-compose-plugin || apt_install_if_missing docker-compose
  fi

  local docker_root="/var/lib/docker"
  local docker_fs
  if [ -d "$docker_root" ]; then
    docker_fs="$(get_fs_type "$docker_root")"
  else
    docker_fs="$(get_fs_type /)"
  fi

  echo "[DOCKER] Sistema de arquivos de ${docker_root}: ${docker_fs}"
  if [ "$docker_fs" = "overlay" ] || [ "$docker_fs" = "overlayfs" ] || [ "$docker_fs" = "aufs" ] || [ "$docker_fs" = "tmpfs" ]; then
    echo "[WARN] Docker não suporta driver overlay2 diretamente sobre ${docker_fs}."
    systemctl stop docker docker.socket containerd 2>/dev/null || service docker stop 2>/dev/null || true

    local chosen_storage="$STORAGE"
    if [ "$chosen_storage" = "auto" ]; then
      local tmp_mb
      tmp_mb="$(get_avail_mb /tmp)"
      if [ "$tmp_mb" -ge 6500 ]; then
        chosen_storage="ext4-loop"
      else
        chosen_storage="vfs"
      fi
    fi

    mkdir -p /etc/docker "$docker_root"
    if [ "$chosen_storage" = "ext4-loop" ]; then
      echo "[DOCKER] Criando imagem loopback ext4 em ${LOOP_IMG} para habilitar overlay2..."
      if ! mountpoint -q "$docker_root"; then
        truncate -s 6G "$LOOP_IMG"
        mkfs.ext4 -F -q "$LOOP_IMG"
        mount -o loop "$LOOP_IMG" "$docker_root"
      fi
      printf '{\n  "storage-driver": "overlay2"\n}\n' > /etc/docker/daemon.json
    else
      echo "[DOCKER] Configurando storage-driver 'vfs' em /etc/docker/daemon.json..."
      printf '{\n  "storage-driver": "vfs"\n}\n' > /etc/docker/daemon.json
    fi

    systemctl start containerd 2>/dev/null || true
    systemctl start docker 2>/dev/null || service docker start
  else
    systemctl start docker 2>/dev/null || service docker start || true
  fi

  docker info >/dev/null
  echo "[DOCKER] Daemon Docker operacional (Storage Driver: $(docker info --format '{{.Driver}}' 2>/dev/null || echo 'ok'))."

  cd "$WORK_DIR"
  if docker compose version >/dev/null 2>&1; then
    if ! LB_PORT="$LB_PORT" docker compose up --build -d; then
      echo "[WARN] Build padrão falhou; tentando novamente com DOCKER_BUILDKIT=0..."
      LB_PORT="$LB_PORT" DOCKER_BUILDKIT=0 COMPOSE_DOCKER_CLI_BUILD=0 docker compose up --build -d
    fi
  else
    LB_PORT="$LB_PORT" DOCKER_BUILDKIT=0 docker-compose up --build -d
  fi

  cat > "${LIVE_STATE_DIR}/state.env" <<EOF
LIVE_MODE=docker
WORK_DIR=${WORK_DIR}
LB_PORT=${LB_PORT}
LOOP_IMG=${LOOP_IMG}
EOF

  echo "[WAIT] Aguardando Load Balancer Nginx em http://127.0.0.1:${LB_PORT}/lb-health ..."
  for _ in $(seq 1 60); do
    if curl -fsS "http://127.0.0.1:${LB_PORT}/lb-health" >/dev/null 2>&1 \
      && curl -fsS "http://127.0.0.1:${LB_PORT}/actuator/health" >/dev/null 2>&1; then
      break
    fi
    sleep 2
  done

  echo ""
  echo "============================================================"
  echo "  ESTOQUEFÁCIL 2.0 INICIADO (MODO DOCKER + NGINX LB)"
  echo "============================================================"
  echo "  URL Principal : http://127.0.0.1:${LB_PORT}"
  echo "  Saúde LB      : http://127.0.0.1:${LB_PORT}/lb-health"
  echo "  Criar Gerente : cd \"${WORK_DIR}\" && sudo ./criar-gerente.sh --modo docker"
  echo "  Parar Tudo    : sudo bash \"${WORK_DIR}/scripts/stop-live-mint.sh\""
  echo "============================================================"
}

run_native_mode() {
  echo "=== Iniciando EstoqueFácil 2.0 (Modo Native + Nginx LB, sem Docker) ==="

  local jar_file=""
  jar_file="$(find "$WORK_DIR" "${WORK_DIR}/target" -maxdepth 1 -name "EstoqueFacil-*.jar" ! -name "*.original" 2>/dev/null | head -n1 || true)"

  if [ -n "$jar_file" ]; then
    apt_install_if_missing openjdk-21-jre-headless postgresql nginx curl
  else
    apt_install_if_missing openjdk-21-jdk-headless postgresql nginx curl
  fi

  # Evita conflito na porta 5432 com o serviço postgresql padrão do sistema
  systemctl stop postgresql 2>/dev/null || service postgresql stop 2>/dev/null || true

  local pg_bin
  pg_bin="$(find /usr/lib/postgresql -maxdepth 2 -type d -name bin 2>/dev/null | sort -V | tail -n1 || true)"
  if [ -z "$pg_bin" ] || [ ! -x "${pg_bin}/pg_ctl" ]; then
    echo "ERRO: Binários PostgreSQL não encontrados em /usr/lib/postgresql/*/bin." >&2
    exit 1
  fi

  local pgdata_dir="${PGDATA_ARG:-${LIVE_STATE_DIR}/pgdata}"
  local pg_sock_dir="/tmp/estoquefacil-pgsock-live"
  local log_dir="${LIVE_STATE_DIR}/logs"
  mkdir -p "$pgdata_dir" "$pg_sock_dir" "$log_dir" "${LIVE_STATE_DIR}/backups"
  chown -R "${RUN_USER}:${RUN_GROUP}" "$LIVE_STATE_DIR" "$pgdata_dir" "$pg_sock_dir"
  chmod 700 "$pgdata_dir" "$pg_sock_dir"

  local db_password_file="${pgdata_dir}/.estoquefacil-db-password"
  if [ -s "$db_password_file" ]; then
    DB_PASS="$(tr -d '\r\n' < "$db_password_file")"
  elif [ -n "$DB_PASS" ]; then
    :
  elif [ ! -f "${pgdata_dir}/PG_VERSION" ]; then
    DB_PASS="$(od -An -N32 -tx1 /dev/urandom | tr -d ' \n')"
  else
    echo "ERRO: Defina DB_PASSWORD para acessar o PostgreSQL existente sem arquivo de credenciais." >&2
    exit 1
  fi

  local jwt_secret_file="${pgdata_dir}/.estoquefacil-jwt-secret"
  if [ -z "$JWT_SECRET" ]; then
    if [ -s "$jwt_secret_file" ]; then
      JWT_SECRET="$(tr -d '\r\n' < "$jwt_secret_file")"
    else
      JWT_SECRET="$(od -An -N32 -tx1 /dev/urandom | tr -d ' \n')"
    fi
  fi

  if [ ! -f "${pgdata_dir}/PG_VERSION" ]; then
    echo "[PG] Inicializando PostgreSQL em ${pgdata_dir} (usuário ${RUN_USER})..."
    local pwfile="${LIVE_STATE_DIR}/.pgpass_init"
    printf '%s\n' "$DB_PASS" > "$pwfile"
    chown "${RUN_USER}:${RUN_GROUP}" "$pwfile"
    chmod 600 "$pwfile"
    su -s /bin/bash "$RUN_USER" -c "'${pg_bin}/initdb' -D '${pgdata_dir}' -U '${RUN_USER}' --auth=scram-sha-256 --pwfile='${pwfile}' --encoding=UTF8 --locale=C.UTF-8 >/dev/null"
    rm -f "$pwfile"

    cat >> "${pgdata_dir}/postgresql.conf" <<EOF
listen_addresses = '127.0.0.1'
port = 5432
unix_socket_directories = '${pg_sock_dir}'
shared_buffers = 64MB
work_mem = 4MB
max_connections = 60
synchronous_commit = on
EOF
    chown "${RUN_USER}:${RUN_GROUP}" "${pgdata_dir}/postgresql.conf"
  fi

  printf '%s\n' "$DB_PASS" > "$db_password_file"
  chown "${RUN_USER}:${RUN_GROUP}" "$db_password_file"
  chmod 600 "$db_password_file"

  printf '%s\n' "$JWT_SECRET" > "$jwt_secret_file"
  chown "${RUN_USER}:${RUN_GROUP}" "$jwt_secret_file"
  chmod 600 "$jwt_secret_file"

  if ! su -s /bin/bash "$RUN_USER" -c "'${pg_bin}/pg_ctl' -D '${pgdata_dir}' status >/dev/null 2>&1"; then
    echo "[PG] Subindo PostgreSQL local em 127.0.0.1:5432..."
    su -s /bin/bash "$RUN_USER" -c "'${pg_bin}/pg_ctl' -D '${pgdata_dir}' -l '${log_dir}/postgres.log' -o \"-k ${pg_sock_dir} -p 5432\" start"
  fi

  su -s /bin/bash "$RUN_USER" -c "export PGPASSWORD='${DB_PASS}'; '${pg_bin}/psql' -h 127.0.0.1 -p 5432 -U '${RUN_USER}' -d postgres -v ON_ERROR_STOP=1 -c \"DO \\\$\\\$ BEGIN IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = '${DB_USER}') THEN CREATE ROLE ${DB_USER} WITH LOGIN PASSWORD '${DB_PASS}'; END IF; END \\\$\\\$;\"" >/dev/null
  if ! su -s /bin/bash "$RUN_USER" -c "export PGPASSWORD='${DB_PASS}'; '${pg_bin}/psql' -h 127.0.0.1 -p 5432 -U '${RUN_USER}' -d postgres -tAc \"SELECT 1 FROM pg_database WHERE datname='${DB_NAME}'\"" | grep -q 1; then
    echo "[PG] Criando banco '${DB_NAME}'..."
    su -s /bin/bash "$RUN_USER" -c "export PGPASSWORD='${DB_PASS}'; '${pg_bin}/createdb' -h 127.0.0.1 -p 5432 -U '${RUN_USER}' -O '${DB_USER}' '${DB_NAME}'"
  fi

  if [ -z "$jar_file" ]; then
    echo "[BUILD] Compilando aplicação Spring Boot..."
    su -s /bin/bash "$RUN_USER" -c "cd '${WORK_DIR}' && chmod +x ./mvnw && ./mvnw --batch-mode --no-transfer-progress package -DskipTests"
    jar_file="$(find "${WORK_DIR}/target" -maxdepth 1 -name "EstoqueFacil-*.jar" ! -name "*.original" | head -n1)"
  fi
  echo "[APP] JAR selecionado: ${jar_file}"

  wait_backend_health() {
    local port="$1"
    local pid="$2"
    for _ in $(seq 1 60); do
      if ! kill -0 "$pid" 2>/dev/null; then
        echo "ERRO: Backend na porta ${port} encerrou inesperadamente. Verifique ${log_dir}/backend-${port}.log" >&2
        exit 1
      fi
      if curl -fsS "http://127.0.0.1:${port}/actuator/health" >/dev/null 2>&1; then
        return 0
      fi
      sleep 1.5
    done
    echo "ERRO: Timeout aguardando backend na porta ${port}." >&2
    exit 1
  }

  local common_props="--spring.docker.compose.enabled=false --DB_HOST=127.0.0.1 --DB_PORT=5432 --DB_NAME=${DB_NAME} --DB_USER=${DB_USER} --DB_PASSWORD=${DB_PASS} --DB_SSL_MODE=disable --CLUSTER_ENABLED=${CLUSTER_ENABLED:-false} --CLUSTER_QUORUM_ENABLED=${CLUSTER_QUORUM_ENABLED:-false} --JWT_SECRET=${JWT_SECRET} --CORS_ALLOWED_ORIGINS=*"

  echo "[APP] Iniciando backend-1 na porta 8081..."
  su -s /bin/bash "$RUN_USER" -c "nohup java -Xms128m -Xmx384m -XX:+UseSerialGC -jar '${jar_file}' --server.port=8081 --CLUSTER_NODE_NAME=NODE-01 --CLUSTER_SELF_URL=http://127.0.0.1:8081 ${common_props} > '${log_dir}/backend-8081.log' 2>&1 & echo \$! > '${LIVE_STATE_DIR}/backend-1.pid'"
  local pid1
  pid1="$(cat "${LIVE_STATE_DIR}/backend-1.pid")"
  wait_backend_health 8081 "$pid1"

  echo "[APP] Iniciando backend-2 na porta 8082..."
  su -s /bin/bash "$RUN_USER" -c "nohup java -Xms128m -Xmx384m -XX:+UseSerialGC -jar '${jar_file}' --server.port=8082 --CLUSTER_NODE_NAME=NODE-02 --CLUSTER_SELF_URL=http://127.0.0.1:8082 ${common_props} > '${log_dir}/backend-8082.log' 2>&1 & echo \$! > '${LIVE_STATE_DIR}/backend-2.pid'"
  local pid2
  pid2="$(cat "${LIVE_STATE_DIR}/backend-2.pid")"
  wait_backend_health 8082 "$pid2"

  echo "[WEB] Publicando Frontend separado em ${FE_WWW_DIR}..."
  mkdir -p "$FE_WWW_DIR"
  cp "${WORK_DIR}/frontend/index.html" \
     "${WORK_DIR}/frontend/styles.css" \
     "${WORK_DIR}/frontend/app.js" \
     "${WORK_DIR}/frontend/api-client.js" \
     "${WORK_DIR}/frontend/config.js" \
     "${FE_WWW_DIR}/"
  printf '{"nodes":[{"id":"NGINX-LB","url":"/"}],"healthIntervalMs":3000,"requestTimeoutMs":5000}\n' > "${FE_WWW_DIR}/config.json"
  chmod -R a+rX "$FE_WWW_DIR"

  echo "[LB] Configurando Nginx Load Balancer na porta ${LB_PORT}..."
  cat > "/etc/nginx/sites-available/${NGINX_SITE_NAME}" <<EOF
upstream backend_pool {
    least_conn;
    server 127.0.0.1:8081 max_fails=3 fail_timeout=15s;
    server 127.0.0.1:8082 max_fails=3 fail_timeout=15s;
    keepalive 32;
}

server {
    listen ${LB_PORT};
    server_name _;
    client_max_body_size 10m;

    root ${FE_WWW_DIR};
    index index.html;

    location = /lb-health {
        access_log off;
        default_type application/json;
        return 200 '{"status":"UP","service":"nginx-lb"}';
    }

    location /api/ {
        proxy_pass http://backend_pool;
        proxy_http_version 1.1;
        proxy_set_header Connection "";
        proxy_set_header Host \$http_host;
        proxy_set_header X-Real-IP \$remote_addr;
        proxy_set_header X-Forwarded-For \$proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto \$scheme;
        proxy_set_header X-Forwarded-Host \$http_host;

        proxy_connect_timeout 3s;
        proxy_send_timeout 15s;
        proxy_read_timeout 30s;

        proxy_next_upstream error timeout invalid_header http_502 http_503 http_504;
        proxy_next_upstream_tries 3;

        add_header X-Upstream-Addr \$upstream_addr always;
    }

    location /actuator/ {
        proxy_pass http://backend_pool;
        proxy_http_version 1.1;
        proxy_set_header Connection "";
        proxy_set_header Host \$http_host;
        proxy_set_header X-Real-IP \$remote_addr;
        proxy_set_header X-Forwarded-For \$proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto \$scheme;
        proxy_set_header X-Forwarded-Host \$http_host;

        proxy_connect_timeout 3s;
        proxy_send_timeout 15s;
        proxy_read_timeout 30s;

        proxy_next_upstream error timeout invalid_header http_502 http_503 http_504;
        proxy_next_upstream_tries 3;

        add_header X-Upstream-Addr \$upstream_addr always;
    }

    location /internal/ {
        proxy_pass http://backend_pool;
        proxy_http_version 1.1;
        proxy_set_header Connection "";
        proxy_set_header Host \$http_host;
        proxy_set_header X-Real-IP \$remote_addr;
        proxy_set_header X-Forwarded-For \$proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto \$scheme;
        proxy_set_header X-Forwarded-Host \$http_host;

        proxy_connect_timeout 3s;
        proxy_send_timeout 15s;
        proxy_read_timeout 30s;

        proxy_next_upstream error timeout invalid_header http_502 http_503 http_504;
        proxy_next_upstream_tries 3;

        add_header X-Upstream-Addr \$upstream_addr always;
    }

    location = /config.js {
        add_header Cache-Control "no-store, no-cache, must-revalidate";
        try_files \$uri =404;
    }

    location = /config.json {
        add_header Cache-Control "no-store, no-cache, must-revalidate";
        try_files \$uri =404;
    }

    location / {
        try_files \$uri \$uri/ /index.html;
    }
}
EOF

  rm -f /etc/nginx/sites-enabled/default
  ln -sf "/etc/nginx/sites-available/${NGINX_SITE_NAME}" "/etc/nginx/sites-enabled/${NGINX_SITE_NAME}"
  nginx -t
  systemctl restart nginx 2>/dev/null || service nginx restart

  cat > "${LIVE_STATE_DIR}/state.env" <<EOF
LIVE_MODE=native
WORK_DIR=${WORK_DIR}
RUN_USER=${RUN_USER}
PG_BIN=${pg_bin}
PGDATA_DIR=${pgdata_dir}
LB_PORT=${LB_PORT}
JAR_FILE=${jar_file}
EOF

  curl -fsS "http://127.0.0.1:${LB_PORT}/lb-health" >/dev/null
  curl -fsS "http://127.0.0.1:${LB_PORT}/actuator/health" >/dev/null
  curl -fsS "http://127.0.0.1:${LB_PORT}/config.json" >/dev/null

  echo ""
  echo "============================================================"
  echo "  ESTOQUEFÁCIL 2.0 INICIADO (MODO NATIVE + NGINX LB)"
  echo "============================================================"
  echo "  URL Principal : http://127.0.0.1:${LB_PORT}"
  echo "  Backend 1 / 2 : 127.0.0.1:8081 e 127.0.0.1:8082"
  echo "  Frontend      : ${FE_WWW_DIR}"
  echo "  PostgreSQL    : ${pgdata_dir} (porta 5432)"
  echo "  Logs          : ${log_dir}"
  echo "  Criar Gerente :"
  echo "    cd \"${WORK_DIR}\" && DB_HOST=127.0.0.1 DB_PORT=5432 DB_NAME=${DB_NAME} DB_USER=${DB_USER} DB_PASSWORD=${DB_PASS} DB_SSL_MODE=disable ./criar-gerente.sh --modo local"
  echo "  Parar Tudo    : sudo bash \"${WORK_DIR}/scripts/stop-live-mint.sh\""
  echo "============================================================"
}

if [ "$MODE" = "docker" ]; then
  run_docker_mode
else
  run_native_mode
fi
