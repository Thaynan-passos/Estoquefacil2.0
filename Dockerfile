FROM maven:3.9.9-eclipse-temurin-21 AS builder

WORKDIR /app

COPY certs/ /tmp/certs/
RUN set -e; \
    encontrou=0; \
    for cert in /tmp/certs/*.crt /tmp/certs/*.pem; do \
        if [ -f "$cert" ]; then \
            nome="$(basename "$cert")"; \
            cp "$cert" "/usr/local/share/ca-certificates/${nome%.*}.crt"; \
            keytool -importcert -noprompt -trustcacerts \
                -cacerts -storepass changeit \
                -alias "custom-ca-${nome%.*}" \
                -file "$cert"; \
            encontrou=1; \
        fi; \
    done; \
    if [ "$encontrou" -eq 1 ]; then update-ca-certificates; fi; \
    rm -rf /tmp/certs

COPY pom.xml .
RUN mvn --batch-mode --no-transfer-progress \
    -Dmaven.wagon.http.retryHandler.count=5 \
    -Dmaven.wagon.http.retryHandler.requestSentEnabled=true \
    dependency:go-offline || true

COPY src ./src

RUN set -e; \
    tentativas=0; \
    until mvn --batch-mode --no-transfer-progress \
        -Dmaven.wagon.http.retryHandler.count=5 \
        -Dmaven.wagon.http.retryHandler.requestSentEnabled=true \
        package -DskipTests; do \
        tentativas=$((tentativas + 1)); \
        if [ "$tentativas" -ge 6 ]; then \
            echo "Falha ao baixar dependencias Maven apos 6 tentativas"; \
            exit 1; \
        fi; \
        echo "Tentativa Maven $tentativas falhou; nova tentativa em 15 segundos..."; \
        sleep 15; \
    done

FROM eclipse-temurin:21-jre

WORKDIR /app

COPY certs/ /tmp/certs/
RUN set -e; \
    encontrou=0; \
    for cert in /tmp/certs/*.crt /tmp/certs/*.pem; do \
        if [ -f "$cert" ]; then \
            nome="$(basename "$cert")"; \
            cp "$cert" "/usr/local/share/ca-certificates/${nome%.*}.crt"; \
            keytool -importcert -noprompt -trustcacerts \
                -cacerts -storepass changeit \
                -alias "custom-ca-${nome%.*}" \
                -file "$cert"; \
            encontrou=1; \
        fi; \
    done; \
    if [ "$encontrou" -eq 1 ]; then update-ca-certificates; fi; \
    rm -rf /tmp/certs

RUN groupadd --system appgroup && useradd --system --gid appgroup appuser

COPY --from=builder /app/target/*.jar app.jar
RUN chown appuser:appgroup /app/app.jar

USER appuser

EXPOSE 8080

HEALTHCHECK --interval=10s --timeout=5s --start-period=30s --retries=6 CMD bash -c 'exec 3<>/dev/tcp/127.0.0.1/8080 && printf "GET /actuator/health HTTP/1.0\r\nHost: localhost\r\n\r\n" >&3 && grep -q "200" <&3'

ENTRYPOINT ["sh", "-c", "exec java ${JAVA_OPTS:--XX:MaxRAMPercentage=75.0} -Dserver.port=${PORT:-8080} -jar /app/app.jar"]
