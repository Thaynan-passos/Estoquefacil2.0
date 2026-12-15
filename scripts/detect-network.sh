#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"

echo "=== Detecção de Interfaces de Rede LAN ==="
if ! command -v ip >/dev/null 2>&1; then
  echo "Comando 'ip' não disponível. Verifique com 'ifconfig' ou 'hostname -I'." >&2
  exit 1
fi

IFACE=$(ip route get 192.0.2.1 2>/dev/null | awk '{for(i=1;i<=NF;i++) if($i=="dev") print $(i+1)}' | head -n1 || true)
if [ -z "$IFACE" ]; then
  IFACE=$(ip -o link show up | awk -F': ' '$2 != "lo" {print $2; exit}')
fi

IPV4=$(ip -4 -o addr show dev "$IFACE" 2>/dev/null | awk '{print $4}' | head -n1 || true)
IP_ONLY="${IPV4%%/*}"
GATEWAY=$(ip route show default 2>/dev/null | awk '/default/ {print $3; exit}' || true)

echo "Interface principal : ${IFACE:-não detectada}"
echo "IPv4 / CIDR         : ${IPV4:-não detectado}"
echo "IP local            : ${IP_ONLY:-não detectado}"
echo "Gateway padrão      : ${GATEWAY:-não detectado}"
echo "Modo                : $(nmcli -t -f ipv4.method dev show "$IFACE" 2>/dev/null | cut -d: -f2 || echo "desconhecido (DHCP/Estático)")"
