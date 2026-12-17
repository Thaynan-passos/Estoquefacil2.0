#!/usr/bin/env bash
set -euo pipefail

# Gera pacote autocontido para Linux (PC bloqueado, Live USB ou Persistent USB).
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"

OUT_DIR="${ROOT_DIR}/portable-dist"
PGSQL_DIR=""

while [ "$#" -gt 0 ]; do
  case "$1" in
    --pgsql-dir)
      PGSQL_DIR="${2:-}"
      shift 2
      ;;
    -h|--help)
      echo "Uso: ./scripts/build-portable-bundle.sh [diretorio-destino] [--pgsql-dir /caminho/pgsql]"
      exit 0
      ;;
    *)
      OUT_DIR="$1"
      shift
      ;;
  esac
done

echo "=== Empacotando EstoqueFácil Portátil em ${OUT_DIR} ==="
rm -rf "$OUT_DIR"
mkdir -p "${OUT_DIR}/frontend" "${OUT_DIR}/scripts" "${OUT_DIR}/config" "${OUT_DIR}/runtime" "${OUT_DIR}/backups"

JAR_FILE=$(find "${ROOT_DIR}/target" -maxdepth 1 -name "EstoqueFacil-*.jar" ! -name "*.original" 2>/dev/null | head -n1 || true)
if [ -z "$JAR_FILE" ]; then
  echo "Compilando JAR executável..."
  (cd "$ROOT_DIR" && ./mvnw clean package -DskipTests)
  JAR_FILE=$(find "${ROOT_DIR}/target" -maxdepth 1 -name "EstoqueFacil-*.jar" ! -name "*.original" | head -n1)
fi

cp "$JAR_FILE" "${OUT_DIR}/"
cp -r "${ROOT_DIR}/frontend/"* "${OUT_DIR}/frontend/"
cp -r "${ROOT_DIR}/scripts/"* "${OUT_DIR}/scripts/"
cp -r "${ROOT_DIR}/config/"* "${OUT_DIR}/config/"
if [ -d "${ROOT_DIR}/portable" ]; then
  cp "${ROOT_DIR}/portable/"*.sh "${OUT_DIR}/" 2>/dev/null || true
fi
chmod +x "${OUT_DIR}/scripts/"*.sh "${OUT_DIR}/frontend/serve.sh" "${OUT_DIR}/"*.sh 2>/dev/null || true

# Opcional: gerar JRE 21 reduzido via jlink caso JDK esteja disponível no ambiente de build
if command -v jlink >/dev/null 2>&1; then
  echo "Gerando runtime Java portátil com jlink (incluindo jdk.httpserver)..."
  jlink \
    --add-modules java.base,java.compiler,java.desktop,java.instrument,java.logging,java.management,java.naming,java.net.http,java.rmi,java.scripting,java.security.jgss,java.sql,java.xml,jdk.crypto.ec,jdk.httpserver,jdk.management,jdk.unsupported \
    --strip-debug --no-man-pages --no-header-files --compress=zip-6 \
    --output "${OUT_DIR}/runtime/jre21" || echo "AVISO: jlink falhou; copie um JRE 21 Linux x64 manualmente para runtime/jre21."
fi

if [ -n "$PGSQL_DIR" ] && [ -d "$PGSQL_DIR" ]; then
  echo "Copiando PostgreSQL portátil de ${PGSQL_DIR}..."
  mkdir -p "${OUT_DIR}/runtime/pgsql"
  cp -r "${PGSQL_DIR}/"* "${OUT_DIR}/runtime/pgsql/"
fi

echo "Pacote portátil criado com sucesso em ${OUT_DIR}."
echo "Em qualquer Linux bloqueado (sem root/Docker): bash iniciar-portatil.sh"
