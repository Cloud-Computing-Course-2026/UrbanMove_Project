FROM maven:3.9-eclipse-temurin-21 AS builder
WORKDIR /workspace
COPY pom.xml ./
COPY services/telemetry/pom.xml services/telemetry/pom.xml
COPY services/telemetry/src services/telemetry/src
RUN mvn -B -ntp -f services/telemetry/pom.xml package -DskipTests
FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S urbanmove && adduser -S urbanmove -G urbanmove
WORKDIR /app
COPY --from=builder /workspace/services/telemetry/target/*.jar app.jar
USER urbanmove
EXPOSE 8105
ENTRYPOINT ["java", "-jar", "app.jar"]
