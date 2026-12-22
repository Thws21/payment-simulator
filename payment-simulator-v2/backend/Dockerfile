FROM eclipse-temurin:21-jre-alpine
RUN addgroup -g 10001 acq && adduser -D -u 10001 -G acq acq
WORKDIR /app
COPY backend/target/cli/acq-server-v2-0.2.0-SNAPSHOT.jar app.jar
USER 10001:10001
EXPOSE 8082 18082
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=70"
HEALTHCHECK --interval=15s --timeout=5s --start-period=60s --retries=10 CMD wget -q -O /dev/null http://127.0.0.1:8082/healthz || exit 1
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
