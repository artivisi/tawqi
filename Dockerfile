# syntax=docker/dockerfile:1.7
#
# Tawqi: one container per institution. PostgreSQL, OpenBao and the TLS proxy are external.
# Required environment: see src/main/resources/application-prod.yml (startup fails naming
# any variable that is missing).

FROM maven:3.9-eclipse-temurin-25 AS build
WORKDIR /src
COPY pom.xml .
RUN --mount=type=cache,target=/root/.m2 mvn -q -B dependency:go-offline
# git-commit-id-maven-plugin reads .git for build information.
COPY .git ./.git
COPY src ./src
COPY spotbugs-exclude.xml dependency-check-suppressions.xml ./
RUN --mount=type=cache,target=/root/.m2 mvn -q -B -DskipTests package && \
    mkdir -p /out && cp target/tawqi-*.jar /out/app.jar && \
    cd /out && java -Djarmode=tools -jar app.jar extract --layers --destination layers

FROM eclipse-temurin:25-jre-alpine
LABEL org.opencontainers.image.title="Tawqi" \
      org.opencontainers.image.description="Self-hosted document signing with PKI-based certificate management" \
      org.opencontainers.image.source="https://github.com/artivisi/tawqi" \
      org.opencontainers.image.licenses="Apache-2.0" \
      org.opencontainers.image.vendor="PT Artivisi Intermedia"

RUN apk add --no-cache tini wget && \
    addgroup -S tawqi && adduser -S tawqi -G tawqi && \
    mkdir -p /var/lib/tawqi && chown tawqi:tawqi /var/lib/tawqi

WORKDIR /opt/tawqi
# Default logo of the sandbox profile (application-sandbox.yml); an installation names its own.
COPY --chown=tawqi:tawqi docker/branding/tawqi.svg ./branding/tawqi.svg
COPY --from=build --chown=tawqi:tawqi /out/layers/dependencies/ ./
COPY --from=build --chown=tawqi:tawqi /out/layers/spring-boot-loader/ ./
COPY --from=build --chown=tawqi:tawqi /out/layers/snapshot-dependencies/ ./
COPY --from=build --chown=tawqi:tawqi /out/layers/application/ ./

USER tawqi
VOLUME ["/var/lib/tawqi"]

ENV JAVA_OPTS="-XX:MaxRAMPercentage=75 -XX:+UseG1GC -XX:+ExitOnOutOfMemoryError" \
    SPRING_PROFILES_ACTIVE=prod

ENTRYPOINT ["/sbin/tini", "--", "sh", "-c", "exec java $JAVA_OPTS -jar /opt/tawqi/app.jar"]

# Management port is loopback-only inside the container.
HEALTHCHECK --interval=30s --timeout=5s --start-period=90s --retries=3 \
  CMD wget -qO- "http://127.0.0.1:${TAWQI_MANAGEMENT_PORT}/actuator/health/liveness" || exit 1
