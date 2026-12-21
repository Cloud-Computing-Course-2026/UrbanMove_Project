-- Canonical relational stores. Telemetry owns its MongoDB database.
-- Passwords are supplied as psql variables by init-domains.sh.
\set ON_ERROR_STOP on
SELECT format('CREATE ROLE %I LOGIN PASSWORD %L', 'users', :'users_password')
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'users') \gexec
SELECT format('CREATE DATABASE %I OWNER %I', 'urbanmove_users', 'users')
WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'urbanmove_users') \gexec
REVOKE ALL ON DATABASE urbanmove_users FROM PUBLIC;
GRANT CONNECT ON DATABASE urbanmove_users TO users;
\connect urbanmove_users
ALTER SCHEMA public OWNER TO users;
GRANT ALL ON ALL TABLES IN SCHEMA public TO users;
GRANT ALL ON ALL SEQUENCES IN SCHEMA public TO users;

SELECT format('CREATE ROLE %I LOGIN PASSWORD %L', 'fleet', :'fleet_password')
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'fleet') \gexec
SELECT format('CREATE DATABASE %I OWNER %I', 'urbanmove_fleet', 'fleet')
WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'urbanmove_fleet') \gexec
REVOKE ALL ON DATABASE urbanmove_fleet FROM PUBLIC;
GRANT CONNECT ON DATABASE urbanmove_fleet TO fleet;
\connect urbanmove_fleet
ALTER SCHEMA public OWNER TO fleet;
GRANT ALL ON ALL TABLES IN SCHEMA public TO fleet;
GRANT ALL ON ALL SEQUENCES IN SCHEMA public TO fleet;

SELECT format('CREATE ROLE %I LOGIN PASSWORD %L', 'stations', :'stations_password')
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'stations') \gexec
SELECT format('CREATE DATABASE %I OWNER %I', 'urbanmove_stations', 'stations')
WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'urbanmove_stations') \gexec
REVOKE ALL ON DATABASE urbanmove_stations FROM PUBLIC;
GRANT CONNECT ON DATABASE urbanmove_stations TO stations;
\connect urbanmove_stations
ALTER SCHEMA public OWNER TO stations;
GRANT ALL ON ALL TABLES IN SCHEMA public TO stations;
GRANT ALL ON ALL SEQUENCES IN SCHEMA public TO stations;

SELECT format('CREATE ROLE %I LOGIN PASSWORD %L', 'reservations', :'reservations_password')
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'reservations') \gexec
SELECT format('CREATE DATABASE %I OWNER %I', 'urbanmove_reservations', 'reservations')
WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'urbanmove_reservations') \gexec
REVOKE ALL ON DATABASE urbanmove_reservations FROM PUBLIC;
GRANT CONNECT ON DATABASE urbanmove_reservations TO reservations;
\connect urbanmove_reservations
ALTER SCHEMA public OWNER TO reservations;
GRANT ALL ON ALL TABLES IN SCHEMA public TO reservations;
GRANT ALL ON ALL SEQUENCES IN SCHEMA public TO reservations;

SELECT format('CREATE ROLE %I LOGIN PASSWORD %L', 'rentals', :'rentals_password')
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'rentals') \gexec
SELECT format('CREATE DATABASE %I OWNER %I', 'urbanmove_rentals', 'rentals')
WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'urbanmove_rentals') \gexec
REVOKE ALL ON DATABASE urbanmove_rentals FROM PUBLIC;
GRANT CONNECT ON DATABASE urbanmove_rentals TO rentals;
\connect urbanmove_rentals
ALTER SCHEMA public OWNER TO rentals;
GRANT ALL ON ALL TABLES IN SCHEMA public TO rentals;
GRANT ALL ON ALL SEQUENCES IN SCHEMA public TO rentals;

SELECT format('CREATE ROLE %I LOGIN PASSWORD %L', 'wallet', :'wallet_password')
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'wallet') \gexec
SELECT format('CREATE DATABASE %I OWNER %I', 'urbanmove_wallet', 'wallet')
WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'urbanmove_wallet') \gexec
REVOKE ALL ON DATABASE urbanmove_wallet FROM PUBLIC;
GRANT CONNECT ON DATABASE urbanmove_wallet TO wallet;
\connect urbanmove_wallet
ALTER SCHEMA public OWNER TO wallet;
GRANT ALL ON ALL TABLES IN SCHEMA public TO wallet;
GRANT ALL ON ALL SEQUENCES IN SCHEMA public TO wallet;

SELECT format('CREATE ROLE %I LOGIN PASSWORD %L', 'pricing', :'pricing_password')
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'pricing') \gexec
SELECT format('CREATE DATABASE %I OWNER %I', 'urbanmove_pricing', 'pricing')
WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'urbanmove_pricing') \gexec
REVOKE ALL ON DATABASE urbanmove_pricing FROM PUBLIC;
GRANT CONNECT ON DATABASE urbanmove_pricing TO pricing;
\connect urbanmove_pricing
ALTER SCHEMA public OWNER TO pricing;
GRANT ALL ON ALL TABLES IN SCHEMA public TO pricing;
GRANT ALL ON ALL SEQUENCES IN SCHEMA public TO pricing;

SELECT format('CREATE ROLE %I LOGIN PASSWORD %L', 'maintenance', :'maintenance_password')
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'maintenance') \gexec
SELECT format('CREATE DATABASE %I OWNER %I', 'urbanmove_maintenance', 'maintenance')
WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'urbanmove_maintenance') \gexec
REVOKE ALL ON DATABASE urbanmove_maintenance FROM PUBLIC;
GRANT CONNECT ON DATABASE urbanmove_maintenance TO maintenance;
\connect urbanmove_maintenance
ALTER SCHEMA public OWNER TO maintenance;
GRANT ALL ON ALL TABLES IN SCHEMA public TO maintenance;
GRANT ALL ON ALL SEQUENCES IN SCHEMA public TO maintenance;

SELECT format('CREATE ROLE %I LOGIN PASSWORD %L', 'geolocation', :'geolocation_password')
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'geolocation') \gexec
SELECT format('CREATE DATABASE %I OWNER %I', 'urbanmove_geolocation', 'geolocation')
WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'urbanmove_geolocation') \gexec
REVOKE ALL ON DATABASE urbanmove_geolocation FROM PUBLIC;
GRANT CONNECT ON DATABASE urbanmove_geolocation TO geolocation;
\connect urbanmove_geolocation
ALTER SCHEMA public OWNER TO geolocation;
GRANT ALL ON ALL TABLES IN SCHEMA public TO geolocation;
GRANT ALL ON ALL SEQUENCES IN SCHEMA public TO geolocation;

SELECT format('CREATE ROLE %I LOGIN PASSWORD %L', 'notifications', :'notifications_password')
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'notifications') \gexec
SELECT format('CREATE DATABASE %I OWNER %I', 'urbanmove_notifications', 'notifications')
WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'urbanmove_notifications') \gexec
REVOKE ALL ON DATABASE urbanmove_notifications FROM PUBLIC;
GRANT CONNECT ON DATABASE urbanmove_notifications TO notifications;
\connect urbanmove_notifications
ALTER SCHEMA public OWNER TO notifications;
GRANT ALL ON ALL TABLES IN SCHEMA public TO notifications;
GRANT ALL ON ALL SEQUENCES IN SCHEMA public TO notifications;

SELECT format('CREATE ROLE %I LOGIN PASSWORD %L', 'analytics', :'analytics_password')
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'analytics') \gexec
SELECT format('CREATE DATABASE %I OWNER %I', 'urbanmove_analytics', 'analytics')
WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'urbanmove_analytics') \gexec
REVOKE ALL ON DATABASE urbanmove_analytics FROM PUBLIC;
GRANT CONNECT ON DATABASE urbanmove_analytics TO analytics;
\connect urbanmove_analytics
ALTER SCHEMA public OWNER TO analytics;
GRANT ALL ON ALL TABLES IN SCHEMA public TO analytics;
GRANT ALL ON ALL SEQUENCES IN SCHEMA public TO analytics;

SELECT format('CREATE ROLE %I LOGIN PASSWORD %L', 'administration', :'administration_password')
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'administration') \gexec
SELECT format('CREATE DATABASE %I OWNER %I', 'urbanmove_administration', 'administration')
WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'urbanmove_administration') \gexec
REVOKE ALL ON DATABASE urbanmove_administration FROM PUBLIC;
GRANT CONNECT ON DATABASE urbanmove_administration TO administration;
\connect urbanmove_administration
ALTER SCHEMA public OWNER TO administration;
GRANT ALL ON ALL TABLES IN SCHEMA public TO administration;
GRANT ALL ON ALL SEQUENCES IN SCHEMA public TO administration;

-- Historial (ADR-22). HISTORY_DB_PASSWORD es opcional para que un .env anterior siga inicializando el resto.
SELECT :'history_password' <> '' AS history_enabled \gset
\if :history_enabled
SELECT format('CREATE ROLE %I LOGIN PASSWORD %L', 'history', :'history_password')
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'history') \gexec
SELECT format('CREATE DATABASE %I OWNER %I', 'urbanmove_history', 'history')
WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'urbanmove_history') \gexec
REVOKE ALL ON DATABASE urbanmove_history FROM PUBLIC;
GRANT CONNECT ON DATABASE urbanmove_history TO history;
\connect urbanmove_history
ALTER SCHEMA public OWNER TO history;
GRANT ALL ON ALL TABLES IN SCHEMA public TO history;
GRANT ALL ON ALL SEQUENCES IN SCHEMA public TO history;
\else
\echo 'AVISO: falta HISTORY_DB_PASSWORD; no se crea urbanmove_history (ver docs/migracion-dominios.md)'
\endif
