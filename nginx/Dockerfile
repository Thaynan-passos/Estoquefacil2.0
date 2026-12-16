FROM nginx:1.27-alpine

COPY nginx.conf /etc/nginx/nginx.conf
COPY 30-lb-upstreams.sh /docker-entrypoint.d/30-lb-upstreams.sh

RUN sed -i 's/\r$//' /docker-entrypoint.d/30-lb-upstreams.sh && chmod +x /docker-entrypoint.d/30-lb-upstreams.sh

EXPOSE 80

HEALTHCHECK --interval=10s --timeout=3s --retries=3 CMD wget -qO- http://127.0.0.1/lb-health >/dev/null 2>&1 || exit 1
