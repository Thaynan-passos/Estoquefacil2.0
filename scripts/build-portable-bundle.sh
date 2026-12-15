#!/usr/bin/env bash
set -euo pipefail

# Gera pacote autocontido para Linux Mint Live USB ou Persistent USB (e SSD externo).
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
OUT_DIR="${1:-${ROOT_DIR}/portable-dist}"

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
chmod +x "${OUT_DIR}/scripts/"*.sh "${OUT_DIR}/frontend/serve.sh"

# Opcional: gerar JRE 21 reduzido via jlink caso JDK esteja disponível no ambiente de build
if command -v jlink >/dev/null 2>&1; then
  echo "Gerando runtime Java portátil com jlink..."
  jlink \
    --add-modules java.base,java.compiler,java.desktop,java.instrument,java.logging,java.management,java.naming,java.net.http,java.rmi,java.scripting,java.security.jgss,java.sql,java.xml,jdk.crypto.ec,jdk.management,jdk.unsupported \
    --strip-debug --no-man-pages --no-header-files --compress=zip-6 \
    --output "${OUT_DIR}/runtime/jre21" || echo "AVISO: jlink falhou; copie um JRE 21 Linux x64 manualmente para runtime/jre21."
fi

echo "Pacote portátil criado com sucesso em ${OUT_DIR}."
