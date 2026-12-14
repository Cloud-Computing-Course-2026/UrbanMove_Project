FROM mongo:7
COPY infra/init-mongo.js /docker-entrypoint-initdb.d/10-telemetry.js
