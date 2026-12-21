FROM maven:3.9-eclipse-temurin-21 AS builder
WORKDIR /workspace
COPY pom.xml ./
COPY services/wallet/pom.xml services/wallet/pom.xml
COPY services/wallet/src services/wallet/src
RUN mvn -B -ntp -f services/wallet/pom.xml package -DskipTests
FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S urbanmove && adduser -S urbanmove -G urbanmove
WORKDIR /app
COPY --from=builder /workspace/services/wallet/target/*.jar app.jar
USER urbanmove
EXPOSE 8108
ENTRYPOINT ["java", "-jar", "app.jar"]
