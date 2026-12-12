# syntax=docker/dockerfile:1
# Images for AgentGate (SpecShield Labs internal demonstration, synthetic data only). One build, two runtime targets:
#
#   docker build --target app         --build-arg GIT_SHA=$(git rev-parse --short HEAD) -t agentgate-app .
#   docker build --target auth-server --build-arg GIT_SHA=$(git rev-parse --short HEAD) -t agentgate-auth-server .
#
# Base images are pinned by multi-arch index digest (the same digests as Ledgerline); Dependabot keeps them current.
# Both runtimes run as UID 10001 and need only /tmp writable. No HEALTHCHECK: the platform checks /actuator/health.

# ---- Build stage -------------------------------------------------------------
FROM eclipse-temurin:25-jdk-noble@sha256:e1a6ad3d4280bd8c0e501c240b51c85534caf2322a2ae9156fc64ed263f3892f AS build
WORKDIR /workspace

# mvnw falls back to the .tar.gz distribution when unzip is missing, which would not match the pinned
# distributionSha256Sum (computed for the -bin.zip). Install unzip so every platform verifies the same file.
RUN apt-get update \
 && apt-get install -y --no-install-recommends unzip \
 && rm -rf /var/lib/apt/lists/*

# Maven Central rate-limits busy CI runners (HTTP 429), so the build fetches Maven and dependencies through Google's
# public mirror of Central (.mvn/central-mirror-settings.xml; the Maven download is still checked against
# distributionSha256Sum). To use Central directly: --build-arg MVNW_REPOURL= --build-arg MAVEN_ARGS=
ARG MVNW_REPOURL=https://maven-central.storage-download.googleapis.com/maven2
ARG MAVEN_ARGS="-s .mvn/central-mirror-settings.xml"

# Build descriptors first so dependency resolution is cached between source changes.
COPY mvnw ./
COPY .mvn/ .mvn/
COPY pom.xml ./
COPY agentgate-core/pom.xml agentgate-core/
COPY agentgate-mcp/pom.xml agentgate-mcp/
COPY agentgate-playground/pom.xml agentgate-playground/
COPY agentgate-app/pom.xml agentgate-app/
COPY auth-server/pom.xml auth-server/
# The reactor lists evals; -pl below skips building it, but Maven still reads its POM.
COPY evals/pom.xml evals/

COPY agentgate-core/src agentgate-core/src
COPY agentgate-mcp/src agentgate-mcp/src
COPY agentgate-playground/src agentgate-playground/src
COPY agentgate-app/src agentgate-app/src
COPY auth-server/src auth-server/src
# The portal is built by the same Maven run (Node and npm are downloaded, pinned, into portal/node) and packaged
# into the app jar's static/ folder.
COPY portal/ portal/

# Tests run in CI (`./mvnw verify`), not inside the image build. Only the two applications are built: the evals module
# (a CI tool) is not part of the image.
RUN --mount=type=cache,target=/root/.m2 --mount=type=cache,target=/root/.npm \
    ./mvnw -B -q -ntp package -pl agentgate-app,auth-server -am -DskipTests -Dspotless.check.skip=true -Djacoco.skip=true \
 && for module in agentgate-app auth-server; do \
      cp "$module"/target/"$module"-*.jar "/workspace/$module.jar" \
      && java -Djarmode=tools -jar "/workspace/$module.jar" extract --layers --destination "/workspace/extracted/$module"; \
    done

# ---- Shared runtime base -----------------------------------------------------
FROM eclipse-temurin:25-jre-noble@sha256:22979b66470fe2b26bfe2716793388ddcc131cc6965772f1d0383c8154138fdd AS runtime
RUN groupadd --system --gid 10001 agentgate \
 && useradd --system --uid 10001 --gid agentgate --no-create-home --shell /usr/sbin/nologin agentgate
WORKDIR /app
# /tmp is the only path the JVM and Tomcat write to.
VOLUME ["/tmp"]
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"

# ---- auth-server -------------------------------------------------------------
FROM runtime AS auth-server
ARG GIT_SHA=unknown
ARG APP_VERSION=dev
LABEL org.opencontainers.image.title="agentgate-auth-server" \
      org.opencontainers.image.description="SpecShield Labs internal demonstration. Synthetic data only." \
      org.opencontainers.image.licenses="Apache-2.0" \
      org.opencontainers.image.source="https://github.com/specshield-io/agentgate" \
      org.opencontainers.image.revision="${GIT_SHA}" \
      org.opencontainers.image.version="${APP_VERSION}"
COPY --from=build --chown=agentgate:agentgate /workspace/extracted/auth-server/dependencies/ ./
COPY --from=build --chown=agentgate:agentgate /workspace/extracted/auth-server/spring-boot-loader/ ./
COPY --from=build --chown=agentgate:agentgate /workspace/extracted/auth-server/snapshot-dependencies/ ./
COPY --from=build --chown=agentgate:agentgate /workspace/extracted/auth-server/application/ ./
USER 10001:10001
EXPOSE 9000
ENTRYPOINT ["java", "-jar", "auth-server.jar"]

# ---- app (last, so a plain `docker build .` builds the main application) -----
FROM runtime AS app
ARG GIT_SHA=unknown
ARG APP_VERSION=dev
LABEL org.opencontainers.image.title="agentgate-app" \
      org.opencontainers.image.description="SpecShield Labs internal demonstration. Synthetic data only." \
      org.opencontainers.image.licenses="Apache-2.0" \
      org.opencontainers.image.source="https://github.com/specshield-io/agentgate" \
      org.opencontainers.image.revision="${GIT_SHA}" \
      org.opencontainers.image.version="${APP_VERSION}"
COPY --from=build --chown=agentgate:agentgate /workspace/extracted/agentgate-app/dependencies/ ./
COPY --from=build --chown=agentgate:agentgate /workspace/extracted/agentgate-app/spring-boot-loader/ ./
COPY --from=build --chown=agentgate:agentgate /workspace/extracted/agentgate-app/snapshot-dependencies/ ./
COPY --from=build --chown=agentgate:agentgate /workspace/extracted/agentgate-app/application/ ./
USER 10001:10001
EXPOSE 8080
ENV AGENTGATE_GIT_SHA=${GIT_SHA}
ENTRYPOINT ["java", "-jar", "agentgate-app.jar"]
