# syntax=docker/dockerfile:1.7

FROM eclipse-temurin:21-jdk-jammy AS builder
WORKDIR /workspace

COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
COPY shared-kernel/pom.xml shared-kernel/pom.xml
COPY edge-gateway-service/pom.xml edge-gateway-service/pom.xml
COPY conversation-engine/pom.xml conversation-engine/pom.xml
COPY routing-handoff-service/pom.xml routing-handoff-service/pom.xml
COPY load-generator/pom.xml load-generator/pom.xml

RUN ./mvnw -B -pl routing-handoff-service -am dependency:go-offline

COPY shared-kernel/src shared-kernel/src
COPY edge-gateway-service/src edge-gateway-service/src
COPY conversation-engine/src conversation-engine/src
COPY routing-handoff-service/src routing-handoff-service/src

RUN ./mvnw -B -pl routing-handoff-service -am install -DskipTests && \
    ./mvnw -B -pl routing-handoff-service package spring-boot:repackage -DskipTests && \
    find routing-handoff-service/target -maxdepth 1 -name 'routing-handoff-service-*.jar' ! -name '*.original' -exec cp {} /workspace/app.jar \; && \
    java -Djarmode=layertools -jar /workspace/app.jar extract --destination /workspace/extracted

FROM eclipse-temurin:21-jre-jammy AS runtime
RUN apt-get update && \
    apt-get install -y --no-install-recommends curl && \
    rm -rf /var/lib/apt/lists/* && \
    groupadd --system voicepulse && \
    useradd --system --gid voicepulse --no-create-home voicepulse

WORKDIR /app
COPY --from=builder --chown=voicepulse:voicepulse /workspace/extracted/dependencies/ ./
COPY --from=builder --chown=voicepulse:voicepulse /workspace/extracted/spring-boot-loader/ ./
COPY --from=builder --chown=voicepulse:voicepulse /workspace/extracted/snapshot-dependencies/ ./
COPY --from=builder --chown=voicepulse:voicepulse /workspace/extracted/application/ ./

USER voicepulse
EXPOSE 8082

ENV JAVA_OPTS="-XX:+UseG1GC -XX:MaxGCPauseMillis=20 -XX:MaxDirectMemorySize=256m -Djdk.tracePinnedThreads=short"

HEALTHCHECK --interval=10s --timeout=3s --start-period=25s --retries=5 \
    CMD curl -fsS http://localhost:8082/actuator/health || exit 1

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS org.springframework.boot.loader.launch.JarLauncher"]
