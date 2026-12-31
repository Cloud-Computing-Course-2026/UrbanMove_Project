FROM maven:3.9-eclipse-temurin-21 AS builder
WORKDIR /workspace
COPY pom.xml ./
COPY services/reservations/pom.xml services/reservations/pom.xml
COPY services/reservations/src services/reservations/src
RUN mvn -B -ntp -f services/reservations/pom.xml package -DskipTests
FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S urbanmove && adduser -S urbanmove -G urbanmove
WORKDIR /app
COPY --from=builder /workspace/services/reservations/target/*.jar app.jar
USER urbanmove
EXPOSE 8106
ENTRYPOINT ["java", "-jar", "app.jar"]
