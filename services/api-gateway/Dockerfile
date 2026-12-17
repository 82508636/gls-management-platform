FROM maven:3.9.11-eclipse-temurin-21 AS build
WORKDIR /workspace
COPY pom.xml pom.xml
COPY libs/platform-observability/pom.xml libs/platform-observability/pom.xml
COPY libs/platform-observability/src libs/platform-observability/src
COPY services/api-gateway/pom.xml services/api-gateway/pom.xml
COPY services/api-gateway/src services/api-gateway/src
ARG MAVEN_OPTS="-Xmx256m -XX:ActiveProcessorCount=2"
# Local SNAPSHOTs live in the cache mount, which may be empty even when an
# earlier Docker layer was cached. Install them in the same RUN as the build.
RUN --mount=type=cache,target=/root/.m2,sharing=locked \
    mvn -q -N -f pom.xml -DskipTests install && \
    mvn -q -f libs/platform-observability/pom.xml -DskipTests install && \
    mvn -q -f services/api-gateway/pom.xml -DskipTests package

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /workspace/services/api-gateway/target/api-gateway-*.jar app.jar
EXPOSE 8090
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
