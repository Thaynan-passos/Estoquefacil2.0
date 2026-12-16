#!/bin/sh
set -eu

[ -w /usr/share/nginx/html ] || exit 0

if [ -n "${FRONTEND_NODES_JSON:-}" ]; then
  printf '{"nodes":%s,"healthIntervalMs":%s,"requestTimeoutMs":%s}\n' \
    "${FRONTEND_NODES_JSON}" \
    "${FRONTEND_HEALTH_INTERVAL_MS:-3000}" \
    "${FRONTEND_REQUEST_TIMEOUT_MS:-5000}" \
    > /usr/share/nginx/html/config.json
  exit 0
fi

if [ -n "${FRONTEND_NODES:-}" ]; then
  nodes_json=""
  idx=1
  old_ifs="$IFS"
  IFS=','
  for entry in $FRONTEND_NODES; do
    IFS="$old_ifs"
    entry="$(printf '%s' "$entry" | tr -d ' \t\r\n')"
    [ -z "$entry" ] && continue
    case "$entry" in
      *=*)
        node_id="${entry%%=*}"
        node_url="${entry#*=}"
        ;;
      *)
        node_id="NODE-0${idx}"
        node_url="$entry"
        ;;
    esac
    item=$(printf '{"id":"%s","url":"%s"}' "$node_id" "$node_url")
    if [ -n "$nodes_json" ]; then
      nodes_json="${nodes_json},${item}"
    else
      nodes_json="$item"
    fi
    idx=$((idx + 1))
  done
  IFS="$old_ifs"

  if [ -n "$nodes_json" ]; then
    printf '{"nodes":[%s],"healthIntervalMs":%s,"requestTimeoutMs":%s}\n' \
      "$nodes_json" \
      "${FRONTEND_HEALTH_INTERVAL_MS:-3000}" \
      "${FRONTEND_REQUEST_TIMEOUT_MS:-5000}" \
      > /usr/share/nginx/html/config.json
    exit 0
  fi
fi

printf '{"nodes":[{"id":"NGINX-LB","url":"/"}],"healthIntervalMs":%s,"requestTimeoutMs":%s}\n' \
  "${FRONTEND_HEALTH_INTERVAL_MS:-3000}" \
  "${FRONTEND_REQUEST_TIMEOUT_MS:-5000}" \
  > /usr/share/nginx/html/config.json
