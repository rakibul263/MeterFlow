# syntax=docker/dockerfile:1

FROM eclipse-temurin:21-jdk-alpine AS builder
WORKDIR /workspace

COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw -B dependency:go-offline

COPY src/ src/
RUN ./mvnw -B package -DskipTests

FROM eclipse-temurin:21-jre-alpine AS runtime
WORKDIR /app

RUN apk add --no-cache curl \
    && addgroup -S meterflow \
    && adduser -S meterflow -G meterflow

COPY --from=builder /workspace/target/*-exec.jar app.jar
RUN chown meterflow:meterflow app.jar

USER meterflow

EXPOSE 8080

ENV JAVA_OPTS="-XX:+UseContainerSupport -XX:InitialRAMPercentage=35.0 -XX:MaxRAMPercentage=70.0 -Duser.timezone=UTC"

HEALTHCHECK --interval=15s --timeout=5s --start-period=45s --retries=3 \
    CMD curl -fsS http://localhost:8080/actuator/health/readiness || exit 1

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
