# Etapa 1: compilar con Maven y JDK 17. Las dependencias se descargan en una capa aparte (se reutiliza si no cambia el pom).
FROM maven:3.9.11-eclipse-temurin-17 AS build
WORKDIR /build
COPY pom.xml checkstyle.xml ./
RUN mvn -B -ntp dependency:go-offline
COPY src ./src
# Los tests se ejecutan en CI (con PostgreSQL y RabbitMQ reales); aqui solo se valida el estilo y se empaqueta.
RUN mvn -B -ntp package -DskipTests

# Etapa 2: solo el JRE y el jar (imagen pequeña, sin Maven ni codigo fuente).
FROM eclipse-temurin:17-jre-alpine
RUN addgroup -S profiles && adduser -S profiles -G profiles
WORKDIR /app
COPY --from=build /build/target/profiles-0.0.1-SNAPSHOT.jar app.jar
# Usuario sin privilegios: si alguien compromete la aplicacion, no es root dentro del contenedor
# (minimo privilegio, como el User= del servicio systemd de la P4, p. 16).
USER profiles
ENV PORT=8101 \
    MANAGEMENT_PORT=8181
# Solo la API; el puerto de gestion (8181) es interno.
EXPOSE 8101
HEALTHCHECK --interval=15s --timeout=5s --start-period=45s --retries=5 \
  CMD wget -q -O /dev/null "http://localhost:${MANAGEMENT_PORT}/actuator/health/liveness" || exit 1
ENTRYPOINT ["java", "-jar", "app.jar"]
