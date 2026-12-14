FROM maven:3.9-eclipse-temurin-21 AS builder
WORKDIR /workspace
COPY pom.xml ./
COPY services/fleet/pom.xml services/fleet/pom.xml
COPY services/fleet/src services/fleet/src
RUN mvn -B -ntp -f services/fleet/pom.xml package -DskipTests
FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S urbanmove && adduser -S urbanmove -G urbanmove
WORKDIR /app
COPY --from=builder /workspace/services/fleet/target/*.jar app.jar
USER urbanmove
EXPOSE 8103
ENTRYPOINT ["java", "-jar", "app.jar"]
