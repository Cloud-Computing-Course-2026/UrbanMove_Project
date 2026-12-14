FROM maven:3.9-eclipse-temurin-21 AS builder
WORKDIR /workspace
COPY pom.xml ./
COPY services/notifications/pom.xml services/notifications/pom.xml
COPY services/notifications/src services/notifications/src
RUN mvn -B -ntp -f services/notifications/pom.xml package -DskipTests
FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S urbanmove && adduser -S urbanmove -G urbanmove
WORKDIR /app
COPY --from=builder /workspace/services/notifications/target/*.jar app.jar
USER urbanmove
EXPOSE 8113
ENTRYPOINT ["java", "-jar", "app.jar"]
