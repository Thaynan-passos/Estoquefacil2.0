#!/bin/sh
set -eu

LB_BACKEND_SERVERS="${LB_BACKEND_SERVERS:-backend-1:8080,backend-2:8080}"
LB_FRONTEND_SERVER="${LB_FRONTEND_SERVER:-frontend:80}"
LB_ALGORITHM="${LB_ALGORITHM:-least_conn}"
LB_MAX_FAILS="${LB_MAX_FAILS:-3}"
LB_FAIL_TIMEOUT="${LB_FAIL_TIMEOUT:-15s}"
LB_NEXT_UPSTREAM_TRIES="${LB_NEXT_UPSTREAM_TRIES:-0}"

algo_line=""
case "$LB_ALGORITHM" in
  least_conn|ip_hash)
    algo_line="    ${LB_ALGORITHM};"
    ;;
  round_robin|"")
    algo_line=""
    ;;
  *)
    echo "AVISO: LB_ALGORITHM desconhecido '$LB_ALGORITHM'; usando least_conn." >&2
    algo_line="    least_conn;"
    ;;
esac

upstream_servers=""
old_ifs="$IFS"
IFS=','
for srv in $LB_BACKEND_SERVERS; do
  IFS="$old_ifs"
  srv="$(printf '%s' "$srv" | tr -d ' \t\r\n')"
  [ -z "$srv" ] && continue
  upstream_servers="${upstream_servers}    server ${srv} max_fails=${LB_MAX_FAILS} fail_timeout=${LB_FAIL_TIMEOUT};
"
done
IFS="$old_ifs"

if [ -z "$upstream_servers" ]; then
  echo "ERRO: Nenhum servidor configurado em LB_BACKEND_SERVERS." >&2
  exit 1
fi

{
  printf 'upstream backend_pool {\n'
  if [ -n "$algo_line" ]; then
    printf '%s\n' "$algo_line"
  fi
  printf '%s' "$upstream_servers"
  printf '    keepalive 32;\n'
  printf '}\n\n'

  printf 'upstream frontend_pool {\n'
  printf '    server %s max_fails=3 fail_timeout=10s;\n' "$LB_FRONTEND_SERVER"
  printf '    keepalive 16;\n'
  printf '}\n\n'

  sed "s/__NEXT_TRIES__/${LB_NEXT_UPSTREAM_TRIES}/g" <<'EOF'
server {
    listen 80;
    server_name _;
    client_max_body_size 10m;

    location = /lb-health {
        access_log off;
        default_type application/json;
        return 200 '{"status":"UP","service":"nginx-lb"}';
    }

    location /api/ {
        proxy_pass http://backend_pool;
        proxy_http_version 1.1;
        proxy_set_header Connection "";
        proxy_set_header Host $http_host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;
        proxy_set_header X-Forwarded-Host $http_host;

        proxy_connect_timeout 3s;
        proxy_send_timeout 15s;
        proxy_read_timeout 30s;

        proxy_next_upstream error timeout invalid_header http_502 http_503 http_504;
        proxy_next_upstream_tries __NEXT_TRIES__;

        add_header X-Upstream-Addr $upstream_addr always;
    }

    location /actuator/ {
        proxy_pass http://backend_pool;
        proxy_http_version 1.1;
        proxy_set_header Connection "";
        proxy_set_header Host $http_host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;
        proxy_set_header X-Forwarded-Host $http_host;

        proxy_connect_timeout 3s;
        proxy_send_timeout 15s;
        proxy_read_timeout 30s;

        proxy_next_upstream error timeout invalid_header http_502 http_503 http_504;
        proxy_next_upstream_tries __NEXT_TRIES__;

        add_header X-Upstream-Addr $upstream_addr always;
    }

    location /internal/ {
        proxy_pass http://backend_pool;
        proxy_http_version 1.1;
        proxy_set_header Connection "";
        proxy_set_header Host $http_host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;
        proxy_set_header X-Forwarded-Host $http_host;

        proxy_connect_timeout 3s;
        proxy_send_timeout 15s;
        proxy_read_timeout 30s;

        proxy_next_upstream error timeout invalid_header http_502 http_503 http_504;
        proxy_next_upstream_tries __NEXT_TRIES__;

        add_header X-Upstream-Addr $upstream_addr always;
    }

    location / {
        proxy_pass http://frontend_pool;
        proxy_http_version 1.1;
        proxy_set_header Connection "";
        proxy_set_header Host $http_host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;
        proxy_set_header X-Forwarded-Host $http_host;
    }
}
EOF
} > /etc/nginx/conf.d/default.conf
