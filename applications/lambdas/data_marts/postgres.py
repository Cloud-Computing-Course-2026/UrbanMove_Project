"""Atomic activation, serialized before reading the lake to prevent stale publication."""
import json

from pipeline import materialize


def rebuild(store, dsn):
    import psycopg
    with psycopg.connect(dsn) as connection:
        connection.execute("SELECT pg_advisory_xact_lock(301713)")
        manifest = materialize(store)
        for name, key in manifest["marts"].items():
            snapshot = json.loads(store.read(key))
            connection.execute(
                "INSERT INTO analytics.mart_snapshots (generation, mart, payload) "
                "VALUES (%s, %s, %s::jsonb) ON CONFLICT DO NOTHING",
                (manifest["generation"], name, json.dumps(snapshot["data"])))
        connection.execute(
            "INSERT INTO analytics.active_generation (id, generation) VALUES (1, %s) "
            "ON CONFLICT (id) DO UPDATE SET generation = EXCLUDED.generation",
            (manifest["generation"],))
    return manifest
