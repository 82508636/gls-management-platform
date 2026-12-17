FROM maven:3.9.11-eclipse-temurin-21 AS build
WORKDIR /workspace
COPY pom.xml pom.xml
COPY libs/platform-observability/pom.xml libs/platform-observability/pom.xml
COPY libs/platform-observability/src libs/platform-observability/src
COPY libs/platform-security/pom.xml libs/platform-security/pom.xml
COPY libs/platform-security/src libs/platform-security/src
COPY services/supplier-service/pom.xml services/supplier-service/pom.xml
COPY services/supplier-service/src services/supplier-service/src
ARG MAVEN_OPTS="-Xmx256m -XX:ActiveProcessorCount=2"
# Rebuild local SNAPSHOT dependencies within this RUN so a missing cache mount
# cannot leave the service build without the required artifacts.
RUN --mount=type=cache,target=/root/.m2,sharing=locked \
    mvn -q -N -f pom.xml -DskipTests install && \
    mvn -q -f libs/platform-observability/pom.xml -DskipTests install && \
    mvn -q -f libs/platform-security/pom.xml -DskipTests install && \
    mvn -q -f services/supplier-service/pom.xml -DskipTests package

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /workspace/services/supplier-service/target/supplier-service-*.jar app.jar
EXPOSE 8088
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
