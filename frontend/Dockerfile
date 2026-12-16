FROM nginx:1.27-alpine

COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY 40-frontend-config.sh /docker-entrypoint.d/40-frontend-config.sh
COPY index.html styles.css app.js api-client.js config.js /usr/share/nginx/html/

RUN sed -i 's/\r$//' /docker-entrypoint.d/40-frontend-config.sh && chmod +x /docker-entrypoint.d/40-frontend-config.sh

EXPOSE 80

HEALTHCHECK --interval=10s --timeout=3s --retries=3 CMD wget -qO- http://127.0.0.1/ >/dev/null 2>&1 || exit 1
