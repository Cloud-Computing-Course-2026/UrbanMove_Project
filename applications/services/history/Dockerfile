FROM maven:3.9-eclipse-temurin-21 AS builder
WORKDIR /workspace
COPY pom.xml ./
COPY services/history/pom.xml services/history/pom.xml
COPY services/history/src services/history/src
RUN mvn -B -ntp -f services/history/pom.xml package -DskipTests
FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S urbanmove && adduser -S urbanmove -G urbanmove
WORKDIR /app
COPY --from=builder /workspace/services/history/target/*.jar app.jar
USER urbanmove
EXPOSE 8111
ENTRYPOINT ["java", "-jar", "app.jar"]
