#!/usr/bin/env bash
set -euo pipefail

# Cria o gerente inicial do EstoqueFacil em ambientes Linux (AWS EC2 / Docker / Local)
# sem precisar armazenar credenciais do gerente no arquivo .env.
#
# Uso:
#   ./criar-gerente.sh
#   ./criar-gerente.sh --permitir-outro-gerente
#   ./criar-gerente.sh --compose-file docker-compose.aws.yml

PERMITIR_MULTIPLOS="false"
MODO="auto"
SERVICE_APP=""
COMPOSE_FILE=""

while [[ $# -gt 0 ]]; do
  case "$1" in
    --permitir-outro-gerente)
      PERMITIR_MULTIPLOS="true"
      shift
      ;;
    --modo)
      MODO="${2:-auto}"
      shift 2
      ;;
    --service)
      SERVICE_APP="${2:-app}"
      shift 2
      ;;
    --compose-file|-f)
      COMPOSE_FILE="${2:-}"
      shift 2
      ;;
    -h|--help)
      echo "Uso: ./criar-gerente.sh [--permitir-outro-gerente] [--modo auto|docker|local] [--compose-file arquivo.yml] [--service backend-1|app-1|app]"
      exit 0
      ;;
    *)
      echo "Parâmetro desconhecido: $1" >&2
      exit 1
      ;;
  esac
done

read_required() {
  local prompt="$1"
  local value=""
  while true; do
    read -r -p "$prompt: " value
    if [[ -n "${value// /}" ]]; then
      printf '%s' "$value"
      return 0
    fi
    echo "Este campo é obrigatório. Tente novamente." >&2
  done
}

read_confirmed_password() {
  local pass1=""
  local pass2=""
  while true; do
    echo "Regras da senha: 8 a 14 caracteres, com letra maiúscula, minúscula, número e símbolo (#?!@\$%^&*-)." >&2
    read -r -s -p "Senha do gerente: " pass1
    echo "" >&2
    read -r -s -p "Confirme a senha: " pass2
    echo "" >&2

    if [[ -z "$pass1" ]]; then
      echo "A senha não pode ficar vazia." >&2
      continue
    fi
    if [[ "$pass1" != "$pass2" ]]; then
      echo "As senhas não conferem. Tente novamente." >&2
      continue
    fi
    printf '%s' "$pass1"
    return 0
  done
}

detect_compose_and_service() {
  local files=""
  if [[ -n "$COMPOSE_FILE" ]]; then
    files="$COMPOSE_FILE"
  else
    files="docker-compose.aws-cluster.yml docker-compose.aws.yml docker-compose.cluster-test.yml docker-compose.yml"
  fi

  local candidates=""
  if [[ -n "$SERVICE_APP" ]]; then
    candidates="$SERVICE_APP"
  else
    candidates="backend-1 app-1 app"
  fi

  for f in $files; do
    [[ -f "$f" ]] || continue
    local running
    running="$(docker compose -f "$f" ps --status running --services 2>/dev/null || true)"
    for svc in $candidates; do
      if printf '%s\n' "$running" | grep -qx "$svc"; then
        SELECTED_COMPOSE="$f"
        SERVICE_APP="$svc"
        return 0
      fi
    done
  done
  return 1
}

echo ""
echo "====================================================="
echo "   Estoque Fácil - Criação do Gerente Inicial        "
echo "====================================================="
echo ""

NOME="$(read_required "Nome completo do gerente")"
CPF="$(read_required "CPF (somente números ou 000.000.000-00)")"
EMAIL="$(read_required "E-mail corporativo")"
SENHA="$(read_confirmed_password)"
TELEFONE="$(read_required "Telefone / Celular (11 dígitos com DDD)")"
read -r -p "Tipo de telefone [Enter para CELULAR]: " TIPO_TELEFONE
TIPO_TELEFONE="${TIPO_TELEFONE:-CELULAR}"

echo ""
echo "--- Endereço do Gerente ---"
CEP="$(read_required "CEP (8 dígitos ou 00000-000)")"
RUA="$(read_required "Rua")"
read -r -p "Número (opcional): " NUMERO
BAIRRO="$(read_required "Bairro")"
CIDADE="$(read_required "Cidade")"
ESTADO="$(read_required "Estado (UF, ex.: PE)")"
ESTADO="${ESTADO^^}"

USAR_DOCKER="false"
SELECTED_COMPOSE=""

if [[ "$MODO" == "docker" ]]; then
  USAR_DOCKER="true"
  if ! detect_compose_and_service; then
    SELECTED_COMPOSE="${COMPOSE_FILE:-docker-compose.yml}"
    SERVICE_APP="${SERVICE_APP:-backend-1}"
  fi
elif [[ "$MODO" == "auto" ]] && command -v docker >/dev/null 2>&1; then
  if detect_compose_and_service; then
    USAR_DOCKER="true"
  fi
fi

echo ""
if [[ "$USAR_DOCKER" == "true" ]]; then
  echo "Executando criação do gerente no container Docker ('$SERVICE_APP' via $SELECTED_COMPOSE)..."
  docker compose -f "$SELECTED_COMPOSE" exec -T \
    -e "MANAGER_NAME=$NOME" \
    -e "MANAGER_CPF=$CPF" \
    -e "MANAGER_EMAIL=$EMAIL" \
    -e "MANAGER_PASSWORD=$SENHA" \
    -e "MANAGER_PHONE=$TELEFONE" \
    -e "MANAGER_PHONE_TYPE=$TIPO_TELEFONE" \
    -e "MANAGER_CEP=$CEP" \
    -e "MANAGER_STREET=$RUA" \
    -e "MANAGER_NUMBER=$NUMERO" \
    -e "MANAGER_NEIGHBORHOOD=$BAIRRO" \
    -e "MANAGER_CITY=$CIDADE" \
    -e "MANAGER_STATE=$ESTADO" \
    -e "MANAGER_ALLOW_MULTIPLE=$PERMITIR_MULTIPLOS" \
    "$SERVICE_APP" \
    java -Xmx256m -jar /app/app.jar \
    --spring.main.web-application-type=none \
    --spring.docker.compose.enabled=false \
    --cluster.enabled=false \
    --app.cli.create-manager=true
else
  echo "Executando criação do gerente em modo local..."
  JAR_PATH="$(find target -maxdepth 1 -type f -name '*.jar' ! -name '*.original' 2>/dev/null | head -n 1 || true)"

  export MANAGER_NAME="$NOME"
  export MANAGER_CPF="$CPF"
  export MANAGER_EMAIL="$EMAIL"
  export MANAGER_PASSWORD="$SENHA"
  export MANAGER_PHONE="$TELEFONE"
  export MANAGER_PHONE_TYPE="$TIPO_TELEFONE"
  export MANAGER_CEP="$CEP"
  export MANAGER_STREET="$RUA"
  export MANAGER_NUMBER="$NUMERO"
  export MANAGER_NEIGHBORHOOD="$BAIRRO"
  export MANAGER_CITY="$CIDADE"
  export MANAGER_STATE="$ESTADO"
  export MANAGER_ALLOW_MULTIPLE="$PERMITIR_MULTIPLOS"

  cleanup() {
    unset MANAGER_NAME MANAGER_CPF MANAGER_EMAIL MANAGER_PASSWORD \
          MANAGER_PHONE MANAGER_PHONE_TYPE MANAGER_CEP MANAGER_STREET \
          MANAGER_NUMBER MANAGER_NEIGHBORHOOD MANAGER_CITY MANAGER_STATE \
          MANAGER_ALLOW_MULTIPLE
  }
  trap cleanup EXIT

  if [[ -n "$JAR_PATH" ]]; then
    java -Xmx256m -jar "$JAR_PATH" \
      --spring.main.web-application-type=none \
      --spring.docker.compose.enabled=false \
      --cluster.enabled=false \
      --app.cli.create-manager=true
  elif [[ -x "./mvnw" ]]; then
    ./mvnw spring-boot:run \
      -Dspring-boot.run.arguments="--spring.main.web-application-type=none --spring.docker.compose.enabled=false --cluster.enabled=false --app.cli.create-manager=true"
  else
    echo "Nenhum JAR ou ./mvnw encontrado. Compile o projeto com './mvnw clean package -DskipTests' primeiro." >&2
    exit 1
  fi
fi

echo ""
echo "Pronto! Faça login com o CPF e a senha cadastrados e acesse 'Gerenciar Setores' para criar os setores do sistema."
