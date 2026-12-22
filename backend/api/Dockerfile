# syntax=docker/dockerfile:1
ARG ALPINE_VERSION=3.24.4@sha256:f59abe656b692d901e184be3445e084786602108599d2a51d229c0f5a48c71bf
ARG MAVEN_IMAGE=maven:3.10.0-eclipse-temurin-25-alpine@sha256:908342738213796918a85cffc2065924ba82e4a9ab87d2756073e01da6b05d78
ARG JDK_IMAGE=eclipse-temurin:25-jdk-alpine@sha256:c7c3d0bdf7f2bbc5a05a6712ed334d198360105634ea9adf76fca94f381b1e3f

# -----------------------------------------------------
# STAGE 1 - BUILD: compile the whole reactor
# -----------------------------------------------------
# The whole reactor is built so pdf-service can unpack the spec jar.
FROM ${MAVEN_IMAGE} AS build
WORKDIR /build

COPY pom.xml .
COPY pdf-api-spec/ pdf-api-spec/
COPY pdf-service/  pdf-service/

# No dependency:go-offline: it is unreliable with plugins, and the BuildKit
# cache mount already keeps ~/.m2 between builds. Failures must fail the build.
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -ntp package -Dmaven.test.skip=true

# -----------------------------------------------------
# STAGE 2 - EXTRACT: split the fat jar into cacheable layers
# -----------------------------------------------------
FROM ${JDK_IMAGE} AS extract
WORKDIR /extract

COPY --from=build /build/pdf-service/target/pdf-service-*.jar app.jar

# "layers": dependencies change rarely, so they stay cached across builds.
# "flat": plain jar + lib/, only used by jdeps in the next stage.
# Empty layer folders are created so the COPY steps below never fail.
RUN java -Djarmode=tools -jar app.jar extract --layers --destination layers \
 && java -Djarmode=tools -jar app.jar extract --destination flat \
 && mkdir -p layers/spring-boot-loader layers/snapshot-dependencies

# -----------------------------------------------------
# STAGE 3 - JRE: minimal runtime built with jlink
# -----------------------------------------------------
FROM extract AS jre

# Modules are derived from the real classpath instead of a hard-coded list.
# jdeps cannot see reflection/ServiceLoader usage, so the extras cover them:
# jdk.unsupported (Unsafe), java.net.http (OTLP exporter), java.sql + java.naming
# (JDBC/Hikari), java.security.jgss (Postgres GSS), jdk.jfr (diagnostics).
RUN set -eux; \
    MODULES="$(jdeps --ignore-missing-deps -q --recursive --multi-release 25 \
        --print-module-deps --class-path 'flat/lib/*' flat/app.jar)"; \
    jlink --add-modules "${MODULES},jdk.unsupported,java.net.http,java.sql,java.naming,java.management,jdk.management,java.security.jgss,jdk.jfr" \
          --strip-debug \
          --no-header-files \
          --no-man-pages \
          --compress=zip-6 \
          --generate-cds-archive \
          --output /jre; \
    /jre/bin/java --list-modules

# -----------------------------------------------------
# STAGE 4 - RUNTIME: Alpine + jlink JRE, non-root
# -----------------------------------------------------
FROM alpine:${ALPINE_VERSION} AS runtime

# Fixed numeric UID/GID: Kubernetes can only verify runAsNonRoot with a numeric user.
# apk upgrade picks up security fixes published after the base image was built.
RUN apk upgrade --no-cache \
 && addgroup -g 10001 -S app \
 && adduser -u 10001 -S -D -H -G app app \
 && mkdir -p /data/documents \
 && chown -R app:app /data

COPY --from=jre /jre /opt/jre

# JDK_JAVA_OPTIONS is read by the java launcher without the "Picked up" noise
# of JAVA_TOOL_OPTIONS, and can be overridden at runtime.
# Container support is on by default, so no -XX:+UseContainerSupport needed.
ENV JAVA_HOME=/opt/jre \
    PATH="/opt/jre/bin:${PATH}" \
    JDK_JAVA_OPTIONS="-XX:MaxRAMPercentage=75.0 -XX:+ExitOnOutOfMemoryError" \
    DOCUMENTS_DIR=/data/documents

WORKDIR /opt/app

# Application files are owned by root and read-only for the runtime user.
# Least-changing layers first, to maximize cache hits.
COPY --from=extract --chmod=0555 /extract/layers/dependencies/          ./
COPY --from=extract --chmod=0555 /extract/layers/spring-boot-loader/    ./
COPY --from=extract --chmod=0555 /extract/layers/snapshot-dependencies/ ./
COPY --from=extract --chmod=0555 /extract/layers/application/           ./

# Declared after the chown above so the volume keeps the app user's ownership.
# Mount a volume here to keep the PDFs.
VOLUME /data/documents

ARG APP_VERSION=dev
ARG VCS_REF=unknown
LABEL org.opencontainers.image.title="pdf-service" \
      org.opencontainers.image.version="${APP_VERSION}" \
      org.opencontainers.image.revision="${VCS_REF}"

USER 10001:10001
EXPOSE 8080

# busybox wget ships with Alpine, so no curl install is needed. Assumes the
# actuator health endpoint is on 8080. Kubernetes ignores HEALTHCHECK; use probes there.
HEALTHCHECK --interval=30s --timeout=5s --start-period=40s --retries=3 \
  CMD wget -q --spider http://127.0.0.1:${SERVER_PORT:-8080}/actuator/health

ENTRYPOINT ["java", "-jar", "app.jar"]