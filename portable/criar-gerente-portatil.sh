#!/usr/bin/env bash
set -euo pipefail

ENV_FILE="/tmp/estoquefacil-portable/run/portable.env"
if [ ! -f "$ENV_FILE" ]; then
  echo "ERRO: Ambiente portátil não iniciado. Execute iniciar-portatil.sh primeiro." >&2
  exit 1
fi

# shellcheck disable=SC1090
source "$ENV_FILE"

read_required() {
  local prompt="$1"
  local value=""
  while true; do
    read -r -p "$prompt: " value
    if [ -n "${value// /}" ]; then
      printf '%s' "$value"
      return 0
    fi
    echo "Este campo é obrigatório." >&2
  done
}

echo ""
echo "====================================================="
echo "   EstoqueFácil - Criação do Gerente (Modo Portátil)"
echo "====================================================="
echo ""

export MANAGER_NAME="$(read_required "Nome completo do gerente")"
export MANAGER_CPF="$(read_required "CPF (somente números ou 000.000.000-00)")"
export MANAGER_EMAIL="$(read_required "E-mail corporativo")"
echo "Regras da senha: 8 a 14 caracteres, com maiúscula, minúscula, número e símbolo (#?!@\$%^&*-)."
read -r -s -p "Senha do gerente: " MANAGER_PASSWORD
echo ""
export MANAGER_PASSWORD
export MANAGER_PHONE="$(read_required "Telefone / Celular (11 dígitos com DDD)")"
read -r -p "Tipo de telefone [Enter para CELULAR]: " MANAGER_PHONE_TYPE
export MANAGER_PHONE_TYPE="${MANAGER_PHONE_TYPE:-CELULAR}"

echo ""
echo "--- Endereço do Gerente ---"
export MANAGER_CEP="$(read_required "CEP (8 dígitos ou 00000-000)")"
export MANAGER_STREET="$(read_required "Rua")"
read -r -p "Número (opcional): " MANAGER_NUMBER
export MANAGER_NUMBER
export MANAGER_NEIGHBORHOOD="$(read_required "Bairro")"
export MANAGER_CITY="$(read_required "Cidade")"
MANAGER_STATE="$(read_required "Estado (UF, ex.: PE)")"
export MANAGER_STATE="${MANAGER_STATE^^}"
export MANAGER_ALLOW_MULTIPLE="false"

if [ "${APP_MODE}" = "jar" ]; then
  APP_ARGS=(-jar "$APP_JAR")
else
  APP_ARGS=(-cp "$APP_CP" com.EstoqueFacil.EstoqueFacil.EstoqueFacilApplication)
fi

"$JAVA_BIN" -Xms64m -Xmx192m "${APP_ARGS[@]}" \
  --spring.main.web-application-type=none \
  --spring.docker.compose.enabled=false \
  --cluster.enabled=false \
  --app.cli.create-manager=true \
  --DB_HOST=127.0.0.1 \
  --DB_PORT="$DB_PORT" \
  --DB_NAME="$DB_NAME" \
  --DB_USER="$DB_USER" \
  --DB_PASSWORD="$DB_PASS" \
  --DB_SSL_MODE=disable

echo ""
echo "Pronto! Acesse http://127.0.0.1:${LB_PORT} e faça login com o CPF e a senha cadastrados."
