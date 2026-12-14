#!/bin/sh
set -eu
psql -X --username "$POSTGRES_USER" --dbname postgres \
  -v users_password="${USERS_DB_PASSWORD:-users-local-dev}" \
  -v fleet_password="${FLEET_DB_PASSWORD:-fleet-local-dev}" \
  -v stations_password="${STATIONS_DB_PASSWORD:-stations-local-dev}" \
  -v reservations_password="${RESERVATIONS_DB_PASSWORD:-reservations-local-dev}" \
  -v rentals_password="${RENTALS_DB_PASSWORD:-rentals-local-dev}" \
  -v wallet_password="${WALLET_DB_PASSWORD:-wallet-local-dev}" \
  -v pricing_password="${PRICING_DB_PASSWORD:-pricing-local-dev}" \
  -v maintenance_password="${MAINTENANCE_DB_PASSWORD:-maintenance-local-dev}" \
  -v geolocation_password="${GEOLOCATION_DB_PASSWORD:-geolocation-local-dev}" \
  -v notifications_password="${NOTIFICATIONS_DB_PASSWORD:-notifications-local-dev}" \
  -v analytics_password="${ANALYTICS_DB_PASSWORD:-analytics-local-dev}" \
  -v administration_password="${ADMINISTRATION_DB_PASSWORD:-administration-local-dev}" \
  -f /opt/urbanmove/init.sql
