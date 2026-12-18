#!/bin/sh
set -eu

VIP_ADDRESS="${VIP_ADDRESS:-}"
if [ -z "$VIP_ADDRESS" ]; then
  echo "ERRO: Defina VIP_ADDRESS (ex.: 192.168.0.100/24) no .env para subir o IP Virtual." >&2
  exit 1
fi

VIP_INTERFACE="${VIP_INTERFACE:-auto}"
if [ "$VIP_INTERFACE" = "auto" ] || [ -z "$VIP_INTERFACE" ]; then
  VIP_INTERFACE="$(ip route show default 2>/dev/null | awk '{for(i=1;i<=NF;i++) if($i=="dev"){print $(i+1); exit}}' || true)"
fi
if [ -z "$VIP_INTERFACE" ]; then
  echo "ERRO: Não foi possível detectar a interface de rede padrão; defina VIP_INTERFACE." >&2
  exit 1
fi

VIP_ROUTER_ID="${VIP_ROUTER_ID:-51}"
VIP_PASSWORD="${VIP_PASSWORD:-efvip123}"
CLUSTER_NODE_ID="${CLUSTER_NODE_ID:-1}"
VIP_STATE="${VIP_STATE:-BACKUP}"
VIP_CHECK_URL="${VIP_CHECK_URL:-http://127.0.0.1:8080/lb-health}"
VIP_UNICAST_SRC_IP="${VIP_UNICAST_SRC_IP:-}"
VIP_UNICAST_PEERS="${VIP_UNICAST_PEERS:-}"

if [ -z "${VIP_PRIORITY:-}" ]; then
  VIP_PRIORITY=$((201 - CLUSTER_NODE_ID))
  if [ "$VIP_PRIORITY" -lt 1 ]; then VIP_PRIORITY=1; fi
  if [ "$VIP_PRIORITY" -gt 254 ]; then VIP_PRIORITY=254; fi
fi

unicast_block=""
if [ -n "$VIP_UNICAST_PEERS" ]; then
  if [ -n "$VIP_UNICAST_SRC_IP" ]; then
    unicast_block="${unicast_block}    unicast_src_ip ${VIP_UNICAST_SRC_IP}
"
  fi
  unicast_block="${unicast_block}    unicast_peer {
"
  old_ifs="$IFS"
  IFS=','
  for p in $VIP_UNICAST_PEERS; do
    IFS="$old_ifs"
    p="$(printf '%s' "$p" | tr -d ' \t\r\n')"
    [ -z "$p" ] && continue
    unicast_block="${unicast_block}        ${p}
"
  done
  IFS="$old_ifs"
  unicast_block="${unicast_block}    }
"
fi

mkdir -p /etc/keepalived
cat > /etc/keepalived/keepalived.conf <<EOF
global_defs {
    router_id ESTOQUEFACIL_NODE_${CLUSTER_NODE_ID}
    enable_script_security
    script_user root
}

vrrp_script chk_nginx_lb {
    script "/usr/bin/curl -fsS --max-time 2 ${VIP_CHECK_URL} >/dev/null"
    interval 2
    fall 2
    rise 2
    weight -50
}

vrrp_instance VI_ESTOQUEFACIL {
    state ${VIP_STATE}
    interface ${VIP_INTERFACE}
    virtual_router_id ${VIP_ROUTER_ID}
    priority ${VIP_PRIORITY}
    advert_int 1
    nopreempt
${unicast_block}    authentication {
        auth_type PASS
        auth_pass ${VIP_PASSWORD}
    }
    virtual_ipaddress {
        ${VIP_ADDRESS}
    }
    track_script {
        chk_nginx_lb
    }
}
EOF

echo "[VIP] Iniciando Keepalived VRRP: VIP=${VIP_ADDRESS} iface=${VIP_INTERFACE} state=${VIP_STATE} priority=${VIP_PRIORITY}"
exec keepalived --dont-fork --log-console --vrrp
