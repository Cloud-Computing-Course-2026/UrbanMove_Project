FROM mongo:7
COPY infrastructure/init-mongo.js /docker-entrypoint-initdb.d/10-telemetry.js
