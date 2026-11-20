FROM maven:3.9.11-eclipse-temurin-21 AS build
WORKDIR /workspace
COPY pom.xml pom.xml
RUN --mount=type=cache,target=/root/.m2,sharing=locked mvn -q -N -f pom.xml -DskipTests install
COPY libs/platform-observability/pom.xml libs/platform-observability/pom.xml
COPY libs/platform-observability/src libs/platform-observability/src
RUN --mount=type=cache,target=/root/.m2,sharing=locked mvn -q -f libs/platform-observability/pom.xml -DskipTests install
COPY libs/platform-security/pom.xml libs/platform-security/pom.xml
COPY libs/platform-security/src libs/platform-security/src
RUN --mount=type=cache,target=/root/.m2,sharing=locked mvn -q -f libs/platform-security/pom.xml -DskipTests install
COPY services/shipment-service/pom.xml services/shipment-service/pom.xml
RUN --mount=type=cache,target=/root/.m2,sharing=locked mvn -q -f services/shipment-service/pom.xml -DskipTests dependency:go-offline
COPY services/shipment-service/src services/shipment-service/src
ARG MAVEN_OPTS="-Xmx256m -XX:ActiveProcessorCount=2"
RUN --mount=type=cache,target=/root/.m2,sharing=locked mvn -q -f services/shipment-service/pom.xml -DskipTests package

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /workspace/services/shipment-service/target/shipment-service-*.jar app.jar
EXPOSE 8087
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
