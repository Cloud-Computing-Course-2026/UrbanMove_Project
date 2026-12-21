#!/bin/sh
set -eu
psql -X --username "$POSTGRES_USER" --dbname postgres \
  -v users_password="${USERS_DB_PASSWORD:?Set USERS_DB_PASSWORD}" \
  -v fleet_password="${FLEET_DB_PASSWORD:?Set FLEET_DB_PASSWORD}" \
  -v stations_password="${STATIONS_DB_PASSWORD:?Set STATIONS_DB_PASSWORD}" \
  -v reservations_password="${RESERVATIONS_DB_PASSWORD:?Set RESERVATIONS_DB_PASSWORD}" \
  -v rentals_password="${RENTALS_DB_PASSWORD:?Set RENTALS_DB_PASSWORD}" \
  -v wallet_password="${WALLET_DB_PASSWORD:?Set WALLET_DB_PASSWORD}" \
  -v pricing_password="${PRICING_DB_PASSWORD:?Set PRICING_DB_PASSWORD}" \
  -v maintenance_password="${MAINTENANCE_DB_PASSWORD:?Set MAINTENANCE_DB_PASSWORD}" \
  -v geolocation_password="${GEOLOCATION_DB_PASSWORD:?Set GEOLOCATION_DB_PASSWORD}" \
  -v notifications_password="${NOTIFICATIONS_DB_PASSWORD:?Set NOTIFICATIONS_DB_PASSWORD}" \
  -v analytics_password="${ANALYTICS_DB_PASSWORD:?Set ANALYTICS_DB_PASSWORD}" \
  -v administration_password="${ADMINISTRATION_DB_PASSWORD:?Set ADMINISTRATION_DB_PASSWORD}" \
  -v history_password="${HISTORY_DB_PASSWORD:-}" \
  -f /opt/urbanmove/init.sql
