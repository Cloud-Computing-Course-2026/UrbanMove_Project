FROM maven:3.9-eclipse-temurin-21 AS builder
WORKDIR /workspace
COPY pom.xml ./
COPY services/geolocation/pom.xml services/geolocation/pom.xml
COPY services/geolocation/src services/geolocation/src
# El pom publica este contrato desde docs/
COPY services/geolocation/docs/zone-membership.yaml services/geolocation/docs/zone-membership.yaml
RUN mvn -B -ntp -f services/geolocation/pom.xml package -DskipTests
FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S urbanmove && adduser -S urbanmove -G urbanmove
WORKDIR /app
COPY --from=builder /workspace/services/geolocation/target/*.jar app.jar
USER urbanmove
EXPOSE 8102
ENTRYPOINT ["java", "-jar", "app.jar"]
