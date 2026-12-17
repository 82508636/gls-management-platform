FROM maven:3.9.11-eclipse-temurin-21 AS build
WORKDIR /workspace
COPY pom.xml pom.xml
RUN --mount=type=cache,target=/root/.m2,sharing=locked mvn -q -N -DskipTests install
COPY services/carrier-integration-service/pom.xml services/carrier-integration-service/pom.xml
RUN --mount=type=cache,target=/root/.m2,sharing=locked mvn -q -f services/carrier-integration-service/pom.xml -DskipTests dependency:go-offline
COPY services/carrier-integration-service/src services/carrier-integration-service/src
RUN --mount=type=cache,target=/root/.m2,sharing=locked mvn -q -f services/carrier-integration-service/pom.xml -DskipTests package

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /workspace/services/carrier-integration-service/target/carrier-integration-service-*.jar app.jar
EXPOSE 8090
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
