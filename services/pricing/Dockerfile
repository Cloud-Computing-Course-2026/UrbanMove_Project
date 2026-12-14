FROM maven:3.9-eclipse-temurin-21 AS builder
WORKDIR /workspace
COPY pom.xml ./
COPY services/pricing/pom.xml services/pricing/pom.xml
COPY services/pricing/src services/pricing/src
RUN mvn -B -ntp -f services/pricing/pom.xml package -DskipTests
FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S urbanmove && adduser -S urbanmove -G urbanmove
WORKDIR /app
COPY --from=builder /workspace/services/pricing/target/*.jar app.jar
USER urbanmove
EXPOSE 8109
ENTRYPOINT ["java", "-jar", "app.jar"]
