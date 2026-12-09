# Build stage: compile and package the application with Java 17.
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /workspace

COPY pom.xml ./
RUN mvn -B -q dependency:go-offline

COPY src ./src
RUN mvn -B -DskipTests package

# Runtime stage: keep the final image small and run as a non-root user.
FROM eclipse-temurin:17-jre
WORKDIR /app

RUN groupadd --system bot \
    && useradd --system --gid bot --home-dir /app bot \
    && mkdir -p /app/data \
    && chown -R bot:bot /app

COPY --from=build --chown=bot:bot \
    /workspace/target/task-manager-bot-1.0-SNAPSHOT.jar /app/app.jar

ENV JAVA_OPTS="-XX:MaxRAMPercentage=75.0"
VOLUME ["/app/data"]
USER bot

# exec makes the JVM receive Docker's SIGTERM directly.
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
