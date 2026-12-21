FROM maven:3.9-eclipse-temurin-21 AS builder
WORKDIR /workspace
COPY pom.xml ./
COPY services/administration/pom.xml services/administration/pom.xml
COPY services/administration/src services/administration/src
RUN mvn -B -ntp -f services/administration/pom.xml package -DskipTests
FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S urbanmove && adduser -S urbanmove -G urbanmove
WORKDIR /app
COPY --from=builder /workspace/services/administration/target/*.jar app.jar
USER urbanmove
EXPOSE 8115
ENTRYPOINT ["java", "-jar", "app.jar"]
