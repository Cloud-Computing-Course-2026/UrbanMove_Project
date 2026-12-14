FROM maven:3.9-eclipse-temurin-21 AS builder
WORKDIR /workspace
COPY pom.xml ./
COPY services/analytics/pom.xml services/analytics/pom.xml
COPY services/analytics/src services/analytics/src
RUN mvn -B -ntp -f services/analytics/pom.xml package -DskipTests
FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S urbanmove && adduser -S urbanmove -G urbanmove
WORKDIR /app
COPY --from=builder /workspace/services/analytics/target/*.jar app.jar
USER urbanmove
EXPOSE 8114
ENTRYPOINT ["java", "-jar", "app.jar"]
