FROM maven:3.9-eclipse-temurin-21 AS builder
WORKDIR /workspace
COPY pom.xml ./
COPY services/maintenance/pom.xml services/maintenance/pom.xml
COPY services/maintenance/src services/maintenance/src
RUN mvn -B -ntp -f services/maintenance/pom.xml package -DskipTests
FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S urbanmove && adduser -S urbanmove -G urbanmove
WORKDIR /app
COPY --from=builder /workspace/services/maintenance/target/*.jar app.jar
USER urbanmove
EXPOSE 8110
ENTRYPOINT ["java", "-jar", "app.jar"]
