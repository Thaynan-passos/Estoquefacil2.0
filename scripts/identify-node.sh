#!/usr/bin/env bash
set -euo pipefail

echo "=== Identificação do Nó e Hardware ==="
echo "Hostname      : $(hostname 2>/dev/null || uname -n)"
echo "Kernel / SO   : $(uname -srm)"
echo "Usuário atual : $(id -un) (UID=$(id -u))"
echo "Privilégios   : $([ "$(id -u)" -eq 0 ] && echo "root" || echo "usuário comum (sem root)")"

if [ -r /proc/cpuinfo ]; then
  CPUS=$(grep -c '^processor' /proc/cpuinfo || echo "?")
  MODEL=$(grep -m1 'model name' /proc/cpuinfo | cut -d: -f2- | xargs || echo "N/D")
  echo "CPU           : ${CPUS} núcleo(s) - ${MODEL}"
fi

if command -v free >/dev/null 2>&1; then
  echo "Memória RAM   :"
  free -m | awk 'NR==1 || NR==2 {print "  " $0}'
fi

echo "Armazenamento :"
df -h . | awk 'NR==1 || NR==2 {print "  " $0}'

if command -v ip >/dev/null 2>&1; then
  echo "Interfaces LAN:"
  ip -brief addr show | grep -v '^lo ' || true
fi

if [ -f .env.properties ]; then
  NODE_ID=$(grep -E '^CLUSTER_NODE_ID=' .env.properties | cut -d= -f2- || true)
  NODE_NAME=$(grep -E '^CLUSTER_NODE_NAME=' .env.properties | cut -d= -f2- || true)
  echo "Configuração  : NODE_ID=${NODE_ID:-não definido} (${NODE_NAME:-sem nome})"
fi
