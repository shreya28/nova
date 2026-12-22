# NOVA backend, production image. Tests run in CI (they need Docker for Testcontainers), not in this build.
# Build from the repository root:  docker build -t nova-backend backend
FROM eclipse-temurin:25-jdk-alpine AS build
WORKDIR /src
COPY .mvn .mvn
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw -B -q dependency:go-offline
COPY src src
RUN ./mvnw -B -q -DskipTests package \
 && java -Djarmode=tools -jar target/nova-backend-*.jar extract --layers --launcher --destination /layers

FROM eclipse-temurin:25-jre-alpine
# Non-root user; uploaded documents live on a volume at /data/documents.
RUN addgroup -S -g 10001 nova && adduser -S -u 10001 -G nova nova \
 && mkdir -p /data/documents && chown -R nova:nova /data
WORKDIR /app
COPY --from=build --chown=nova:nova /layers/dependencies/ ./
COPY --from=build --chown=nova:nova /layers/spring-boot-loader/ ./
COPY --from=build --chown=nova:nova /layers/snapshot-dependencies/ ./
COPY --from=build --chown=nova:nova /layers/application/ ./
USER nova
ENV SPRING_PROFILES_ACTIVE=prod \
    NOVA_DOCUMENTS_DIR=/data/documents \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError -Djava.io.tmpdir=/tmp"
EXPOSE 8080
HEALTHCHECK --interval=15s --timeout=5s --start-period=90s --retries=5 \
  CMD wget -qO- http://127.0.0.1:8081/actuator/health/liveness > /dev/null || exit 1
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
