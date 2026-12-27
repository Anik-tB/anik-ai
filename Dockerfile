# docker compose up --build   (see docker-compose.yml)
FROM maven:3.9-eclipse-temurin-25 AS build
WORKDIR /src
COPY . .
RUN mvn -q -B -DskipTests package

FROM eclipse-temurin:25-jre AS base
RUN useradd --create-home --uid 10001 app && mkdir /data && chown app /data
USER app
WORKDIR /data
VOLUME /data
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=70"

FROM base AS server
COPY --from=build /src/anik-ai-starter/target/anik-ai-server-exec.jar /app.jar
ENV ANIK_AI_DATA_DIR=/data
EXPOSE 8080
HEALTHCHECK --interval=15s --start-period=90s CMD ["bash", "-c", "exec 3<>/dev/tcp/127.0.0.1/8080 && printf 'GET /anik-ai/actuator/health HTTP/1.0\r\n\r\n' >&3 && grep -q '\"UP\"' <&3"]
ENTRYPOINT ["java", "-jar", "/app.jar"]

FROM base AS agent
COPY --from=build /src/anik-ai-agent-example/target/anik-ai-agent-example.jar /app.jar
ENV ANIK_AI_SKILL_DIR=/data/skills
ENTRYPOINT ["java", "-jar", "/app.jar"]
