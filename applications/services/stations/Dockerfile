FROM maven:3.9-eclipse-temurin-21 AS builder
WORKDIR /workspace
COPY pom.xml ./
COPY services/stations/pom.xml services/stations/pom.xml
COPY services/stations/src services/stations/src
RUN mvn -B -ntp -f services/stations/pom.xml package -DskipTests
FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S urbanmove && adduser -S urbanmove -G urbanmove
WORKDIR /app
COPY --from=builder /workspace/services/stations/target/*.jar app.jar
USER urbanmove
EXPOSE 8101
ENTRYPOINT ["java", "-jar", "app.jar"]
